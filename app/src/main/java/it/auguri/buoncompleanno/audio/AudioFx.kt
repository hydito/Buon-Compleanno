package it.auguri.buoncompleanno.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File

/** Prepara (una volta sola, in background) i file WAV sintetizzati e li riproduce. */
class AudioFx(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var strike: MediaPlayer? = null
    private var music: MediaPlayer? = null
    private var applause: MediaPlayer? = null
    private var ready = false
    private var released = false

    private var musicWanted = false
    private var musicPaused = false
    private var applausePaused = false

    fun prepare() {
        Thread {
            val dir = ctx.cacheDir
            val fStrike = ensure(File(dir, "strike_v1.wav")) { Synth.strike() }
            val fMusic = ensure(File(dir, "song_v1.wav")) { Synth.birthdaySong() }
            val fApplause = ensure(File(dir, "applause_v1.wav")) { Synth.applause() }
            main.post {
                if (released) return@post
                strike = create(fStrike, false)
                music = create(fMusic, true)
                applause = create(fApplause, false)
                ready = true
                if (musicWanted) music?.start()
            }
        }.apply { name = "synth"; start() }
    }

    private fun ensure(f: File, gen: () -> ShortArray): File {
        if (!f.exists() || f.length() < 100) {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(Synth.toWav(gen()))
            tmp.renameTo(f)
        }
        return f
    }

    private fun create(f: File, loop: Boolean): MediaPlayer? = try {
        MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setDataSource(f.absolutePath)
            isLooping = loop
            prepare()
        }
    } catch (e: Exception) {
        null
    }

    private fun restart(p: MediaPlayer?) {
        p ?: return
        try {
            if (p.isPlaying) p.pause()
            p.seekTo(0)
            p.start()
        } catch (_: IllegalStateException) {
        }
    }

    private fun halt(p: MediaPlayer?) {
        p ?: return
        try {
            if (p.isPlaying) p.pause()
            p.seekTo(0)
        } catch (_: IllegalStateException) {
        }
    }

    fun playStrike() = restart(strike)

    fun startMusic() {
        musicWanted = true
        musicPaused = false
        if (ready) restart(music)
    }

    fun stopMusic() {
        musicWanted = false
        musicPaused = false
        halt(music)
    }

    fun playApplause() = restart(applause)

    fun stopApplause() {
        applausePaused = false
        halt(applause)
    }

    /** Ciclo di vita dell'Activity. */
    fun pauseAll() {
        try {
            music?.let { if (it.isPlaying) { it.pause(); musicPaused = true } }
            applause?.let { if (it.isPlaying) { it.pause(); applausePaused = true } }
        } catch (_: IllegalStateException) {
        }
    }

    fun resumeAll() {
        try {
            if (musicPaused && musicWanted) music?.start()
            if (applausePaused) applause?.start()
        } catch (_: IllegalStateException) {
        }
        musicPaused = false
        applausePaused = false
    }

    fun release() {
        released = true
        listOf(strike, music, applause).forEach { it?.release() }
        strike = null; music = null; applause = null
    }
}
