package it.auguri.buoncompleanno.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin
import kotlin.random.Random

class BlowAnalyzerTest {
    private val sr = Synth.SR
    private val song = Synth.birthdaySong()

    /** Musica "captata" dal microfono: attenuata, con un po' di rumore e di distorsione. */
    private fun musicSample(i: Int, gain: Double, r: Random): Double {
        val m = song[i % song.size] / 32768.0 * gain
        return m + (r.nextDouble() * 2 - 1) * 0.002 + 0.1 * m * m
    }

    /** Soffio: rumore forte, pesato verso le basse, con raffiche. */
    private class Blow(seed: Int) {
        val r = Random(seed)
        val lp = Synth.Biquad.lowPass(500.0)
        val lp2 = Synth.Biquad.lowPass(3000.0)
        fun next(i: Int, amp: Double): Double {
            val gust = 0.75 + 0.25 * sin(i * 2 * Math.PI * 6 / 44100.0)
            val x = r.nextDouble() * 2 - 1
            val v = (lp.p(x) * 1.5 + lp2.p(x) * 0.6) * amp * gust
            return v.coerceIn(-0.99, 0.99) // saturazione del microfono
        }
    }

    private fun run(seconds: Double, sens: Int, gen: (Int) -> Double): Boolean {
        val a = BlowAnalyzer(sr, 2048).apply { sensitivity = sens }
        val buf = ShortArray(2048)
        val frames = (seconds * sr / 2048).toInt()
        var idx = 0
        repeat(frames) {
            for (k in 0 until 2048) buf[k] = (gen(idx++) * 32767).toInt().coerceIn(-32767, 32767).toShort()
            if (a.process(buf).blown) return true
        }
        return false
    }

    @Test
    fun musicAloneNeverTriggers() {
        for (sens in 0..2) for (gain in listOf(0.05, 0.2, 0.5, 0.9)) {
            val r = Random(1)
            assertFalse("sens=$sens gain=$gain", run(30.0, sens) { musicSample(it, gain, r) })
        }
    }

    @Test
    fun quietRoomDoesNotTrigger() {
        val r = Random(2)
        for (sens in 0..2) assertFalse(run(10.0, sens) { (r.nextDouble() * 2 - 1) * 0.003 })
    }

    @Test
    fun blowOverMusicTriggers() {
        for (sens in 0..2) {
            val r = Random(3)
            val blow = Blow(4)
            val start = 3 * sr
            assertTrue("sens=$sens", run(5.0, sens) {
                val m = musicSample(it, 0.3, r)
                if (it > start) (m + blow.next(it, 1.2)).coerceIn(-1.0, 1.0) else m
            })
        }
    }

    @Test
    fun gentleBlowTriggersOnHighSensitivity() {
        val r = Random(5)
        val blow = Blow(6)
        assertTrue(run(5.0, 2) {
            val m = musicSample(it, 0.1, r)
            if (it > 2 * sr) m + blow.next(it, 0.3) else m
        })
    }

    @Test
    fun synthBuffersAreSane() {
        val s = Synth.strike(); val a = Synth.applause()
        assertTrue(s.isNotEmpty() && a.isNotEmpty())
        assertTrue(song.size == (28 * Synth.BEAT * sr).toInt())
        assertTrue(Synth.toWav(s).size == 44 + s.size * 2)
    }
}
