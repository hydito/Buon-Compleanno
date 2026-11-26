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
        pump(v, 0.15); shot(v, "${tag}_3_ignite")
        // il dito porta la fiamma su ogni stoppino
        val cf = CakeView::class.java.getDeclaredField("candles"); cf.isAccessible = true
        val list = cf.get(v) as List<*>
        fun wick(o: Any, n: String): Float { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; return f.getFloat(o) }
        fun litOf(o: Any): Boolean { val f = o.javaClass.getDeclaredField("lit"); f.isAccessible = true; return f.getBoolean(o) }
        val dpx = v.resources.displayMetrics.density
        fun moveFlameTo(x: Float, y: Float) {
            val ang = field(v, "mAng").toDouble(); val grab = field(v, "grabT")
            val fx = x + Math.cos(ang).toFloat() * len * grab
            val fy = y + 12 * dpx + Math.sin(ang).toFloat() * len * grab
            repeat(3) { ev(v, MotionEvent.ACTION_MOVE, fx, fy); pump(v, 0.03) }
        }
        val sorted = list.filterNotNull().sortedBy { wick(it, "wickX") }
        sorted.forEachIndexed { i, c ->
            moveFlameTo(wick(c, "wickX"), wick(c, "wickY"))
            if (i == sorted.size / 2) shot(v, "${tag}_4_lighting")
            if (i < sorted.size - 1) check(v.state == CakeView.State.LIGHTING) { "la festa è partita prima dell'ultima candelina" }
        }
        check(list.all { litOf(it!!) }) { "non tutte accese" }
        ev(v, MotionEvent.ACTION_UP, 0f, 0f)
        var waited = 0
        while (v.state != CakeView.State.CELEBRATING && waited < 40) { pump(v, 0.05); waited++ }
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
    @Test fun dropAndRespawn() {
        val v = make(5, "", CakeView.Mode.CANDLES)
        pump(v, 0.2)
        val mx = field(v, "mx"); val my = field(v, "my"); val len = field(v, "mLen")
        ev(v, MotionEvent.ACTION_DOWN, mx + len * 0.6f, my)
        val s = rect(v, "strikerRect")
        repeat(40) { i ->
            if (v.state != CakeView.State.IDLE) return@repeat
            val hx = if (i % 2 == 0) s.left + 20 else s.right - 20
            val ang = field(v, "mAng"); val grab = field(v, "grabT")
            Thread.sleep(40)
            ev(v, MotionEvent.ACTION_MOVE, hx + Math.cos(ang.toDouble()).toFloat() * len * grab, s.centerY() + Math.sin(ang.toDouble()).toFloat() * len * grab)
        }
        check(v.state == CakeView.State.LIGHTING)
        ev(v, MotionEvent.ACTION_UP, 0f, 0f)   // lascia il fiammifero acceso
        pump(v, 0.5); shot(v, "drop_1")
        pump(v, 1.2); shot(v, "drop_2_new_match")
        check(v.state == CakeView.State.LIGHTING)
        val m = CakeView::class.java.getDeclaredField("burning"); m.isAccessible = true
        check(!(m.get(v) as Boolean)) { "nuovo fiammifero non pronto" }
    }

    @Test fun candles90() { val v = make(90, "", CakeView.Mode.CANDLES); pump(v, 0.2); shot(v, "c90_idle") }
    @Test fun number7() { val v = make(7, "Sofia", CakeView.Mode.NUMBER); pump(v, 0.2); shot(v, "n7_idle") }
    @Test fun number104() { val v = make(104, "Nonna Maria Antonietta", CakeView.Mode.NUMBER); pump(v, 0.2); shot(v, "n104_idle") }
}
