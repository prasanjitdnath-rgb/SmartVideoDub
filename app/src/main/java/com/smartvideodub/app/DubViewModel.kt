package com.smartvideodub.app

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartvideodub.app.ai.LlmTranslate
import com.smartvideodub.app.ai.MlKitModels
import com.smartvideodub.app.ai.MlKitTranslate
import com.smartvideodub.app.ai.ModelManager
import com.smartvideodub.app.ai.RawSeg
import com.smartvideodub.app.ai.Synth
import com.smartvideodub.app.ai.SystemSynth
import com.smartvideodub.app.ai.VOSK_MODELS
import com.smartvideodub.app.ai.VoiceOpt
import com.smartvideodub.app.ai.VoiceStyle
import com.smartvideodub.app.ai.VoskAsr
import com.smartvideodub.app.ai.VoskModelInfo
import com.smartvideodub.app.ai.WhisperAsr
import com.smartvideodub.app.ai.makeSynth
import com.smartvideodub.app.ai.splitLong
import com.smartvideodub.app.audio.ASR_RATE
import com.smartvideodub.app.audio.AudioDecoder
import com.smartvideodub.app.audio.DUB_RATE
import com.smartvideodub.app.audio.MixConfig
import com.smartvideodub.app.audio.OUT_RATE
import com.smartvideodub.app.audio.Prosody
import com.smartvideodub.app.audio.PlacedClip
import com.smartvideodub.app.audio.Sync
import com.smartvideodub.app.audio.VideoExporter
import com.smartvideodub.app.audio.convertPcmFile
import com.smartvideodub.app.audio.trimSilence
import com.smartvideodub.app.audio.waveform
import com.smartvideodub.app.data.AppSettings
import com.smartvideodub.app.data.AsrEngine
import com.smartvideodub.app.data.Emotion
import com.smartvideodub.app.data.Fit
import com.smartvideodub.app.data.GEMINI_AUTO_FEMALE
import com.smartvideodub.app.data.GEMINI_AUTO_MALE
import com.smartvideodub.app.data.OPENAI_AUTO_FEMALE
import com.smartvideodub.app.data.OPENAI_AUTO_MALE
import com.smartvideodub.app.data.Segment
import com.smartvideodub.app.data.SettingsStore
import com.smartvideodub.app.data.Storage
import com.smartvideodub.app.data.TranslateEngine
import com.smartvideodub.app.data.VoiceEngine
import com.smartvideodub.app.data.VoicePick
import com.smartvideodub.app.data.sampleText
import com.smartvideodub.app.data.langName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Screen { HOME, EDITOR, RESULT, SETTINGS, MODELS, VOICE }

data class UiState(
    val screen: Screen = Screen.HOME,
    val settings: AppSettings = AppSettings(),
    val videoUri: Uri? = null,
    val videoName: String = "",
    val durationMs: Long = 0,
    val segments: List<Segment> = emptyList(),
    val waveform: FloatArray = FloatArray(0),
    val selectedId: Int? = null,
    val busy: Boolean = false,
    val stage: String = "",
    val progress: Float = 0f,
    val error: String? = null,
    val notice: String? = null,
    val resultPath: String? = null,
    val savedTo: String? = null,
    val speakerInfo: String? = null,
    val voices: List<VoiceOpt> = emptyList(),
    val voskInstalled: Set<String> = emptySet(),
    val voskProgress: Map<String, Float> = emptyMap(),
    val mlkitInstalled: Set<String> = emptySet(),
    val mlkitBusy: Set<String> = emptySet()
)

class DubViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context = app.applicationContext
    private val store = SettingsStore(ctx)
    private val _ui = MutableStateFlow(UiState(settings = store.load()))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /** Natural (un-stretched) TTS clips and the clips fitted to their slots, both mono at DUB_RATE. */
    private val raw = HashMap<Int, ShortArray>()
    private val fitted = HashMap<Int, ShortArray>()
    private var origPcm: File? = null
    private var asrPcm: File? = null
    private var speakerFemale: Boolean? = null
    private var nextId = 1
    private var job: Job? = null
    private var synth: Synth? = null
    private var track: AudioTrack? = null
    private var returnTo = Screen.HOME

    init { refreshModels() }

    // ───────────────────────── navigation & settings ─────────────────────────

    fun go(screen: Screen) {
        if (screen == Screen.SETTINGS || screen == Screen.MODELS || screen == Screen.VOICE) {
            val cur = _ui.value.screen
            if (cur != Screen.SETTINGS && cur != Screen.MODELS && cur != Screen.VOICE) returnTo = cur
        }
        _ui.update { it.copy(screen = screen, error = null) }
        if (screen == Screen.MODELS) refreshModels()
    }

    fun back() {
        val s = _ui.value
        when (s.screen) {
            Screen.HOME -> {}
            Screen.EDITOR -> { if (s.busy) cancel(); stopPreview(); go(Screen.HOME) }
            Screen.RESULT -> go(Screen.EDITOR)
            Screen.SETTINGS, Screen.MODELS, Screen.VOICE -> go(returnTo)
        }
    }

    fun editSettings(f: (AppSettings) -> AppSettings) {
        val n = f(_ui.value.settings)
        store.save(n)
        synth?.close()
        synth = null
        _ui.update { it.copy(settings = n) }
    }

    fun setLang(source: Boolean, code: String) {
        editSettings { if (source) it.copy(srcLang = code) else it.copy(tgtLang = code, sysVoiceName = "") }
        if (!source) loadVoices()
    }

    fun dismissError() = _ui.update { it.copy(error = null) }
    fun dismissNotice() = _ui.update { it.copy(notice = null) }
    fun select(id: Int?) = _ui.update { it.copy(selectedId = id) }

    // ───────────────────────── project ─────────────────────────

    fun pickVideo(uri: Uri) {
        viewModelScope.launch {
            val (name, dur) = withContext(Dispatchers.IO) { queryName(uri) to queryDuration(uri) }
            resetProject()
            _ui.update {
                it.copy(
                    videoUri = uri, videoName = name, durationMs = dur, segments = emptyList(),
                    waveform = FloatArray(0), selectedId = null, resultPath = null, savedTo = null,
                    notice = null, error = null, speakerInfo = null
                )
            }
            go(Screen.EDITOR)
            loadVoices()
        }
    }

    private fun resetProject() {
        job?.cancel()
        stopPreview()
        raw.clear(); fitted.clear()
        nextId = 1
        origPcm = null
        asrPcm = null
        speakerFemale = null
    }

    private fun queryName(uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "Video"

    private fun queryDuration(uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            r.release()
        }
    }

    // ───────────────────────── jobs ─────────────────────────

    private fun runJob(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        job = viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, notice = null, progress = 0f) }
            try {
                block()
            } catch (e: CancellationException) {
                _ui.update { it.copy(notice = "Cancelled.") }
                throw e
            } catch (e: Throwable) {
                Log.e("SmartVideoDub", "job failed", e)
                _ui.update { it.copy(error = friendly(e)) }
            } finally {
                _ui.update { it.copy(busy = false, stage = "", progress = 0f) }
            }
        }
    }

    fun cancel() { job?.cancel() }

    private fun stage(name: String, p: Float) = _ui.update { it.copy(stage = name, progress = p.coerceIn(0f, 1f)) }

    private fun friendly(e: Throwable): String = when (e) {
        is UnknownHostException, is SocketTimeoutException, is ConnectException ->
            "No internet connection, or the server did not answer. Check your network and try again."
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    private fun validate(s: AppSettings) {
        if (s.srcLang == "auto" && (s.asr == AsrEngine.VOSK || s.translate == TranslateEngine.MLKIT)) {
            throw IllegalStateException("Pick the spoken language. Auto-detect only works with online speech recognition plus the online translator.")
        }
        if (s.asr == AsrEngine.VOSK && ModelManager.installedFor(ctx, s.srcLang) == null) {
            throw IllegalStateException(
                "No offline speech model for ${langName(s.srcLang)} yet. Download one in Models, or switch speech recognition to Online Whisper in Settings."
            )
        }
        val needsApiKey = s.asr == AsrEngine.WHISPER || s.translate == TranslateEngine.LLM || s.voice == VoiceEngine.OPENAI
        if (needsApiKey && s.apiKey.isBlank()) {
            throw IllegalStateException("Add your API key in Settings → Online AI. A free Groq key covers speech recognition and translation.")
        }
        if (s.voice == VoiceEngine.GEMINI && s.geminiKey.isBlank()) {
            throw IllegalStateException("Add your Gemini API key in Settings → Online AI (free from Google AI Studio).")
        }
    }

    // ───────────────────────── AI dubbing pipeline ─────────────────────────

    fun startDubbing() = runJob { runPipeline() }

    private suspend fun runPipeline() {
        val s = _ui.value.settings
        val st0 = _ui.value
        val uri = st0.videoUri ?: return
        val src = s.srcLang
        val tgt = s.tgtLang
        validate(s)

        stage("Reading the original audio", 0f)
        val work = File(ctx.cacheDir, "work").apply { deleteRecursively(); mkdirs() }
        val orig = File(work, "orig.pcm")
        val hasAudio = AudioDecoder.decodeToPcm(ctx, uri, orig, OUT_RATE, 2) { p -> stage("Reading the original audio", p * 0.1f) }
        if (!hasAudio) throw IllegalStateException("This video has no audio track, so there is no speech to dub.")
        origPcm = orig
        val asr = File(work, "asr16.pcm")
        withContext(Dispatchers.IO) { convertPcmFile(orig, OUT_RATE, 2, asr, ASR_RATE, 1) }
        asrPcm = asr
        val wave = withContext(Dispatchers.IO) { waveform(asr, ASR_RATE, 20) }
        _ui.update { it.copy(waveform = wave) }

        stage("Recognising speech", 0.12f)
        val recognised: List<RawSeg> = when (s.asr) {
            AsrEngine.VOSK -> {
                val info = ModelManager.installedFor(ctx, src)!!
                VoskAsr.transcribe(ModelManager.modelDir(ctx, info), asr) { p -> stage("Recognising speech", 0.12f + 0.28f * p) }
            }
            AsrEngine.WHISPER ->
                WhisperAsr.transcribe(s, asr, if (src == "auto") null else src) { p -> stage("Recognising speech", 0.12f + 0.28f * p) }
        }
        val fixed = normalize(recognised.flatMap { splitLong(it) }.filter { it.text.isNotBlank() }, st0.durationMs)
        if (fixed.isEmpty()) throw IllegalStateException("No speech was found in this video.")

        stage("Translating", 0.4f)
        val srcName = if (src == "auto") "the original language" else langName(src)
        val texts: List<String> =
            if (s.translate == TranslateEngine.NONE || src == tgt) fixed.map { it.text }
            else when (s.translate) {
                TranslateEngine.MLKIT ->
                    MlKitTranslate.translateAll(src, tgt, fixed.map { it.text }) { p -> stage("Translating", 0.4f + 0.1f * p) }
                TranslateEngine.LLM ->
                    LlmTranslate.translate(s, srcName, langName(tgt), fixed.map { it.text to (it.endMs - it.startMs) / 1000.0 }) { p ->
                        stage("Translating", 0.4f + 0.1f * p)
                    }
                TranslateEngine.NONE -> fixed.map { it.text }
            }

        raw.clear(); fitted.clear(); nextId = 1
        val plain = fixed.mapIndexed { i, r -> Segment(nextId++, r.startMs, r.endMs, r.text, texts.getOrElse(i) { r.text }.trim()) }
        stage("Listening to the speaker's voice", 0.5f)
        val segs = analyzeVoice(plain)
        _ui.update { it.copy(segments = segs, selectedId = null) }
        voiceSegments(segs.map { it.id }, 0.52f, 0.48f)
        _ui.update { it.copy(notice = "Dub ready: ${segs.size} lines placed on the original timestamps.") }
    }

    /** Sorts, clamps and de-overlaps phrases so every line owns a clean slot on the timeline. */
    private fun normalize(src: List<RawSeg>, totalMs: Long): List<RawSeg> {
        val sorted = src.sortedBy { it.startMs }
        val out = ArrayList<RawSeg>()
        for ((i, sg) in sorted.withIndex()) {
            val start = sg.startMs.coerceAtLeast(0)
            var end = sg.endMs
            val next = sorted.getOrNull(i + 1)?.startMs
            if (next != null && end > next) end = next
            if (totalMs > 0 && end > totalMs) end = totalMs
            if (end - start < 150) continue
            out.add(RawSeg(start, end, sg.text))
        }
        return out
    }

    private suspend fun voiceSegments(ids: List<Int>, base: Float, span: Float) {
        val s = _ui.value.settings
        val sy = synth ?: makeSynth(ctx, s).also { synth = it }
        ids.forEachIndexed { i, id ->
            currentCoroutineContext().ensureActive()
            val seg = _ui.value.segments.firstOrNull { it.id == id } ?: return@forEachIndexed
            stage("Creating voice ${i + 1} of ${ids.size}", base + span * i / ids.size)
            if (seg.dubText.isBlank()) {
                raw.remove(id); fitted.remove(id)
                setSeg(seg.copy(fit = Fit.EMPTY, dubMs = 0, speed = 1f, dirty = false))
                return@forEachIndexed
            }
            val pcm = sy.synth(seg.dubText, s.tgtLang, VoiceStyle(seg.emotion, pickVoice(s)))
            raw[id] = trimSilence(pcm, DUB_RATE)
            refit(id)
        }
    }

    /** Re-runs only the timeline fit (no new TTS) for one line. */
    private suspend fun refit(id: Int) {
        val st = _ui.value
        val idx = st.segments.indexOfFirst { it.id == id }
        if (idx < 0) return
        val seg = st.segments[idx]
        val r = raw[id]
        if (r == null || r.isEmpty()) {
            fitted.remove(id)
            setSeg(seg.copy(fit = Fit.EMPTY, dubMs = 0, speed = 1f, dirty = false))
            return
        }
        val next = st.segments.getOrNull(idx + 1)?.startMs
        val res = withContext(Dispatchers.Default) {
            Sync.fit(r, seg.startMs, seg.endMs, next, st.durationMs, st.settings.exactFill)
        }
        fitted[id] = res.clip
        val cur = _ui.value.segments.firstOrNull { it.id == id } ?: return
        setSeg(cur.copy(speed = res.speed, fit = res.fit, dubMs = res.dubMs, dirty = false))
    }

    private fun setSeg(seg: Segment) =
        _ui.update { st -> st.copy(segments = st.segments.map { if (it.id == seg.id) seg else it }) }

    // ───────────────────────── editing ─────────────────────────

    fun editText(id: Int, t: String) = _ui.update { st ->
        st.copy(segments = st.segments.map { if (it.id == id) it.copy(dubText = t, dirty = true) else it })
    }

    fun nudge(id: Int, dStart: Long, dEnd: Long) {
        _ui.update { st ->
            val total = st.durationMs
            val list = st.segments.map { sg ->
                if (sg.id != id) sg else {
                    val ns = (sg.startMs + dStart).coerceAtLeast(0)
                    var ne = sg.endMs + dEnd
                    if (total > 0) ne = ne.coerceAtMost(total)
                    if (ne - ns < 300) sg else sg.copy(startMs = ns, endMs = ne)
                }
            }.sortedBy { it.startMs }
            st.copy(segments = list)
        }
        viewModelScope.launch {
            val segs = _ui.value.segments
            val idx = segs.indexOfFirst { it.id == id }
            if (idx > 0) refit(segs[idx - 1].id)
            refit(id)
        }
    }

    fun deleteSegment(id: Int) {
        raw.remove(id); fitted.remove(id)
        _ui.update { st ->
            st.copy(segments = st.segments.filter { it.id != id }, selectedId = if (st.selectedId == id) null else st.selectedId)
        }
    }

    fun addSegment(atMs: Long) {
        val total = _ui.value.durationMs
        val start = atMs.coerceIn(0, (total - 500).coerceAtLeast(0))
        val end = if (total > 0) (start + 2500).coerceAtMost(total) else start + 2500
        val seg = Segment(nextId++, start, end, "", "")
        _ui.update { st -> st.copy(segments = (st.segments + seg).sortedBy { it.startMs }, selectedId = seg.id) }
    }

    fun setExactFill(on: Boolean) {
        editSettings { it.copy(exactFill = on) }
        viewModelScope.launch { _ui.value.segments.forEach { refit(it.id) } }
    }

    fun regenerate(id: Int) = runJob { voiceSegments(listOf(id), 0f, 1f) }

    fun previewDub(id: Int) {
        val sg = _ui.value.segments.firstOrNull { it.id == id }
        val c = fitted[id] ?: return
        playClip(applyGain(c, (sg?.gain ?: 1f) * (sg?.emotion?.loud ?: 1f)))
    }

    private fun applyGain(c: ShortArray, g: Float): ShortArray =
        if (g == 1f) c else ShortArray(c.size) { (c[it] * g).toInt().coerceIn(-32768, 32767).toShort() }

    private fun playClip(c: ShortArray) {
        if (c.isEmpty()) return
        stopPreview()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(DUB_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(c.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(c, 0, c.size)
        t.play()
        track = t
    }

    fun stopPreview() {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    fun loadVoices() {
        viewModelScope.launch {
            val s = _ui.value.settings
            if (s.voice != VoiceEngine.SYSTEM) { _ui.update { it.copy(voices = emptyList()) }; return@launch }
            val sy = SystemSynth(ctx)
            try {
                val v = sy.voices(s.tgtLang)
                _ui.update { it.copy(voices = v) }
            } catch (_: Throwable) {
                _ui.update { it.copy(voices = emptyList()) }
            } finally {
                sy.close()
            }
        }
    }

    // ───────────────────────── voice studio ─────────────────────────

    /** Reads the real speaker (pitch, loudness, pace) and fills in each line's emotion, loudness match and the speaker's gender. */
    private suspend fun analyzeVoice(segs: List<Segment>): List<Segment> {
        val s = _ui.value.settings
        val fixed = if (s.emotion == Emotion.AUTO) null else s.emotion
        val needs = s.emotion == Emotion.AUTO || s.matchLoudness || s.voicePick == VoicePick.AUTO
        val file = asrPcm
        val r = if (needs && file != null && file.exists()) {
            withContext(Dispatchers.Default) {
                Prosody.analyze(file, segs.map { Prosody.Line(it.startMs, it.endMs, it.srcText) }, s.matchLoudness)
            }
        } else null
        val fem = r?.female
        speakerFemale = fem
        val info = if (r == null || fem == null) null
        else (if (fem) "The speaker sounds female" else "The speaker sounds male") + " (about ${r.medianF0.toInt()} Hz)"
        _ui.update { it.copy(speakerInfo = info) }
        return segs.mapIndexed { i, sg ->
            sg.copy(
                emotion = fixed ?: r?.emotions?.getOrNull(i) ?: Emotion.NEUTRAL,
                gain = if (s.matchLoudness) r?.gains?.getOrNull(i) ?: 1f else 1f
            )
        }
    }

    /** Which online voice speaks: by the speaker's gender (Auto), a fixed gender, or the voice the user picked. */
    private fun pickVoice(s: AppSettings): String? {
        if (s.voice == VoiceEngine.SYSTEM) return null
        val gem = s.voice == VoiceEngine.GEMINI
        val male = if (gem) GEMINI_AUTO_MALE else OPENAI_AUTO_MALE
        val female = if (gem) GEMINI_AUTO_FEMALE else OPENAI_AUTO_FEMALE
        return when (s.voicePick) {
            VoicePick.CUSTOM -> null
            VoicePick.MALE -> male
            VoicePick.FEMALE -> female
            VoicePick.AUTO -> when (speakerFemale) { true -> female; false -> male; null -> null }
        }
    }

    fun setSegEmotion(id: Int, e: Emotion) = _ui.update { st ->
        st.copy(segments = st.segments.map { if (it.id == id) it.copy(emotion = e, dirty = true) else it })
    }

    /** Applies the current Voice settings (engine, voice, emotion) to every line of the existing dub. */
    fun reapplyVoice() = runJob {
        stage("Listening to the speaker's voice", 0.05f)
        val segs = analyzeVoice(_ui.value.segments).map { it.copy(dirty = true) }
        _ui.update { it.copy(segments = segs) }
        voiceSegments(segs.map { it.id }, 0.1f, 0.9f)
        _ui.update { it.copy(notice = "Voice settings applied to ${segs.size} lines.") }
    }

    /** Plays a short sentence with the chosen voice and emotion. */
    fun testVoice(emotion: Emotion) = runJob {
        val s = _ui.value.settings
        val sy = synth ?: makeSynth(ctx, s).also { synth = it }
        stage("Creating a sample", 0.3f)
        val pcm = sy.synth(sampleText(s.tgtLang), s.tgtLang, VoiceStyle(emotion, pickVoice(s)))
        val clip = trimSilence(pcm, DUB_RATE)
        if (clip.isEmpty()) throw IllegalStateException("The voice returned no sound.")
        playClip(applyGain(clip, emotion.loud))
    }

    // ───────────────────────── export ─────────────────────────

    fun export() = runJob { doExport() }

    private suspend fun doExport() {
        val uri = _ui.value.videoUri ?: return
        val dirty = _ui.value.segments.filter { it.dirty }.map { it.id }
        if (dirty.isNotEmpty()) voiceSegments(dirty, 0f, 0.3f)
        val st = _ui.value
        val clips = st.segments.mapNotNull { sg ->
            fitted[sg.id]?.takeIf { it.isNotEmpty() }?.let { PlacedClip(sg.startMs, it, sg.gain * sg.emotion.loud) }
        }
        if (clips.isEmpty()) throw IllegalStateException("There is no dubbed speech yet. Run AI dubbing first.")
        val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "Dubbed_$stamp.mp4")
        val orig = origPcm?.takeIf { it.exists() }
        val cfg = MixConfig(st.settings.originalVolume, st.settings.dubVolume, st.settings.ducking)
        VideoExporter.export(ctx, uri, orig, clips, cfg, out) { p, label -> stage(label, 0.3f + 0.7f * p) }
        _ui.update { it.copy(resultPath = out.absolutePath, savedTo = null, screen = Screen.RESULT) }
    }

    fun saveResult() {
        val path = _ui.value.resultPath ?: return
        viewModelScope.launch {
            try {
                val where = withContext(Dispatchers.IO) { Storage.saveToGallery(ctx, File(path), File(path).name) }
                _ui.update { it.copy(savedTo = where) }
            } catch (e: Throwable) {
                _ui.update { it.copy(error = friendly(e)) }
            }
        }
    }

    // ───────────────────────── offline model downloads ─────────────────────────

    fun refreshModels() {
        viewModelScope.launch {
            val v = withContext(Dispatchers.IO) { VOSK_MODELS.filter { ModelManager.isInstalled(ctx, it) }.map { it.id }.toSet() }
            val m = runCatching { MlKitModels.installed() }.getOrDefault(emptySet())
            _ui.update { it.copy(voskInstalled = v, mlkitInstalled = m) }
        }
    }

    private fun setVoskProgress(id: String, p: Float) = _ui.update { it.copy(voskProgress = it.voskProgress + (id to p)) }

    fun downloadVosk(m: VoskModelInfo) {
        if (_ui.value.voskProgress.containsKey(m.id)) return
        viewModelScope.launch {
            setVoskProgress(m.id, 0f)
            try {
                ModelManager.download(ctx, m) { p -> setVoskProgress(m.id, p) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _ui.update { it.copy(error = friendly(e)) }
            } finally {
                _ui.update { it.copy(voskProgress = it.voskProgress - m.id) }
                refreshModels()
            }
        }
    }

    fun deleteVosk(m: VoskModelInfo) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ModelManager.delete(ctx, m) }
            refreshModels()
        }
    }

    fun downloadMl(lang: String) = mlJob(lang) { MlKitModels.download(lang) }
    fun deleteMl(lang: String) = mlJob(lang) { MlKitModels.delete(lang) }

    private fun mlJob(lang: String, block: suspend () -> Unit) {
        if (lang in _ui.value.mlkitBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(mlkitBusy = it.mlkitBusy + lang) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _ui.update { it.copy(error = friendly(e)) }
            } finally {
                _ui.update { it.copy(mlkitBusy = it.mlkitBusy - lang) }
                refreshModels()
            }
        }
    }

    override fun onCleared() {
        stopPreview()
        synth?.close()
        super.onCleared()
    }
}
