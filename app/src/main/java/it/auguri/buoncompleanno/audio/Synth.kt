package it.auguri.buoncompleanno.audio

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Genera tutti i suoni dell'app via codice (nessun file audio esterno):
 *  - lo sfregamento + accensione del fiammifero
 *  - "Tanti auguri a te" (melodia di pubblico dominio) con accompagnamento, pensata per il loop
 *  - un applauso di folla
 */
object Synth {
    const val SR = 44100

    internal class Biquad(
        private val b0: Double, private val b1: Double, private val b2: Double,
        private val a1: Double, private val a2: Double
    ) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun p(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }

        companion object {
            fun bandPass(f: Double, q: Double, sr: Int = SR): Biquad {
                val w = 2 * PI * f / sr
                val alpha = sin(w) / (2 * q)
                val a0 = 1 + alpha
                return Biquad(alpha / a0, 0.0, -alpha / a0, -2 * cos(w) / a0, (1 - alpha) / a0)
            }

            fun lowPass(f: Double, q: Double = 0.707, sr: Int = SR): Biquad {
                val w = 2 * PI * f / sr
                val alpha = sin(w) / (2 * q)
                val c = cos(w)
                val a0 = 1 + alpha
                return Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
            }

            fun highPass(f: Double, q: Double = 0.707, sr: Int = SR): Biquad {
                val w = 2 * PI * f / sr
                val alpha = sin(w) / (2 * q)
                val c = cos(w)
                val a0 = 1 + alpha
                return Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
            }
        }
    }

    private fun noise(r: Random) = r.nextDouble() * 2 - 1

    private fun normalize(buf: DoubleArray, peak: Double): ShortArray {
        var m = 1e-9
        for (v in buf) m = max(m, abs(v))
        val g = peak / m
        return ShortArray(buf.size) { (buf[it] * g * 32767).toInt().coerceIn(-32767, 32767).toShort() }
    }

    // ------------------------------------------------------------------ fiammifero

    fun strike(seed: Int = 7): ShortArray {
        val r = Random(seed)
        val n = (SR * 1.3).toInt()
        val out = DoubleArray(n)

        // 1) sfregamento sulla carta vetrata
        val scratchEnd = 0.22
        val bp = Biquad.bandPass(3400.0, 0.8)
        val bp2 = Biquad.bandPass(1500.0, 1.1)
        var grit = 0.0
        for (i in 0 until (scratchEnd * SR).toInt()) {
            val t = i.toDouble() / SR
            if (r.nextDouble() < 0.006) grit = 0.5 + r.nextDouble()
            grit *= 0.996
            val env = min(1.0, t / 0.012) *
                (0.45 + 0.55 * abs(sin(t * 2 * PI * 28))) *
                (if (t > scratchEnd - 0.04) (scratchEnd - t) / 0.04 else 1.0)
            val x = noise(r)
            out[i] += (bp.p(x) * 1.0 + bp2.p(x) * 0.6) * env * (0.5 + grit)
        }

        // 2) "pop" di accensione
        val popStart = (0.19 * SR).toInt()
        val hp = Biquad.highPass(600.0)
        for (i in 0 until (0.05 * SR).toInt()) {
            val t = i.toDouble() / SR
            out[popStart + i] += hp.p(noise(r)) * exp(-t * 90) * 1.2
        }

        // 3) fiammata (whoosh) che si spegne in un fruscio
        val lp = Biquad.lowPass(700.0)
        val bpf = Biquad.bandPass(380.0, 0.6)
        val fStart = (0.18 * SR).toInt()
        for (i in fStart until n) {
            val t = (i - fStart).toDouble() / SR
            val env = (1 - exp(-t * 35)) * (0.25 + 0.75 * exp(-t * 4.0)) * min(1.0, (n - i) / (0.25 * SR))
            val x = noise(r)
            out[i] += (lp.p(x) * 2.2 + bpf.p(x) * 1.2) * env
        }

        // 4) piccoli scoppiettii
        repeat(14) {
            val t0 = 0.2 + r.nextDouble() * 0.8
            val s0 = (t0 * SR).toInt()
            val amp = 0.25 + r.nextDouble() * 0.5
            for (i in 0 until (0.004 * SR).toInt()) {
                val idx = s0 + i
                if (idx >= n) break
                out[idx] += noise(r) * amp * exp(-i / (0.0008 * SR))
            }
        }
        return normalize(out, 0.85)
    }

    // ------------------------------------------------------------------ musica

    /** Lunghezza di un movimento (secondi). */
    const val BEAT = 0.46

    private fun midiFreq(m: Int) = 440.0 * 2.0.pow((m - 69) / 12.0)

    /** Aggiunge una nota "pianoforte/carillon" nel buffer, con coda avvolta per un loop senza stacchi. */
    private fun addTone(buf: DoubleArray, startBeat: Double, beats: Double, midi: Int, amp: Double, bright: Double) {
        val f = midiFreq(midi)
        val dur = beats * BEAT
        val s0 = (startBeat * BEAT * SR).toInt()
        val total = ((dur + 0.45) * SR).toInt()
        val harm = doubleArrayOf(1.0, 0.5 * bright, 0.28 * bright, 0.16 * bright, 0.09 * bright, 0.05 * bright)
        val w = 2 * PI * f / SR
        for (i in 0 until total) {
            val t = i.toDouble() / SR
            val attack = min(1.0, t / 0.006)
            val rel = if (t > dur) exp(-(t - dur) * 14) else 1.0
            var v = 0.0
            for (k in harm.indices) {
                v += harm[k] * sin(w * (k + 1) * i) * exp(-t * (1.1 + k * 1.3))
            }
            buf[(s0 + i) % buf.size] += v * amp * attack * rel
        }
    }

    /**
     * "Tanti auguri a te" in Fa maggiore, 3/4, un'ottava sopra (suona meglio dagli altoparlanti del telefono).
     * Il buffer dura esattamente 28 movimenti ed è pensato per essere ripetuto all'infinito.
     */
    fun birthdaySong(): ShortArray {
        val totalBeats = 28
        val buf = DoubleArray((totalBeats * BEAT * SR).toInt())

        val C5 = 72; val D5 = 74; val E5 = 76; val F5 = 77; val G5 = 79; val A5 = 81; val Bb5 = 82; val C6 = 84
        // (nota, durata in movimenti)
        val melody = listOf(
            C5 to 0.75, C5 to 0.25, D5 to 1.0, C5 to 1.0, F5 to 1.0, E5 to 2.0,
            C5 to 0.75, C5 to 0.25, D5 to 1.0, C5 to 1.0, G5 to 1.0, F5 to 2.0,
            C5 to 0.75, C5 to 0.25, C6 to 1.0, A5 to 1.0, F5 to 1.0, E5 to 1.0, D5 to 2.0,
            Bb5 to 0.75, Bb5 to 0.25, A5 to 1.0, F5 to 1.0, G5 to 1.0, F5 to 3.0
        )
        var b = 0.0
        for ((m, d) in melody) {
            addTone(buf, b, d * 0.92, m, 0.55, 1.0)
            b += d
        }

        // accompagnamento "um-pa-pa": (inizio, durata battuta, basso, accordo)
        val F = Triple(53, 57, 60)      // Fa3, La3, Do4
        val C7 = Triple(48, 58, 64)     // Do3, Sib3, Mi4
        val Bb = Triple(46, 58, 62)     // Sib2, Sib3, Re4
        data class Bar(val start: Int, val len: Int, val ch: Triple<Int, Int, Int>)
        val bars = listOf(
            Bar(1, 3, F), Bar(4, 3, C7), Bar(7, 3, C7), Bar(10, 3, F),
            Bar(13, 3, F), Bar(16, 4, Bb), Bar(20, 3, F), Bar(23, 3, F), Bar(26, 2, F)
        )
        for (bar in bars) {
            addTone(buf, bar.start.toDouble(), 0.9, bar.ch.first, 0.42, 0.6)
            for (k in 1 until bar.len) {
                addTone(buf, (bar.start + k).toDouble(), 0.5, bar.ch.second, 0.17, 0.5)
                addTone(buf, (bar.start + k).toDouble(), 0.5, bar.ch.third, 0.17, 0.5)
            }
        }
        return normalize(buf, 0.85)
    }

    // ------------------------------------------------------------------ applauso

    fun applause(seed: Int = 11): ShortArray {
        val r = Random(seed)
        val dur = 7.0
        val n = (dur * SR).toInt()
        val out = DoubleArray(n)
        repeat(42) {
            val rate = 3.2 + r.nextDouble() * 3.0
            val bp = Biquad.bandPass(700 + r.nextDouble() * 2300, 0.8 + r.nextDouble())
            val startT = r.nextDouble() * 0.35
            val endT = 3.6 + r.nextDouble() * 3.2
            val loud = 0.4 + r.nextDouble() * 0.6
            var t = startT
            while (t < endT) {
                val len = 0.015 + r.nextDouble() * 0.02
                val s0 = (t * SR).toInt()
                val ln = (len * SR * 3).toInt()
                val fade = if (t > endT - 1.4) (endT - t) / 1.4 else 1.0
                val a = loud * fade * (0.6 + r.nextDouble() * 0.4)
                for (i in 0 until ln) {
                    val idx = s0 + i
                    if (idx >= n) break
                    val tt = i.toDouble() / SR
                    val e = min(1.0, tt / 0.0015) * exp(-tt / (len * 0.35))
                    out[idx] += bp.p(noise(r)) * e * a
                }
                t += 1.0 / rate * (0.85 + r.nextDouble() * 0.3)
            }
        }
        // brusio di sottofondo della folla
        val lp = Biquad.lowPass(420.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val env = min(1.0, t / 0.4) * (if (t > 4.0) max(0.0, (dur - t) / (dur - 4.0)) else 1.0)
            out[i] += lp.p(noise(r)) * 0.35 * env
        }
        return normalize(out, 0.9)
    }

    // ------------------------------------------------------------------ WAV

    fun toWav(pcm: ShortArray, sampleRate: Int = SR): ByteArray {
        val dataLen = pcm.size * 2
        val bos = ByteArrayOutputStream(44 + dataLen)
        fun i32(v: Int) { bos.write(v and 0xff); bos.write(v shr 8 and 0xff); bos.write(v shr 16 and 0xff); bos.write(v shr 24 and 0xff) }
        fun i16(v: Int) { bos.write(v and 0xff); bos.write(v shr 8 and 0xff) }
        bos.write("RIFF".toByteArray()); i32(36 + dataLen); bos.write("WAVE".toByteArray())
        bos.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(sampleRate); i32(sampleRate * 2); i16(2); i16(16)
        bos.write("data".toByteArray()); i32(dataLen)
        val bytes = ByteArray(dataLen)
        for (i in pcm.indices) {
            val v = pcm[i].toInt()
            bytes[2 * i] = (v and 0xff).toByte()
            bytes[2 * i + 1] = (v shr 8 and 0xff).toByte()
        }
        bos.write(bytes)
        return bos.toByteArray()
    }
}
