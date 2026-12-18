package com.smartvideodub.app.data

import android.content.Context

enum class AsrEngine(val label: String, val online: Boolean) {
    VOSK("Vosk speech models (downloaded)", false),
    WHISPER("Whisper API (Groq free tier or OpenAI)", true)
}

enum class TranslateEngine(val label: String, val online: Boolean) {
    MLKIT("Google ML Kit language packs (downloaded)", false),
    LLM("AI chat model (Groq, Gemini or OpenAI)", true),
    NONE("No translation (re-voice in the same language)", false)
}

enum class VoiceEngine(val label: String, val online: Boolean) {
    SYSTEM("Android system voices", false),
    GEMINI("Gemini voices (free tier)", true),
    OPENAI("OpenAI-compatible voices", true)
}

/** How well a dubbed line fits its original time slot. */
enum class Fit { OK, FAST, TRIMMED, EMPTY }

data class Language(val code: String, val name: String)

val LANGUAGES = listOf(
    Language("en", "English"), Language("hi", "Hindi"), Language("bn", "Bengali"),
    Language("ta", "Tamil"), Language("te", "Telugu"), Language("mr", "Marathi"),
    Language("gu", "Gujarati"), Language("kn", "Kannada"), Language("ur", "Urdu"),
    Language("es", "Spanish"), Language("fr", "French"), Language("de", "German"),
    Language("pt", "Portuguese"), Language("it", "Italian"), Language("ru", "Russian"),
    Language("ar", "Arabic"), Language("tr", "Turkish"), Language("id", "Indonesian"),
    Language("vi", "Vietnamese"), Language("ja", "Japanese"), Language("ko", "Korean"),
    Language("zh", "Chinese")
)

fun langName(code: String): String =
    if (code == "auto") "Auto-detect" else LANGUAGES.firstOrNull { it.code == code }?.name ?: code

data class Segment(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val srcText: String,
    val dubText: String,
    val speed: Float = 1f,
    val fit: Fit = Fit.EMPTY,
    val dubMs: Long = 0,
    val gain: Float = 1f,
    val dirty: Boolean = true,
    val emotion: Emotion = Emotion.NEUTRAL
)

data class AppSettings(
    val asr: AsrEngine = AsrEngine.VOSK,
    val translate: TranslateEngine = TranslateEngine.MLKIT,
    val voice: VoiceEngine = VoiceEngine.SYSTEM,
    val srcLang: String = "en",
    val tgtLang: String = "hi",
    // OpenAI-compatible endpoint (Groq by default: free tier)
    val apiBaseUrl: String = "https://api.groq.com/openai/v1",
    val apiKey: String = "",
    val whisperModel: String = "whisper-large-v3-turbo",
    val chatModel: String = "llama-3.3-70b-versatile",
    val openAiTtsModel: String = "gpt-4o-mini-tts",
    val openAiTtsVoice: String = "alloy",
    // Gemini (free tier)
    val geminiKey: String = "",
    val geminiTtsModel: String = "gemini-3.1-flash-tts-preview",
    val geminiVoice: String = "Kore",
    // System voice
    val sysVoiceName: String = "",
    // Voice studio: who speaks and how it feels
    val voicePick: VoicePick = VoicePick.AUTO,
    val emotion: Emotion = Emotion.AUTO,
    val matchLoudness: Boolean = true,
    // Mix
    val originalVolume: Float = 0.5f,
    val dubVolume: Float = 1.0f,
    val ducking: Boolean = true,
    val exactFill: Boolean = false
)

class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            asr = enumOf(sp.getString("asr", null), d.asr),
            translate = enumOf(sp.getString("translate", null), d.translate),
            voice = enumOf(sp.getString("voice", null), d.voice),
            srcLang = sp.getString("srcLang", d.srcLang) ?: d.srcLang,
            tgtLang = sp.getString("tgtLang", d.tgtLang) ?: d.tgtLang,
            apiBaseUrl = sp.getString("apiBaseUrl", d.apiBaseUrl) ?: d.apiBaseUrl,
            apiKey = sp.getString("apiKey", d.apiKey) ?: d.apiKey,
            whisperModel = sp.getString("whisperModel", d.whisperModel) ?: d.whisperModel,
            chatModel = sp.getString("chatModel", d.chatModel) ?: d.chatModel,
            openAiTtsModel = sp.getString("openAiTtsModel", d.openAiTtsModel) ?: d.openAiTtsModel,
            openAiTtsVoice = sp.getString("openAiTtsVoice", d.openAiTtsVoice) ?: d.openAiTtsVoice,
            geminiKey = sp.getString("geminiKey", d.geminiKey) ?: d.geminiKey,
            geminiTtsModel = sp.getString("geminiTtsModel", d.geminiTtsModel) ?: d.geminiTtsModel,
            geminiVoice = sp.getString("geminiVoice", d.geminiVoice) ?: d.geminiVoice,
            sysVoiceName = sp.getString("sysVoiceName", d.sysVoiceName) ?: d.sysVoiceName,
            voicePick = enumOf(sp.getString("voicePick", null), d.voicePick),
            emotion = enumOf(sp.getString("emotion", null), d.emotion),
            matchLoudness = sp.getBoolean("matchLoudness", d.matchLoudness),
            originalVolume = sp.getFloat("originalVolume", d.originalVolume),
            dubVolume = sp.getFloat("dubVolume", d.dubVolume),
            ducking = sp.getBoolean("ducking", d.ducking),
            exactFill = sp.getBoolean("exactFill", d.exactFill)
        )
    }

    fun save(s: AppSettings) {
        sp.edit()
            .putString("asr", s.asr.name).putString("translate", s.translate.name).putString("voice", s.voice.name)
            .putString("srcLang", s.srcLang).putString("tgtLang", s.tgtLang)
            .putString("apiBaseUrl", s.apiBaseUrl).putString("apiKey", s.apiKey)
            .putString("whisperModel", s.whisperModel).putString("chatModel", s.chatModel)
            .putString("openAiTtsModel", s.openAiTtsModel).putString("openAiTtsVoice", s.openAiTtsVoice)
            .putString("geminiKey", s.geminiKey).putString("geminiTtsModel", s.geminiTtsModel)
            .putString("geminiVoice", s.geminiVoice).putString("sysVoiceName", s.sysVoiceName)
            .putString("voicePick", s.voicePick.name).putString("emotion", s.emotion.name)
            .putBoolean("matchLoudness", s.matchLoudness)
            .putFloat("originalVolume", s.originalVolume).putFloat("dubVolume", s.dubVolume)
            .putBoolean("ducking", s.ducking).putBoolean("exactFill", s.exactFill)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, def: T): T =
        runCatching { enumValueOf<T>(name ?: "") }.getOrDefault(def)
}
