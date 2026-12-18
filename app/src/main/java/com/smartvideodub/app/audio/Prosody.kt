package com.smartvideodub.app.audio

import com.smartvideodub.app.data.Emotion
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Listens to the REAL speaker. For every original line it measures loudness, pitch, pitch movement and speaking pace,
 * compares them with the speaker's own usual values and turns the difference into an emotion for the dub
 * (excited, angry, happy, sad, calm, serious, whisper), a loudness match and the speaker's gender (from the pitch).
 * It is a prosody heuristic, not a mind reader: it is most reliable for clear, single-speaker speech.
 */
object Prosody {
    const val FEMALE_F0 = 165f

    class Line(val startMs: Long, val endMs: Long, val text: String)

    /** [gains] = loudness match per line (1.0 = same as the speaker's usual level). */
    class Result(val emotions: List<Emotion>, val gains: List<Float>, val medianF0: Float) {
        /** null when no pitch could be measured */
        val female: Boolean? get() = if (medianF0 <= 0f) null else medianF0 >= FEMALE_F0
    }

    class Feat(val db: Float, val f0: Float, val f0Var: Float, val voiced: Float, val rate: Float, val ok: Boolean)

    private class Base(val db: Float, val f0: Float, val f0Var: Float, val rate: Float)

    fun analyze(pcm16k: File, lines: List<Line>, matchLoudness: Boolean = true): Result {
        val feats = ArrayList<Feat>()
        RandomAccessFile(pcm16k, "r").use { raf ->
            val total = raf.length() / 2
            for (ln in lines) {
                val s = (ln.startMs * ASR_RATE / 1000).coerceIn(0L, total)
                val e = (ln.endMs * ASR_RATE / 1000).coerceIn(s, total)
                val n = (e - s).toInt()
                val bytes = ByteArray(n * 2)
                raf.seek(s * 2)
                raf.readFully(bytes)
                val x = ShortArray(n)
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(x)
                feats.add(features(x, ln.text, (ln.endMs - ln.startMs) / 1000.0))
            }
        }
        return decide(feats, lines.map { it.text }, matchLoudness)
    }

    /** Measures one line of 16 kHz mono speech. */
    fun features(x: ShortArray, text: String, durSec: Double): Feat {
        val bad = Feat(0f, 0f, 0f, 0f, 0f, false)
        val n = x.size / 2
        if (n < 512) return bad
        val d = FloatArray(n) { (x[2 * it] + x[2 * it + 1]) * (0.5f / 32768f) } // 8 kHz is plenty for pitch and level
        val frame = 256
        val hop = 128
        val frames = (n - frame) / hop + 1
        val rms = FloatArray(frames)
        for (i in 0 until frames) {
            var e = 0f
            val o = i * hop
            for (j in 0 until frame) e += d[o + j] * d[o + j]
            rms[i] = sqrt(e / frame)
        }
        val thr = max(0.003f, 0.2f * rms.max())
        var active = 0
        var dbSum = 0.0
        val f0s = ArrayList<Float>()
        val pre = FloatArray(frame + 1)
        val r = FloatArray(115)
        for (i in 0 until frames) {
            if (rms[i] < thr) continue
            active++
            dbSum += 20.0 * log10(rms[i].toDouble() + 1e-9)
            val f = pitch(d, i * hop, frame, pre, r)
            if (f > 0f) f0s.add(f)
        }
        if (active < 3) return bad
        val db = (dbSum / active).toFloat()
        val voiced = f0s.size.toFloat() / active
        var med = 0f
        var sd = 0f
        if (f0s.size >= 3) {
            med = median(f0s)
            var acc = 0.0
            for (f in f0s) { val st = 12.0 * log2((f / med).toDouble()); acc += st * st }
            sd = sqrt(acc / f0s.size).toFloat()
        }
        val words = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        val units = if (words <= 1 && text.length > 8) text.length / 2.5 else words.toDouble()
        val rate = (units / max(durSec, 0.3)).toFloat()
        return Feat(db, med, sd, voiced, rate, true)
    }

