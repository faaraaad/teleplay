package com.teleplay.app.voice

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class VoiceAction { PAUSE, NEXT, BACK, SHUFFLE }

private const val WIN = 400 // 25 ms at 16 kHz
private const val HOP = 160 // 10 ms
private const val NFFT = 512
private const val MELS = 26
const val DIMS = 12

private val window = FloatArray(WIN) { (0.54 - 0.46 * cos(2 * PI * it / (WIN - 1))).toFloat() }
private val melBank: Array<DoubleArray> = run {
    fun mel(hz: Double) = 2595 * log10(1 + hz / 700)
    fun hz(mel: Double) = 700 * (10.0.pow(mel / 2595) - 1)
    val lo = mel(60.0)
    val hi = mel(7600.0)
    val edges = DoubleArray(MELS + 2) { hz(lo + (hi - lo) * it / (MELS + 1)) * NFFT / 16_000 }
    Array(MELS) { m ->
        val (l, c, r) = Triple(edges[m], edges[m + 1], edges[m + 2])
        DoubleArray(NFFT / 2 + 1) { b -> if (b <= l || b >= r) 0.0 else if (b <= c) (b - l) / (c - l) else (r - b) / (r - c) }
    }
}
// Starts at coefficient 1: coefficient 0 is loudness, so mic gain and distance do not matter.
private val dct = Array(DIMS) { k -> DoubleArray(MELS) { n -> cos(PI * (k + 1) * (n + 0.5) / MELS) } }

/** MFCC sound features of 16 kHz mono [audio], one row per 10 ms. */
fun mfcc(audio: FloatArray): Array<FloatArray> {
    val count = if (audio.size < WIN) 0 else 1 + (audio.size - WIN) / HOP
    val re = DoubleArray(NFFT)
    val im = DoubleArray(NFFT)
    val logMel = DoubleArray(MELS)
    return Array(count) { f ->
        val start = f * HOP
        for (i in 0 until NFFT) {
            im[i] = 0.0
            re[i] = if (i >= WIN) 0.0 else {
                val s = start + i
                (audio[s] - if (s > 0) 0.97f * audio[s - 1] else 0f).toDouble() * window[i]
            }
        }
        fft(re, im)
        for (m in 0 until MELS) {
            var e = 0.0
            val w = melBank[m]
            for (b in w.indices) if (w[b] > 0) e += w[b] * (re[b] * re[b] + im[b] * im[b])
            logMel[m] = ln(e + 1e-10)
        }
        FloatArray(DIMS) { k -> dct[k].indices.sumOf { dct[k][it] * logMel[it] }.toFloat() }
    }
}

private fun fft(re: DoubleArray, im: DoubleArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
        j = j xor bit
        if (i < j) {
            re[i] = re[j].also { re[j] = re[i] }
            im[i] = im[j].also { im[j] = im[i] }
        }
    }
    var len = 2
    while (len <= n) {
        val wr = cos(-2 * PI / len)
        val wi = sin(-2 * PI / len)
        for (i in 0 until n step len) {
            var cr = 1.0
            var ci = 0.0
            for (k in 0 until len / 2) {
                val a = i + k
                val b = a + len / 2
                val tr = re[b] * cr - im[b] * ci
                val ti = re[b] * ci + im[b] * cr
                re[b] = re[a] - tr; im[b] = im[a] - ti
                re[a] += tr; im[a] += ti
                cr = (cr * wr - ci * wi).also { ci = cr * wi + ci * wr }
            }
        }
        len = len shl 1
    }
}

private fun dist(a: FloatArray, b: FloatArray): Float {
    var s = 0f
    for (i in a.indices) { val d = a[i] - b[i]; s += d * d }
    return sqrt(s)
}

/**
 * Average frame distance of [template] at its best place inside [audio], which may hold extra sound
 * before and after (dynamic time warping, free start and end). Speed may differ up to 2x either way.
 */
fun matchCost(template: Array<FloatArray>, audio: Array<FloatArray>): Float {
    val n = template.size
    val m = audio.size
    val inf = Float.POSITIVE_INFINITY
    if (n == 0 || m == 0) return inf
    var older = FloatArray(m) { inf } // cumulative cost, row i - 2
    var prev = FloatArray(m) { inf } // row i - 1
    var cur = FloatArray(m)
    var prevDist = FloatArray(m)
    var curDist = FloatArray(m)
    for (i in 0 until n) {
        for (j in 0 until m) {
            val d = dist(template[i], audio[j])
            curDist[j] = d
            cur[j] = if (i == 0) d else {
                // Steps (1,1), (1,2), (2,1); each template frame is counted exactly once on every path.
                var best = inf
                if (j >= 1) best = minOf(prev[j - 1], older[j - 1] + prevDist[j])
                if (j >= 2) best = minOf(best, prev[j - 2])
                best + d
            }
        }
        older = prev.also { prev = cur; cur = older }
        prevDist = curDist.also { curDist = prevDist }
    }
    return prev.min() / n
}

/**
 * Picks the action whose samples sound closest. Distance is judged against how much that action's own
 * samples differ from each other, so it adapts to the speaker and the mic.
 */
class Matcher(samples: Map<VoiceAction, List<Array<FloatArray>>>, sensitivity: Float) {
    // shortcut: limits are a guess from synthetic tests (a 10% faster repeat scored 1.6); tune from VoiceDiag logs.
    val limit = 1.3f + 0.9f * sensitivity
    private val actions = samples.mapNotNull { (action, list) ->
        val spread = list.flatMap { a -> list.filter { it !== a }.map { b -> matchCost(a, b) } }.filter { it.isFinite() }
        if (spread.isEmpty()) null else Triple(action, list, spread.average().toFloat())
    }
    val isEmpty get() = actions.isEmpty()

    fun ratios(features: Array<FloatArray>): Map<VoiceAction, Float> =
        actions.associate { (action, list, spread) -> action to list.minOf { matchCost(it, features) } / spread }

    fun pick(ratios: Map<VoiceAction, Float>): VoiceAction? = ratios.minByOrNull { it.value }?.takeIf { it.value < limit }?.key
}

/** The recorded samples, stored as features (not playable audio) in the app's private storage. */
object VoiceSamples {
    fun dir(filesDir: File) = File(filesDir, "voice_samples")

    private fun files(dir: File, action: VoiceAction) =
        dir.listFiles { f -> f.name.startsWith(action.name + "_") }.orEmpty().sortedBy { it.name }

    fun count(dir: File, action: VoiceAction) = files(dir, action).size

    fun add(dir: File, action: VoiceAction, features: Array<FloatArray>) {
        dir.mkdirs()
        DataOutputStream(File(dir, "${action.name}_${System.currentTimeMillis()}.bin").outputStream().buffered()).use { out ->
            out.writeInt(features.size)
            features.forEach { row -> row.forEach(out::writeFloat) }
        }
    }

    fun clear(dir: File, action: VoiceAction) = files(dir, action).forEach { it.delete() }

    fun load(dir: File): Map<VoiceAction, List<Array<FloatArray>>> = VoiceAction.entries.associateWith { action ->
        files(dir, action).map { file ->
            DataInputStream(file.inputStream().buffered()).use { input ->
                Array(input.readInt()) { FloatArray(DIMS) { input.readFloat() } }
            }
        }
    }
}
