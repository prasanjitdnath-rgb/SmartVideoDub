package com.smartvideodub.app.ai

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.smartvideodub.app.data.AppSettings
import kotlinx.coroutines.tasks.await
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

object MlKitTranslate {
    suspend fun translateAll(src: String, tgt: String, texts: List<String>, onProgress: (Float) -> Unit): List<String> {
        val s = TranslateLanguage.fromLanguageTag(src)
            ?: throw IllegalStateException("ML Kit has no offline pack for '$src'. Use the online AI translator instead.")
        val t = TranslateLanguage.fromLanguageTag(tgt)
            ?: throw IllegalStateException("ML Kit has no offline pack for '$tgt'. Use the online AI translator instead.")
        val translator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(t).build()
        )
        try {
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            val out = ArrayList<String>()
            texts.forEachIndexed { i, tx ->
                out.add(translator.translate(tx).await())
                onProgress((i + 1f) / texts.size)
            }
            return out
        } finally {
            translator.close()
        }
    }
}

object MlKitModels {
    fun supported(lang: String) = TranslateLanguage.fromLanguageTag(lang) != null

    suspend fun installed(): Set<String> =
        RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await()
            .map { it.language }.toSet()

    suspend fun download(lang: String) {
        val tag = TranslateLanguage.fromLanguageTag(lang) ?: throw IllegalStateException("Unsupported language")
        RemoteModelManager.getInstance()
            .download(TranslateRemoteModel.Builder(tag).build(), DownloadConditions.Builder().build()).await()
    }

    suspend fun delete(lang: String) {
        val tag = TranslateLanguage.fromLanguageTag(lang) ?: return
        RemoteModelManager.getInstance().deleteDownloadedModel(TranslateRemoteModel.Builder(tag).build()).await()
    }
}

/** Dubbing-aware translation through any OpenAI-compatible chat endpoint (Groq, Gemini, OpenAI...). */
object LlmTranslate {
    /** [lines] = (text, seconds available). */
    suspend fun translate(
        s: AppSettings, srcName: String, tgtName: String, lines: List<Pair<String, Double>>, onProgress: (Float) -> Unit
    ): List<String> {
        require(s.apiKey.isNotBlank()) { "Add your API key in Settings → Online AI (a free Groq or Gemini key works)." }
        val out = ArrayList<String>()
        val batch = 25
        var i = 0
        while (i < lines.size) {
            val part = lines.subList(i, minOf(i + batch, lines.size))
            val res = requestBatch(s, srcName, tgtName, part) ?: requestBatch(s, srcName, tgtName, part)
            out.addAll(res ?: part.map { it.first })
            i += batch
            onProgress(minOf(i, lines.size).toFloat() / lines.size)
        }
        return out
    }

    private suspend fun requestBatch(
        s: AppSettings, srcName: String, tgtName: String, part: List<Pair<String, Double>>
    ): List<String>? {
        val sys = "You are a professional dubbing translator. Translate each spoken line from $srcName to $tgtName " +
            "in natural spoken language and keep proper names. Every line comes with the seconds available for it: " +
            "keep the translation short enough to be spoken in about that time (shorten the wording if needed, never add information). " +
            "Reply with ONLY a JSON array of exactly ${part.size} strings in the same order, with no commentary."
        val user = JSONArray()
        part.forEach { user.put(JSONObject().put("seconds", Math.round(it.second * 10) / 10.0).put("text", it.first)) }
        val body = JSONObject()
            .put("model", s.chatModel)
            .put("temperature", 0.3)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", sys))
                    .put(JSONObject().put("role", "user").put("content", user.toString()))
            )
        val req = Request.Builder()
            .url(s.apiBaseUrl.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${s.apiKey}")
            .post(body.toString().toRequestBody(Http.JSON)).build()
        val j = Http.sendJson(req)
        val content = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: return null
        val a = content.indexOf('[')
        val b = content.lastIndexOf(']')
        if (a < 0 || b <= a) return null
        return try {
            val arr = JSONArray(content.substring(a, b + 1))
            if (arr.length() != part.size) return null
            List(arr.length()) { idx ->
                val v = arr.get(idx)
                if (v is JSONObject) v.optString("text") else v.toString()
            }
        } catch (_: Exception) {
            null
        }
    }
}
