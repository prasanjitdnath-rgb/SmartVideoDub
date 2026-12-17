package com.smartvideodub.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder

object AudioDecoder {
    /**
     * Decodes the first audio track of [uri] to raw 16-bit little-endian PCM ([outRate], [outCh] = 1 or 2).
     * Returns false when the video has no audio track.
     */
    suspend fun decodeToPcm(
        ctx: Context, uri: Uri, out: File, outRate: Int, outCh: Int, onProgress: (Float) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return@withContext false
            ex.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(fmt, null, null, 0)
            dec.start()

            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var enc = AudioFormat.ENCODING_PCM_16BIT
            var rs = StreamResampler(rate, ch, outRate, outCh)
            var tmp = ShortArray(16384)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var firstBuffer = true

            BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { os ->
                while (!outputDone) {
                    ensureActive()
                    if (!inputDone) {
                        val ii = dec.dequeueInputBuffer(10_000)
                        if (ii >= 0) {
                            val ib = dec.getInputBuffer(ii)!!
                            val n = ex.readSampleData(ib, 0)
                            if (n < 0) {
                                dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val oi = dec.dequeueOutputBuffer(info, 10_000)
                    when {
                        oi >= 0 -> {
                            if (info.size > 0) {
                                val ob = dec.getOutputBuffer(oi)!!
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                ob.order(ByteOrder.nativeOrder())
                                val count: Int
                                if (enc == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val fb = ob.asFloatBuffer()
                                    count = fb.remaining()
                                    if (tmp.size < count) tmp = ShortArray(count)
                                    for (i in 0 until count) tmp[i] = (fb.get() * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                } else {
                                    val sb = ob.asShortBuffer()
                                    count = sb.remaining()
                                    if (tmp.size < count) tmp = ShortArray(count)
                                    sb.get(tmp, 0, count)
                                }
                                if (firstBuffer) {
                                    firstBuffer = false
                                    // Some videos start their audio track late: pad silence so the original audio stays on the video clock.
                                    val lead = info.presentationTimeUs
                                    if (lead > 20_000L) {
                                        var left = (lead * outRate / 1_000_000L) * outCh
                                        val zeros = ShortArray(outCh * 4096)
                                        while (left > 0) {
                                            val z = minOf(left, zeros.size.toLong()).toInt()
                                            os.writeShorts(zeros, z)
                                            left -= z
                                        }
                                    }
                                }
                                rs.process(tmp, count) { b, c -> os.writeShorts(b, c) }
                                if (durUs > 0) onProgress((info.presentationTimeUs.toFloat() / durUs).coerceIn(0f, 1f))
                            }
                            dec.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val nf = dec.outputFormat
                            rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            enc = if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING)) nf.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            else AudioFormat.ENCODING_PCM_16BIT
                            rs = StreamResampler(rate, ch, outRate, outCh)
                        }
                    }
                }
            }
            true
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            ex.release()
        }
    }
}
