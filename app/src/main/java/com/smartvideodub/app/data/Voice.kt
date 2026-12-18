package com.smartvideodub.app.data

/**
 * How a dubbed line should feel. AUTO = read the real speaker on every line (pitch, loudness, pace) and copy that feeling.
 * [geminiStyle] / [openAi] steer the online voices in plain language; [pitch] / [rate] steer the offline system voices;
 * [loud] is a loudness factor applied to the finished clip.
 */
enum class Emotion(
    val label: String, val geminiStyle: String, val openAi: String,
    val pitch: Float, val rate: Float, val loud: Float
) {
    AUTO("Auto: copy the real speaker's emotion", "", "", 1f, 1f, 1f),
    NEUTRAL("Neutral", "", "", 1f, 1f, 1f),
    HAPPY("Happy", "cheerfully and warmly, with a smile in the voice", "Speak in a happy, warm, smiling tone.", 1.08f, 1.05f, 1.05f),
    EXCITED("Excited", "with excitement and high energy", "Speak with high energy and excitement.", 1.15f, 1.12f, 1.12f),
    SAD("Sad", "in a sad, subdued, heavy voice", "Speak in a sad, subdued, heavy tone.", 0.90f, 0.88f, 0.85f),
    ANGRY("Angry", "angrily, with a hard, intense tone", "Speak in an angry, intense, forceful tone.", 0.95f, 1.10f, 1.18f),
    CALM("Calm", "calmly and gently", "Speak in a calm, soothing, relaxed tone.", 0.97f, 0.93f, 0.92f),
    SERIOUS("Serious", "in a serious, grave tone", "Speak in a serious, measured, grave tone.", 0.95f, 0.95f, 1.0f),
    WHISPER("Whisper", "in a soft whisper", "Whisper softly and quietly.", 1.0f, 0.90f, 0.60f);

    val isAuto: Boolean get() = this == AUTO
}

/** How the dubbing voice is chosen. */
enum class VoicePick(val label: String, val hint: String) {
    AUTO("Auto: match the real speaker", "Measures the speaker's pitch and picks a male or a female voice to match."),
    MALE("Male voice", "Always use the male default voice."),
    FEMALE("Female voice", "Always use the female default voice."),
    CUSTOM("Choose a voice myself", "Use the voice picked below.")
}

class OnlineVoice(val name: String, val style: String, val female: Boolean)

/** Gemini prebuilt voices with the style and gender Google lists for them. */
val GEMINI_VOICES = listOf(
    OnlineVoice("Zephyr", "Bright", true), OnlineVoice("Puck", "Upbeat", false),
    OnlineVoice("Charon", "Informative", false), OnlineVoice("Kore", "Firm", true),
    OnlineVoice("Fenrir", "Excitable", false), OnlineVoice("Leda", "Youthful", true),
    OnlineVoice("Orus", "Firm", false), OnlineVoice("Aoede", "Breezy", true),
    OnlineVoice("Callirrhoe", "Easy-going", true), OnlineVoice("Autonoe", "Bright", true),
    OnlineVoice("Enceladus", "Breathy", false), OnlineVoice("Iapetus", "Clear", false),
    OnlineVoice("Umbriel", "Easy-going", false), OnlineVoice("Algieba", "Smooth", false),
    OnlineVoice("Despina", "Smooth", true), OnlineVoice("Erinome", "Clear", true),
    OnlineVoice("Algenib", "Gravelly", false), OnlineVoice("Rasalgethi", "Informative", false),
    OnlineVoice("Laomedeia", "Upbeat", true), OnlineVoice("Achernar", "Soft", true),
    OnlineVoice("Alnilam", "Firm", false), OnlineVoice("Schedar", "Even", false),
    OnlineVoice("Gacrux", "Mature", true), OnlineVoice("Pulcherrima", "Forward", true),
    OnlineVoice("Achird", "Friendly", false), OnlineVoice("Zubenelgenubi", "Casual", false),
    OnlineVoice("Vindemiatrix", "Gentle", true), OnlineVoice("Sadachbia", "Lively", false),
    OnlineVoice("Sadaltager", "Knowledgeable", false), OnlineVoice("Sulafat", "Warm", true)
)

/** OpenAI-compatible voices (the emotion instructions need a gpt-4o based voice model). */
val OPENAI_VOICES = listOf("alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse")

const val GEMINI_AUTO_MALE = "Charon"
const val GEMINI_AUTO_FEMALE = "Kore"
const val OPENAI_AUTO_MALE = "onyx"
const val OPENAI_AUTO_FEMALE = "nova"

/** A short test sentence in the dub language (English when there is no entry). */
fun sampleText(lang: String): String = when (lang) {
    "hi" -> "नमस्ते, यह आपकी डब की गई आवाज़ का एक नमूना है।"
    "bn" -> "নমস্কার, এটি আপনার ডাব করা কণ্ঠস্বরের একটি নমুনা।"
    "es" -> "Hola, esta es una muestra de tu voz doblada."
    "fr" -> "Bonjour, ceci est un exemple de votre voix doublée."
    "de" -> "Hallo, das ist eine Probe Ihrer synchronisierten Stimme."
    "pt" -> "Olá, esta é uma amostra da sua voz dublada."
    "it" -> "Ciao, questo è un esempio della tua voce doppiata."
    "ru" -> "Здравствуйте, это образец вашего дублированного голоса."
    "ar" -> "مرحبًا، هذه عينة من صوتك المدبلج."
    "ja" -> "こんにちは、これは吹き替え音声のサンプルです。"
    "ko" -> "안녕하세요, 더빙된 목소리 샘플입니다."
    "zh" -> "你好，这是您配音声音的示例。"
    "tr" -> "Merhaba, bu seslendirme sesinizin bir örneğidir."
    "id" -> "Halo, ini adalah contoh suara dubbing Anda."
    else -> "Hello, this is a sample of your dubbed voice."
}
