package com.smartvideodub.app.audio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Output audio track format of the exported video. */
const val OUT_RATE = 44100
/** All dubbed clips are kept as mono 16-bit at this rate. */
const val DUB_RATE = 24000
/** Speech recognition input rate. */
const val ASR_RATE = 16000

/**
 * Streaming linear-interpolation resampler + channel converter (1/2 channel out).
 * Feed interleaved 16-bit chunks; converted samples are handed to [sink].
 */
class StreamResampler(inRate: Int, private val inCh: Int, outRate: Int, private val outCh: Int) {
    private val step = inRate.toDouble() / outRate
    private var phase = 1.0
    private val last = FloatArray(outCh)
    private var outBuf = ShortArray(8192)

    fun process(input: ShortArray, count: Int, sink: (ShortArray, Int) -> Unit) {
        val n = count / inCh
        if (n == 0) return
        val v = FloatArray((n + 1) * outCh)
        System.arraycopy(last, 0, v, 0, outCh)
        for (i in 0 until n) {
            val b = i * inCh
            if (outCh == 1) {
                var s = 0f
                for (c in 0 until inCh) s += input[b + c]
                v[i + 1] = s / inCh
            } else {
                val l = input[b].toFloat()
                val r = if (inCh >= 2) input[b + 1].toFloat() else l
                v[(i + 1) * 2] = l
                v[(i + 1) * 2 + 1] = r
            }
        }
        val maxOut = ((n / step) + 4).toInt() * outCh
        if (outBuf.size < maxOut) outBuf = ShortArray(maxOut)
        var o = 0
        while (phase < n) {
            val i0 = phase.toInt()
            val f = (phase - i0).toFloat()
            for (c in 0 until outCh) {
                val a = v[i0 * outCh + c]
                val b2 = v[(i0 + 1) * outCh + c]
                outBuf[o++] = (a + (b2 - a) * f).roundToInt().coerceIn(-32768, 32767).toShort()
            }
            phase += step
        }
        phase -= n
        System.arraycopy(v, n * outCh, last, 0, outCh)
        sink(outBuf, o)
    }
}

fun OutputStream.writeShorts(a: ShortArray, n: Int) {
    val bb = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
    bb.asShortBuffer().put(a, 0, n)
    write(bb.array(), 0, n * 2)
}

/** Sequential reader for raw little-endian 16-bit PCM files. Missing data is zero-filled. */
class PcmReader(file: File) : Closeable {
    private val ins = BufferedInputStream(FileInputStream(file), 1 shl 16)
    private var bytes = ByteArray(0)

    fun read(dst: ShortArray, count: Int): Int {
        if (bytes.size < count * 2) bytes = ByteArray(count * 2)
        var total = 0
        while (total < count * 2) {
            val r = ins.read(bytes, total, count * 2 - total)
            if (r < 0) break
            total += r
        }
        val got = total / 2
        ByteBuffer.wrap(bytes, 0, got * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(dst, 0, got)
        java.util.Arrays.fill(dst, got, count, 0.toShort())
        return got
    }

    override fun close() = ins.close()
}

fun convertPcmFile(src: File, inRate: Int, inCh: Int, dst: File, outRate: Int, outCh: Int) {
    val rs = StreamResampler(inRate, inCh, outRate, outCh)
    val chunk = ShortArray(inCh * 8192)
    var remaining = src.length() / 2
    PcmReader(src).use { rd ->
        BufferedOutputStream(FileOutputStream(dst), 1 shl 16).use { os ->
            while (remaining > 0) {
                val n = min(chunk.size.toLong(), remaining).toInt()
                rd.read(chunk, n)
                rs.process(chunk, n) { b, c -> os.writeShorts(b, c) }
                remaining -= n
            }
        }
    }
}

/** Resample a whole in-memory clip. */
fun resampleOnce(pcm: ShortArray, inRate: Int, inCh: Int, outRate: Int, outCh: Int): ShortArray {
    if (inRate == outRate && inCh == outCh) return pcm
    var res = ShortArray(0)
    StreamResampler(inRate, inCh, outRate, outCh).process(pcm, pcm.size) { b, n -> res = b.copyOf(n) }
    return res
}

/** Peak envelope (0..1) with one value per [windowMs]; used for the timeline waveform. */
fun waveform(file: File, rate: Int, windowMs: Int): FloatArray {
    val win = rate * windowMs / 1000
    val total = (file.length() / 2 / win).toInt()
    val out = FloatArray(total)
    val buf = ShortArray(win)
    PcmReader(file).use { rd ->
        for (i in 0 until total) {
            rd.read(buf, win)
            var m = 0
            for (v in buf) { val a = abs(v.toInt()); if (a > m) m = a }
            out[i] = m / 32768f
        }
    }
    val mx = out.maxOrNull()?.takeIf { it > 0f } ?: 1f
    for (i in out.indices) out[i] = sqrt(out[i] / mx)
    return out
}

/** Remove digital silence at both ends so the clip starts exactly when speech starts. */
fun trimSilence(p: ShortArray, rate: Int, threshold: Int = 350, keepMs: Int = 20): ShortArray {
    var s = 0
    while (s < p.size && abs(p[s].toInt()) < threshold) s++
    var e = p.size - 1
    while (e > s && abs(p[e].toInt()) < threshold) e--
    if (s >= e) return ShortArray(0)
    val keep = rate * keepMs / 1000
    return p.copyOfRange(max(0, s - keep), min(p.size, e + keep + 1))
}

object Wav {
    class Parsed(val rate: Int, val channels: Int, val pcm: ShortArray)

    fun header(dataBytes: Int, rate: Int, ch: Int): ByteArray {
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + dataBytes); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(ch.toShort())
        bb.putInt(rate); bb.putInt(rate * ch * 2); bb.putShort((ch * 2).toShort()); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(dataBytes)
        return bb.array()
    }

    /** Tolerant WAV reader (PCM16 or float32; engines sometimes write bogus chunk sizes). */
    fun parse(b: ByteArray): Parsed {
        require(b.size > 44 && String(b, 0, 4) == "RIFF" && String(b, 8, 4) == "WAVE") { "Not a WAV file" }
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var fmt = 1; var ch = 1; var rate = 22050; var bits = 16
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4)
            val size = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                fmt = bb.getShort(body).toInt() and 0xFFFF
                ch = bb.getShort(body + 2).toInt()
                rate = bb.getInt(body + 4)
                bits = bb.getShort(body + 14).toInt()
            } else if (id == "data") {
                val len = if (size < 0 || body + size > b.size) b.size - body else size
                val pcm: ShortArray = if (bits == 32 && fmt == 3) {
                    val n = len / 4
                    ShortArray(n) { (bb.getFloat(body + it * 4) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort() }
                } else {
                    val n = len / 2
                    ShortArray(n) { bb.getShort(body + it * 2) }
                }
                return Parsed(rate, max(1, ch), pcm)
            }
            if (size < 0) break
            pos = body + size + (size and 1)
        }
        throw IllegalArgumentException("WAV has no audio data")
    }

    fun toDubClip(p: Parsed): ShortArray = resampleOnce(p.pcm, p.rate, p.channels, DUB_RATE, 1)
}
