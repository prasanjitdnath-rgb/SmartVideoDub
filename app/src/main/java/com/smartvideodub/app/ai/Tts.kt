package com.smartvideodub.app.ai

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.smartvideodub.app.audio.DUB_RATE
import com.smartvideodub.app.audio.Wav
import com.smartvideodub.app.audio.resampleOnce
import com.smartvideodub.app.data.AppSettings
import com.smartvideodub.app.data.Emotion
import com.smartvideodub.app.data.VoiceEngine
import com.smartvideodub.app.data.langName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class VoiceOpt(val name: String, val label: String)

/** How one line should sound: its emotion and, for online engines, which voice speaks it (null = the chosen voice). */
data class VoiceStyle(val emotion: Emotion = Emotion.NEUTRAL, val voice: String? = null)

/** Text → mono 16-bit speech at [DUB_RATE]. */
interface Synth {
    suspend fun synth(text: String, lang: String, style: VoiceStyle = VoiceStyle()): ShortArray
    fun close() {}
}

fun makeSynth(ctx: Context, s: AppSettings): Synth = when (s.voice) {
    VoiceEngine.SYSTEM -> SystemSynth(ctx, s.sysVoiceName)
    VoiceEngine.GEMINI -> GeminiSynth(s)
    VoiceEngine.OPENAI -> OpenAiSynth(s)
}

/** Offline: the voices installed on the phone (Google / Samsung / other TTS engines). */
class SystemSynth(private val ctx: Context, private val voiceName: String = "") : Synth {
    private var tts: TextToSpeech? = null
    private var curLang = ""

    private suspend fun ready(): TextToSpeech {
        tts?.let { return it }
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<TextToSpeech> { cont ->
                var t: TextToSpeech? = null
                t = TextToSpeech(ctx.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts = t
                        cont.resume(t!!)
                    } else {
                        cont.resumeWithException(
                            IllegalStateException("The Android text-to-speech engine could not start. Install or enable one in system settings.")
                        )
                    }
                }
            }
        }
    }

    suspend fun voices(lang: String): List<VoiceOpt> {
        val t = ready()
        val all = runCatching { t.voices }.getOrNull() ?: return emptyList()
        return all.filter { it.locale.language == lang }.sortedBy { it.name }
            .map { VoiceOpt(it.name, it.name + if (it.isNetworkConnectionRequired) " (needs internet)" else "") }
    }

    override suspend fun synth(text: String, lang: String, style: VoiceStyle): ShortArray {
        val t = ready()
        if (lang != curLang) {
            val r = t.setLanguage(Locale.forLanguageTag(lang))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                throw IllegalStateException(
                    "No offline voice for ${langName(lang)} is installed. Open Models → System voices to install one, or pick an online voice in Settings."
                )
            }
            curLang = lang
            if (voiceName.isNotBlank()) {
                runCatching { t.voices }.getOrNull()
                    ?.firstOrNull { it.name == voiceName && it.locale.language == lang }
                    ?.let { t.setVoice(it) }
            }
        }
        // offline voices cannot act: emotion becomes pitch and pace
        t.setPitch(style.emotion.pitch)
        t.setSpeechRate(style.emotion.rate)
        val f = File.createTempFile("tts", ".wav", ctx.cacheDir)
        try {
            val id = UUID.randomUUID().toString()
            val done = CompletableDeferred<Boolean>()
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) done.complete(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id) done.complete(false) }
                override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id) done.complete(false) }
            })
            if (t.synthesizeToFile(text, Bundle(), f, id) != TextToSpeech.SUCCESS) {
                throw IllegalStateException("The text-to-speech engine refused the request.")
            }
            val ok = withTimeoutOrNull(60_000) { done.await() } ?: false
            if (!ok) throw IllegalStateException("The text-to-speech engine failed on: ${text.take(40)}")
            return Wav.toDubClip(Wav.parse(f.readBytes()))
        } finally {
            f.delete()
        }
    }

    override fun close() {
        tts?.shutdown()
        tts = null
    }
}

/** Online: Gemini TTS through the Gemini Developer API (free tier, key from Google AI Studio). */
class GeminiSynth(private val s: AppSettings) : Synth {
    override suspend fun synth(text: String, lang: String, style: VoiceStyle): ShortArray {
        require(s.geminiKey.isNotBlank()) { "Add your Gemini API key in Voice settings." }
        val spoken = if (style.emotion.geminiStyle.isBlank()) text else "Say ${style.emotion.geminiStyle}: $text"
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", spoken)))))
            .put(
                "generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig", JSONObject().put(
                            "voiceConfig", JSONObject().put(
                                "prebuiltVoiceConfig", JSONObject().put("voiceName", style.voice ?: s.geminiVoice)
                            )
                        )
                    )
            )
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${s.geminiTtsModel}:generateContent")
            .header("x-goog-api-key", s.geminiKey)
            .post(body.toString().toRequestBody(Http.JSON)).build()
        val j = Http.sendJson(req)
        val inline = try {
            val part = j.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0)
            part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
        } catch (_: JSONException) {
            null
        } ?: throw IllegalStateException("Gemini returned no audio for: ${text.take(40)}")
        val bytes = Base64.decode(inline.getString("data"), Base64.DEFAULT)
        val mime = inline.optString("mimeType", "")
        val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
        val pcm = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
        return resampleOnce(pcm, rate, 1, DUB_RATE, 1)
    }
}

/** Online: any OpenAI-compatible /audio/speech endpoint. */
class OpenAiSynth(private val s: AppSettings) : Synth {
    override suspend fun synth(text: String, lang: String, style: VoiceStyle): ShortArray {
        require(s.apiKey.isNotBlank()) { "Add your API key in Settings → Online AI." }
        val body = JSONObject().put("model", s.openAiTtsModel).put("input", text)
            .put("voice", style.voice ?: s.openAiTtsVoice).put("response_format", "wav")
        if (style.emotion.openAi.isNotBlank() && s.openAiTtsModel.startsWith("gpt-4o")) body.put("instructions", style.emotion.openAi)
        val req = Request.Builder()
            .url(s.apiBaseUrl.trimEnd('/') + "/audio/speech")
            .header("Authorization", "Bearer ${s.apiKey}")
            .post(body.toString().toRequestBody(Http.JSON)).build()
        return Wav.toDubClip(Wav.parse(Http.sendRetry(req)))
    }
}
