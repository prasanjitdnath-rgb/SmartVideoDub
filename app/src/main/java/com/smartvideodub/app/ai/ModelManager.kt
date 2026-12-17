package com.smartvideodub.app.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

data class VoskModelInfo(val id: String, val lang: String, val label: String, val sizeMb: Int) {
    val url: String get() = "https://alphacephei.com/vosk/models/$id.zip"
}

/** Small offline speech-recognition models (Apache-2.0, https://alphacephei.com/vosk/models). */
val VOSK_MODELS = listOf(
    VoskModelInfo("vosk-model-small-en-us-0.15", "en", "English (US)", 40),
    VoskModelInfo("vosk-model-small-en-in-0.4", "en", "English (India)", 36),
    VoskModelInfo("vosk-model-small-hi-0.22", "hi", "Hindi", 42),
    VoskModelInfo("vosk-model-small-es-0.42", "es", "Spanish", 39),
    VoskModelInfo("vosk-model-small-fr-0.22", "fr", "French", 41),
    VoskModelInfo("vosk-model-small-de-0.15", "de", "German", 45),
    VoskModelInfo("vosk-model-small-pt-0.3", "pt", "Portuguese", 31),
    VoskModelInfo("vosk-model-small-it-0.22", "it", "Italian", 48),
    VoskModelInfo("vosk-model-small-ru-0.22", "ru", "Russian", 45),
    VoskModelInfo("vosk-model-small-tr-0.3", "tr", "Turkish", 35),
    VoskModelInfo("vosk-model-small-ja-0.22", "ja", "Japanese", 48),
    VoskModelInfo("vosk-model-small-cn-0.22", "zh", "Chinese", 42),
    VoskModelInfo("vosk-model-small-ko-0.22", "ko", "Korean", 82)
)

object ModelManager {
    private fun root(ctx: Context) = File(ctx.filesDir, "vosk")
    fun modelDir(ctx: Context, m: VoskModelInfo) = File(root(ctx), m.id)
    fun isInstalled(ctx: Context, m: VoskModelInfo) = File(modelDir(ctx, m), "am").isDirectory
    fun installedFor(ctx: Context, lang: String): VoskModelInfo? =
        VOSK_MODELS.firstOrNull { it.lang == lang && isInstalled(ctx, it) }

    fun delete(ctx: Context, m: VoskModelInfo) {
        modelDir(ctx, m).deleteRecursively()
    }

    suspend fun download(ctx: Context, m: VoskModelInfo, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val r = root(ctx).apply { mkdirs() }
        val zip = File(r, "${m.id}.zip.part")
        val tmp = File(r, "_tmp_${m.id}")
        try {
            tmp.deleteRecursively()
            tmp.mkdirs()
            Http.client.newCall(Request.Builder().url(m.url).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw HttpException(resp.code, "Download failed (HTTP ${resp.code}).")
                val body = resp.body ?: throw IOException("Empty download")
                val total = body.contentLength()
                body.byteStream().use { ins ->
                    zip.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            ensureActive()
                            val n = ins.read(buf)
                            if (n < 0) break
                            os.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(0.9f * done / total)
                        }
                    }
                }
            }
            val canon = tmp.canonicalPath
            ZipInputStream(BufferedInputStream(zip.inputStream())).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    ensureActive()
                    val f = File(tmp, e.name)
                    if (!f.canonicalPath.startsWith(canon)) throw SecurityException("Unsafe path in model archive")
                    if (e.isDirectory) {
                        f.mkdirs()
                    } else {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { zis.copyTo(it) }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            val inner = tmp.listFiles()?.firstOrNull { it.isDirectory } ?: throw IOException("The model archive was empty.")
            val dest = modelDir(ctx, m)
            dest.deleteRecursively()
            if (!inner.renameTo(dest)) throw IOException("Could not install the model.")
            onProgress(1f)
        } finally {
            zip.delete()
            tmp.deleteRecursively()
        }
    }
}
