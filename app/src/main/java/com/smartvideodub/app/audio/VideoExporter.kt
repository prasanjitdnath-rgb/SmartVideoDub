package com.smartvideodub.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

class PlacedClip(val startMs: Long, val pcm: ShortArray, val gain: Float)
class MixConfig(val origVol: Float, val dubVol: Float, val ducking: Boolean)

private const val MIX_BLOCK = 2048

/**
 * Builds the dubbed video:
 *  1. original audio (44.1 kHz stereo PCM) + dubbed clips are mixed sample-accurately on one timeline
 *     whose length equals the video track length, then encoded to AAC;
 *  2. the original video stream is copied untouched (no re-encode, no quality loss) and the new audio
 *     track is interleaved by timestamp, so picture and sound stay locked together.
 */
object VideoExporter {

    suspend fun export(
        ctx: Context, videoUri: Uri, origPcm: File?, clips: List<PlacedClip>, cfg: MixConfig,
        out: File, onProgress: (Float, String) -> Unit
    ) = withContext(Dispatchers.IO) {
        var rotation = 0
        var retrMs = 0L
        val retr = MediaMetadataRetriever()
        try {
            retr.setDataSource(ctx, videoUri)
            rotation = retr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            retrMs = retr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            retr.release()
        }
        var durationUs = 0L
        val probe = MediaExtractor()
        try {
            probe.setDataSource(ctx, videoUri, null)
            for (i in 0 until probe.trackCount) {
                val f = probe.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                    if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = f.getLong(MediaFormat.KEY_DURATION)
                    break
                }
            }
        } finally {
            probe.release()
        }
        if (durationUs <= 0) durationUs = retrMs * 1000
        require(durationUs > 0) { "Could not read the video length." }