    /** Autocorrelation pitch of one 8 kHz frame, 70..400 Hz. 0 = unvoiced. */
    private fun pitch(d: FloatArray, off: Int, frame: Int, pre: FloatArray, r: FloatArray): Float {
        val minLag = 20
        val maxLag = 114
        pre[0] = 0f
        for (j in 0 until frame) pre[j + 1] = pre[j] + d[off + j] * d[off + j]
        if (pre[frame] < 1e-6f) return 0f
        var best = 0f
        for (lag in minLag..maxLag) {
            val m = frame - lag
            var c = 0f
            for (j in 0 until m) c += d[off + j] * d[off + j + lag]
            val ea = pre[m]
            val eb = pre[frame] - pre[lag]
            val v = if (ea > 1e-9f && eb > 1e-9f) c / sqrt(ea * eb) else 0f
            r[lag] = v
            if (v > best) best = v
        }
        if (best < 0.5f) return 0f
        for (lag in minLag + 1 until maxLag) {
            if (r[lag] >= 0.9f * best && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) return 8000f / lag
        }
        return 0f
    }

    /** Turns the measurements of all lines into one emotion and one loudness match per line. */
    fun decide(feats: List<Feat>, texts: List<String>, matchLoudness: Boolean = true): Result {
        val good = feats.filter { it.ok }
        val medF0 = median(good.map { it.f0 }.filter { it > 0f })
        if (good.size < 3) {
            return Result(feats.indices.map { textCue(texts.getOrElse(it) { "" }) }, feats.map { 1f }, medF0)
        }
        val base = Base(
            db = median(good.map { it.db }), f0 = medF0,
            f0Var = max(0.5f, median(good.map { it.f0Var }.filter { it > 0f })),
            rate = max(0.01f, median(good.map { it.rate }))
        )
        val emotions = feats.mapIndexed { i, f ->
            val e = if (f.ok) classify(f, base) else Emotion.NEUTRAL
            if (e == Emotion.NEUTRAL) textCue(texts.getOrElse(i) { "" }) else e
        }
        val gains = feats.map { f ->
            if (!f.ok || !matchLoudness) 1f else 10.0.pow((f.db - base.db) * 0.7 / 20.0).toFloat().coerceIn(0.7f, 1.4f)
        }
        return Result(emotions, gains, medF0)
    }

    private fun classify(f: Feat, b: Base): Emotion {
        val dDb = f.db - b.db
        val dSemi = if (f.f0 > 0f && b.f0 > 0f) (12.0 * log2((f.f0 / b.f0).toDouble())).toFloat() else 0f
        val vr = f.f0Var / b.f0Var
        val rr = f.rate / b.rate
        return when {
            f.voiced < 0.25f && dDb < -6f -> Emotion.WHISPER
            dDb > 4f && vr > 1.25f && dSemi > 1.0f -> Emotion.EXCITED
            dDb > 4f && dSemi <= 1.0f && rr > 1.0f -> Emotion.ANGRY
            dSemi > 1.0f && vr > 1.2f -> Emotion.HAPPY
            dDb < -3f && rr < 0.85f && dSemi < -0.5f -> Emotion.SAD
            dDb < -2.5f && vr < 0.85f -> Emotion.CALM
            rr < 0.8f && vr < 0.8f -> Emotion.SERIOUS
            else -> Emotion.NEUTRAL
        }
    }

    /** Written text can still carry a feeling when the voice itself is flat (needs punctuation, so mostly online recognition). */
    private fun textCue(t: String): Emotion =
        if (Regex("[!\uFF01]{2,}|\\?!|!\\?").containsMatchIn(t)) Emotion.EXCITED else Emotion.NEUTRAL

    private fun median(v: List<Float>): Float {
        if (v.isEmpty()) return 0f
        val s = v.sorted()
        return s[s.size / 2]
    }

}
