package it.auguri.buoncompleanno.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Riconosce il soffio nel microfono distinguendolo dalla musica che l'app sta suonando.
 *
 * Il soffio sul microfono è un rumore a banda larga e forte (soprattutto in basso),
 * mentre la musica è "tonale": l'energia sta in poche righe armoniche.
 * Per ogni blocco di campioni misuriamo:
 *  - il volume (dBFS) rispetto a un livello di fondo che si adatta (musica compresa);
 *  - la "piattezza spettrale" per bande, pesata per energia (≈0.5 per rumore, ≈0 per note).
 * Se entrambe superano le soglie per un tempo minimo, è un soffio.
 */
class BlowAnalyzer(private val sampleRate: Int, val frameSize: Int = 2048) {

    /** 0 = bassa, 1 = media, 2 = alta */
    var sensitivity = 1

    data class Result(val intensity: Float, val blown: Boolean, val db: Double, val flatness: Double)

    private val re = DoubleArray(frameSize)
    private val im = DoubleArray(frameSize)
    private val window = DoubleArray(frameSize) { 0.5 - 0.5 * cos(2 * PI * it / (frameSize - 1)) }
    private val bands = arrayOf(150.0 to 400.0, 400.0 to 1000.0, 1000.0 to 2500.0, 2500.0 to 5500.0)
        .map { (lo, hi) -> (lo * frameSize / sampleRate).toInt() to (hi * frameSize / sampleRate).toInt() }
    private val frameSec = frameSize.toDouble() / sampleRate

    private var frames = 0
    private var baseline = -60.0
    private var score = 0.0

    fun reset() {
        frames = 0; baseline = -60.0; score = 0.0
    }

    private val deltaDb get() = when (sensitivity) { 0 -> 9.0; 2 -> 3.5; else -> 6.0 }
    private val flatThr get() = when (sensitivity) { 0 -> 0.30; 2 -> 0.15; else -> 0.22 }
    private val needSec get() = when (sensitivity) { 0 -> 0.40; 2 -> 0.20; else -> 0.28 }
    private val minDb get() = when (sensitivity) { 0 -> -32.0; 2 -> -46.0; else -> -40.0 }

    fun process(buf: ShortArray): Result {
        var sq = 0.0
        for (i in 0 until frameSize) {
            val v = buf[i] / 32768.0
            sq += v * v
            re[i] = v * window[i]
            im[i] = 0.0
        }
        val db = 20 * log10(sqrt(sq / frameSize) + 1e-9)
        fft(re, im)

        var wSum = 0.0
        var eSum = 0.0
        for ((lo, hi) in bands) {
            var logSum = 0.0
            var sum = 0.0
            val cnt = hi - lo + 1
            for (k in lo..hi) {
                val p = re[k] * re[k] + im[k] * im[k] + 1e-14
                logSum += ln(p)
                sum += p
            }
            val flat = exp(logSum / cnt) / (sum / cnt)
            wSum += flat * sum
            eSum += sum
        }
        val flatness = if (eSum > 0) wSum / eSum else 0.0

        frames++
        val calib = (0.4 / frameSec).toInt().coerceAtLeast(1)
        if (frames <= calib) {
            baseline = if (frames == 1) db else baseline + (db - baseline) / frames
            return Result(0f, false, db, flatness)
        }

        val above = db - baseline
        val noisy = flatness > flatThr
        val strong = db > -12 && flatness > flatThr * 0.6
        val candidate = (above > deltaDb && db > minDb && noisy) || strong
        if (candidate) {
            score += frameSec
        } else {
            score = max(0.0, score - frameSec * 0.5)
            baseline += (db - baseline) * 0.05
        }
        val intensity = if (flatness > flatThr * 0.6) (above / (deltaDb + 10.0)).coerceIn(0.0, 1.0) else 0.0
        return Result(intensity.toFloat(), score >= needSec, db, flatness)
    }

    companion object {
        fun fft(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2 * PI / len
                val wr = cos(ang); val wi = sin(ang)
                val half = len / 2
                var i = 0
                while (i < n) {
                    var cr = 1.0; var ci = 0.0
                    for (k in 0 until half) {
                        val a = i + k; val b = a + half
                        val vr = re[b] * cr - im[b] * ci
                        val vi = re[b] * ci + im[b] * cr
                        re[b] = re[a] - vr; im[b] = im[a] - vi
                        re[a] += vr; im[a] += vi
                        val ncr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr
                        cr = ncr
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