        out.parentFile?.mkdirs()
        val tmpAudio = File(out.parentFile, "mix_${System.nanoTime()}.m4a")
        try {
            onProgress(0f, "Mixing dubbed and original audio")
            mixToAac(origPcm, clips, cfg, durationUs, tmpAudio) { p -> onProgress(p * 0.8f, "Mixing dubbed and original audio") }
            onProgress(0.8f, "Merging audio with video")
            remux(ctx, videoUri, tmpAudio, out, rotation) { p -> onProgress(0.8f + 0.2f * p, "Merging audio with video") }
            onProgress(1f, "Done")
        } finally {
            tmpAudio.delete()
        }
    }

    private class Mixer(private val reader: PcmReader?, clips: List<PlacedClip>, private val cfg: MixConfig) {
        private val sorted = clips.filter { it.pcm.isNotEmpty() }.sortedBy { it.startMs }
        private val startF = LongArray(sorted.size) { sorted[it].startMs * OUT_RATE / 1000 }
        private val lenF = LongArray(sorted.size) { sorted[it].pcm.size.toLong() * OUT_RATE / DUB_RATE }
        private val orig = ShortArray(MIX_BLOCK * 2)
        private val active = ArrayList<Int>()
        private var next = 0
        private var duck = 1f

        fun mix(frame0: Long, n: Int, out: ShortArray) {
            if (reader != null) reader.read(orig, n * 2) else java.util.Arrays.fill(orig, 0, n * 2, 0.toShort())
            while (next < sorted.size && startF[next] < frame0 + n) { active.add(next); next++ }
            active.removeAll { startF[it] + lenF[it] <= frame0 }
            for (i in 0 until n) {
                val f = frame0 + i
                var dub = 0f
                var any = false
                for (ci in active) {
                    val rel = f - startF[ci]
                    if (rel < 0 || rel >= lenF[ci]) continue
                    val p = sorted[ci].pcm
                    val sp = rel * DUB_RATE.toDouble() / OUT_RATE
                    val i0 = sp.toInt()
                    if (i0 >= p.size) continue
                    any = true
                    val a = p[i0].toInt()
                    val b = if (i0 + 1 < p.size) p[i0 + 1].toInt() else a
                    dub += (a + (b - a) * (sp - i0).toFloat()) * sorted[ci].gain
                }
                val target = if (cfg.ducking && any) 0.35f else 1f
                duck += (target - duck) * (if (target < duck) 0.004f else 0.0004f)
                val og = cfg.origVol * duck
                val d = dub * cfg.dubVol
                out[2 * i] = soft(orig[2 * i] * og + d)
                out[2 * i + 1] = soft(orig[2 * i + 1] * og + d)
            }
        }

        private fun soft(v: Float): Short {
            val x = v / 32768f
            val a = abs(x)
            val y = if (a <= 0.8f) x else sign(x) * (0.8f + 0.2f * tanh((a - 0.8f) / 0.2f))
            return (y * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private suspend fun mixToAac(
        origPcm: File?, clips: List<PlacedClip>, cfg: MixConfig, durationUs: Long, out: File, onProgress: (Float) -> Unit
    ) {
        val totalFrames = durationUs * OUT_RATE / 1_000_000L
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, OUT_RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var mux: MediaMuxer? = null
        var muxStarted = false
        val reader = origPcm?.let { PcmReader(it) }
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var track = -1
            val mixer = Mixer(reader, clips, cfg)
            val block = ShortArray(MIX_BLOCK * 2)
            val info = MediaCodec.BufferInfo()
            var frame = 0L
            var inputDone = false
            var outputDone = false

            fun drain(timeoutUs: Long) {
                while (true) {
                    val oi = enc.dequeueOutputBuffer(info, timeoutUs)
                    when {
                        oi == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = mux!!.addTrack(enc.outputFormat)
                            mux!!.start()
                            muxStarted = true
                        }
                        oi >= 0 -> {
                            val ob = enc.getOutputBuffer(oi)!!
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && muxStarted) {
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                mux!!.writeSampleData(track, ob, info)
                            }
                            enc.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outputDone = true; return }
                        }
                    }
                }
            }

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val ii = enc.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val ib = enc.getInputBuffer(ii)!!
                        ib.clear()
                        val left = totalFrames - frame
                        val ptsUs = frame * 1_000_000L / OUT_RATE
                        if (left <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val n = min(min(MIX_BLOCK.toLong(), left), (ib.capacity() / 4).toLong()).toInt()
                            mixer.mix(frame, n, block)
                            ib.order(ByteOrder.nativeOrder()).asShortBuffer().put(block, 0, n * 2)
                            enc.queueInputBuffer(ii, 0, n * 4, ptsUs, 0)
                            frame += n
                            if ((frame / MIX_BLOCK) % 32L == 0L) onProgress((frame.toFloat() / totalFrames).coerceIn(0f, 1f))
                        }
                    }
                }
                drain(if (inputDone) 10_000 else 0)
            }
            if (muxStarted) { mux.stop(); muxStarted = false }
        } finally {
            reader?.close()
            try { enc.stop() } catch (_: Exception) {}
            enc.release()
            try { if (muxStarted) mux?.stop() } catch (_: Exception) {}
            mux?.release()
        }
    }

    private suspend fun remux(ctx: Context, videoUri: Uri, audio: File, out: File, rotation: Int, onProgress: (Float) -> Unit) {
        val vEx = MediaExtractor()
        val aEx = MediaExtractor()
        var mux: MediaMuxer? = null
        var started = false
        try {
            vEx.setDataSource(ctx, videoUri, null)
            var vt = -1
            for (i in 0 until vEx.trackCount) {
                if ((vEx.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) { vt = i; break }
            }
            require(vt >= 0) { "No video track found in this file." }
            vEx.selectTrack(vt)
            val vFmt = vEx.getTrackFormat(vt)
            val vDur = if (vFmt.containsKey(MediaFormat.KEY_DURATION)) vFmt.getLong(MediaFormat.KEY_DURATION) else 0L
            aEx.setDataSource(audio.absolutePath)
            aEx.selectTrack(0)

            mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) mux.setOrientationHint(rotation)
            val vi = try {
                mux.addTrack(vFmt)
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("This video's codec cannot be stored in an MP4 without re-encoding. Try an H.264/H.265 MP4 video.")
            }
            val ai = mux.addTrack(aEx.getTrackFormat(0))
            mux.start()
            started = true

            val buf = ByteBuffer.allocateDirect(8 shl 20)
            val info = MediaCodec.BufferInfo()
            var counter = 0
            while (true) {
                val vT = vEx.sampleTime
                val aT = aEx.sampleTime
                if (vT < 0 && aT < 0) break
                val useVideo = vT >= 0 && (aT < 0 || vT <= aT)
                val ex = if (useVideo) vEx else aEx
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n < 0) { ex.advance(); continue }
                val flags = if (useVideo) ex.sampleFlags else MediaCodec.BUFFER_FLAG_KEY_FRAME
                info.set(0, n, ex.sampleTime, flags)
                mux.writeSampleData(if (useVideo) vi else ai, buf, info)
                ex.advance()
                if (++counter % 200 == 0) {
                    currentCoroutineContext().ensureActive()
                    if (vDur > 0 && useVideo) onProgress((vT.toFloat() / vDur).coerceIn(0f, 1f))
                }
            }
            mux.stop()
            started = false
        } finally {
            try { if (started) mux?.stop() } catch (_: Exception) {}
            mux?.release()
            vEx.release()
            aEx.release()
        }
    }
}
