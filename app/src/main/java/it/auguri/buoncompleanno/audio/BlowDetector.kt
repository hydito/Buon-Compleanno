package it.auguri.buoncompleanno.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.math.max

/** Ascolta il microfono su un thread dedicato e avvisa quando qualcuno soffia. */
class BlowDetector(private val listener: Listener) {

    interface Listener {
        fun onBlowLevel(intensity: Float)
        fun onBlow()
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var thread: Thread? = null
    private val analyzer = BlowAnalyzer(SR, FRAME)

    val isRunning get() = running

    /** Restituisce false se il microfono non è utilizzabile. Va chiamato solo con il permesso concesso. */
    @SuppressLint("MissingPermission")
    fun start(sensitivity: Int): Boolean {
        if (running) return true
        val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return false
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SR, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minBuf, FRAME * 4)
            )
        } catch (e: Exception) {
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        analyzer.sensitivity = sensitivity
        analyzer.reset()
        running = true
        thread = Thread {
            val buf = ShortArray(FRAME)
            var fired = false
            try {
                rec.startRecording()
                outer@ while (running) {
                    var off = 0
                    while (off < FRAME) {
                        if (!running) break@outer
                        val r = rec.read(buf, off, FRAME - off)
                        if (r <= 0) break@outer
                        off += r
                    }
                    val res = analyzer.process(buf)
                    main.post { if (running) listener.onBlowLevel(res.intensity) }
                    if (res.blown && !fired) {
                        fired = true
                        main.post { if (running) listener.onBlow() }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
        }.apply { name = "blow-detector"; start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    companion object {
        const val SR = 44100
        const val FRAME = 2048
    }
}
