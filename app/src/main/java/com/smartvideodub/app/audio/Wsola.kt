package com.smartvideodub.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pitch-preserving time-scale modification (WSOLA).
 * tempo > 1 makes the clip shorter (faster speech), tempo < 1 longer. Output length is exactly input / tempo.
 */
object Wsola {
    fun stretch(input: ShortArray, rate: Int, tempo: Double): ShortArray {
        val win = ((rate * 0.032).toInt() / 2) * 2
        if (abs(tempo - 1.0) < 0.015 || input.size < win * 3) return input
        val hop = win / 2
        val seek = (rate * 0.010).toInt()
        val outLen = max(1, (input.size / tempo).roundToInt())
        val x = FloatArray(input.size) { input[it] / 32768f }
        val out = FloatArray(outLen + win * 2)
        val w = FloatArray(win) { (0.5 - 0.5 * cos(2.0 * PI * it / win)).toFloat() } // periodic Hann: 50% overlap sums to 1

        for (i in 0 until win) out[i] += x[i] * (if (i < hop) 1f else w[i])
        var last = 0
        var k = 1
        while (true) {
            val outPos = k * hop
            if (outPos >= outLen) break
            val nominal = (outPos * tempo).roundToInt()
            val target = last + hop
            var best = nominal.coerceIn(0, x.size - win)
            if (target + hop <= x.size) {
                var bestScore = -Float.MAX_VALUE
                val lo = max(0, nominal - seek)
                val hi = min(x.size - win, nominal + seek)
                var c = lo
                while (c <= hi) {
                    var s = 0f
                    var i = 0
                    while (i < hop) { s += x[c + i] * x[target + i]; i += 2 }
                    if (s > bestScore) { bestScore = s; best = c }
                    c += 2
                }
            }
            for (i in 0 until win) out[outPos + i] += x[best + i] * w[i]
            last = best
            k++
        }
        return ShortArray(outLen) { (out[it] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort() }
    }

    fun fadeOut(p: ShortArray, rate: Int, ms: Int = 40): ShortArray {
        val n = min(p.size, rate * ms / 1000)
        for (i in 0 until n) {
            val idx = p.size - n + i
            p[idx] = (p[idx] * (1f - (i + 1f) / n)).toInt().toShort()
        }
        return p
    }
}
