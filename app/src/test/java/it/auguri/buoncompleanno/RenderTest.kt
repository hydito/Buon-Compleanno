package it.auguri.buoncompleanno

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(org.robolectric.RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RenderTest {
    private val out = File(System.getProperty("renderDir") ?: "/tmp/render").apply { mkdirs() }

    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        FileOutputStream(File(out, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pump(v: View, seconds: Double) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        while (System.nanoTime() < end) { v.draw(c); Thread.sleep(16) }
    }

    private fun ev(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, action, x, y, 0))
    }

    private fun make(age: Int, name: String, mode: CakeView.Mode): CakeView {
        val act = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val v = CakeView(act)
        val w = 1233; val h = 2673
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        v.setInsets(72f, 60f)
        v.configure(age, name, mode)
        return v
    }

    private fun field(v: CakeView, n: String): Float {
        val f = CakeView::class.java.getDeclaredField(n); f.isAccessible = true
        return (f.get(v) as Number).toFloat()
    }
    private fun rect(v: CakeView, n: String): android.graphics.RectF {
        val f = CakeView::class.java.getDeclaredField(n); f.isAccessible = true
        return f.get(v) as android.graphics.RectF
    }

    private fun fullRun(age: Int, name: String, mode: CakeView.Mode, tag: String) {
        val v = make(age, name, mode)
        pump(v, 0.3)
        shot(v, "${tag}_1_idle")
        // prende il fiammifero e lo strofina
        val mx = field(v, "mx"); val my = field(v, "my"); val len = field(v, "mLen")
        val gx = mx + len * 0.6f; val gy = my
        ev(v, MotionEvent.ACTION_DOWN, gx, gy)
        val s = rect(v, "strikerRect")
        // porta la capocchia sopra la striscia (offset = dito - capocchia)
        var lit = false
        repeat(40) { i ->
            val hx = if (i % 2 == 0) s.left + 20 else s.right - 20
            val ang = field(v, "mAng"); val grab = field(v, "grabT")
            val fx = hx + Math.cos(ang.toDouble()).toFloat() * len * grab
            val fy = s.centerY() + Math.sin(ang.toDouble()).toFloat() * len * grab
            Thread.sleep(40)
            ev(v, MotionEvent.ACTION_MOVE, fx, fy)
            if (i == 3) shot(v, "${tag}_2_drag")
            if (v.state != CakeView.State.IDLE) { lit = true; return@repeat }
        }
        check(lit) { "il fiammifero non si è acceso" }
        ev(v, MotionEvent.ACTION_UP, 0f, 0f)
        pump(v, 0.15); shot(v, "${tag}_3_ignite")
        pump(v, 1.2); shot(v, "${tag}_4_lighting")
        var waited = 0
        while (v.state != CakeView.State.CELEBRATING && waited < 200) { pump(v, 0.05); waited++ }
        check(v.state == CakeView.State.CELEBRATING)
        v.setMicLevel(0.0f)
        pump(v, 1.0); shot(v, "${tag}_5_celebrating")
        v.setMicLevel(0.7f); pump(v, 0.4); shot(v, "${tag}_6_blowing")
        v.blowOut()
        pump(v, 0.7); shot(v, "${tag}_7_out_smoke")
        pump(v, 1.5); shot(v, "${tag}_8_confetti")
    }

    @Test fun candles18() = fullRun(18, "Giulia", CakeView.Mode.CANDLES, "c18")
    @Test fun number25() = fullRun(25, "Marco", CakeView.Mode.NUMBER, "n25")
    @Test fun candles90() { val v = make(90, "", CakeView.Mode.CANDLES); pump(v, 0.2); shot(v, "c90_idle") }
    @Test fun number7() { val v = make(7, "Sofia", CakeView.Mode.NUMBER); pump(v, 0.2); shot(v, "n7_idle") }
    @Test fun number104() { val v = make(104, "Nonna Maria Antonietta", CakeView.Mode.NUMBER); pump(v, 0.2); shot(v, "n104_idle") }
}
