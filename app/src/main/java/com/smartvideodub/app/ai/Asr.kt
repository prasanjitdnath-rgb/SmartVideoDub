package com.smartvideodub.app.ai

import com.smartvideodub.app.audio.ASR_RATE
import com.smartvideodub.app.audio.Wav
import com.smartvideodub.app.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile

/** One recognised phrase with exact timestamps from the original audio. */
data class RawSeg(val startMs: Long, val endMs: Long, val text: String)

private data class Word(val s: Double, val e: Double, val w: String)

/** Long phrases are split at sentence ends (time shared by text length) so each dub line stays short. */
fun splitLong(seg: RawSeg, maxMs: Long = 9000): List<RawSeg> {
    if (seg.endMs - seg.startMs <= maxMs) return listOf(seg)
    val parts = Regex("(?<=[.!?\u0964\u3002\uFF01\uFF1F])\\s+").split(seg.text.trim()).filter { it.isNotBlank() }
    if (parts.size <= 1) return listOf(seg)
    val total = parts.sumOf { it.length }.toDouble()
    val dur = (seg.endMs - seg.startMs).toDouble()
    var t = seg.startMs.toDouble()
    val out = ArrayList<RawSeg>()
    for (p in parts) {
        val d = dur * p.length / total
        out.add(RawSeg(t.toLong(), (t + d).toLong(), p))
        t += d
    }
    return out
}

object VoskAsr {
    suspend fun transcribe(modelDir: File, pcm16kMono: File, onProgress: (Float) -> Unit): List<RawSeg> =
        withContext(Dispatchers.Default) {
            val words = ArrayList<Word>()
            val model = Model(modelDir.absolutePath)
            try {
                val rec = Recognizer(model, ASR_RATE.toFloat())
                try {
                    rec.setWords(true)
                    val total = pcm16kMono.length().coerceAtLeast(1L)
                    val buf = ByteArray(8000)
                    var done = 0L
                    FileInputStream(pcm16kMono).use { ins ->
                        while (true) {
                            ensureActive()
                            val n = ins.read(buf)
                            if (n < 0) break
                            if (rec.acceptWaveForm(buf, n)) collect(rec.result, words)
                            done += n
                            onProgress(done.toFloat() / total)
                        }
                    }
                    collect(rec.finalResult, words)
                } finally {
                    rec.close()
                }
            } finally {
                model.close()
            }
            groupWords(words)
        }

    private fun collect(json: String, out: MutableList<Word>) {
        val arr = JSONObject(json).optJSONArray("result") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Word(o.getDouble("start"), o.getDouble("end"), o.getString("word")))
        }
    }

    private fun groupWords(ws: List<Word>): List<RawSeg> {
        val out = ArrayList<RawSeg>()
        var cur = ArrayList<Word>()
        fun flush() {
            if (cur.isEmpty()) return
            val text = cur.joinToString(" ") { it.w }.replaceFirstChar { c -> c.uppercase() }
            out.add(RawSeg((cur.first().s * 1000).toLong(), (cur.last().e * 1000).toLong(), text))
            cur = ArrayList()
        }
        for (w in ws) {
            if (cur.isNotEmpty()) {
                val gap = w.s - cur.last().e
                val dur = w.e - cur.first().s
                if (gap > 0.45 || dur > 9.0 || cur.size >= 22) flush()
            }
            cur.add(w)
        }
        flush()
        return out
    }
}

/** OpenAI-compatible /audio/transcriptions (Groq free tier by default). Long audio is sent in 10-minute chunks. */
object WhisperAsr {
    suspend fun transcribe(s: AppSettings, pcm16kMono: File, lang: String?, onProgress: (Float) -> Unit): List<RawSeg> {
        require(s.apiKey.isNotBlank()) { "Add your API key in Settings → Online AI (a free Groq key works)." }
        val chunkSamples = ASR_RATE * 600L
        val totalSamples = pcm16kMono.length() / 2
        val chunks = ((totalSamples + chunkSamples - 1) / chunkSamples).toInt().coerceAtLeast(1)
        val out = ArrayList<RawSeg>()
        var offset = 0L
        var idx = 0
        RandomAccessFile(pcm16kMono, "r").use { raf ->
            while (offset < totalSamples) {
                currentCoroutineContext().ensureActive()
                val n = minOf(chunkSamples, totalSamples - offset).toInt()
                val data = ByteArray(n * 2)
                raf.seek(offset * 2)
                raf.readFully(data)
                val wav = Wav.header(data.size, ASR_RATE, 1) + data
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("model", s.whisperModel)
                    .addFormDataPart("response_format", "verbose_json")
                    .addFormDataPart("timestamp_granularities[]", "segment")
                    .apply { if (lang != null) addFormDataPart("language", lang) }
                    .addFormDataPart("file", "audio.wav", wav.toRequestBody("audio/wav".toMediaType()))
                    .build()
                val req = Request.Builder()
                    .url(s.apiBaseUrl.trimEnd('/') + "/audio/transcriptions")
                    .header("Authorization", "Bearer ${s.apiKey}")
                    .post(body).build()
                val j = Http.sendJson(req)
                val offMs = offset * 1000L / ASR_RATE
                val segs = j.optJSONArray("segments")
                if (segs != null) {
                    for (i in 0 until segs.length()) {
                        val o = segs.getJSONObject(i)
                        if (o.optDouble("no_speech_prob", 0.0) > 0.85) continue
                        val t = o.optString("text").trim()
                        if (t.isEmpty()) continue
                        out.add(RawSeg(offMs + (o.getDouble("start") * 1000).toLong(), offMs + (o.getDouble("end") * 1000).toLong(), t))
                    }
                } else {
                    val t = j.optString("text").trim()
                    if (t.isNotEmpty()) out.add(RawSeg(offMs, offMs + n * 1000L / ASR_RATE, t))
                }
                offset += n
                idx++
                onProgress(idx.toFloat() / chunks)
            }
        }
        return out
    }
}
