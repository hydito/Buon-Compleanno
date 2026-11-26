package it.auguri.buoncompleanno

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@SuppressLint("ViewConstructor")
class CakeView(context: Context) : View(context) {

    interface Host {
        fun onMatchStruck()
        fun onAllCandlesLit()
        fun onCandlesBlown()
        fun onReset()
    }

    enum class Mode { CANDLES, NUMBER }
    enum class State { IDLE, LIGHTING, CELEBRATING, BLOWN }

    var host: Host? = null
    var state = State.IDLE
        private set
    var micAvailable = true
    var mode = Mode.CANDLES
        private set

    private var age = 18
    private var name = ""
    private var topInset = 0f
    private var bottomInset = 0f

    private val dp = resources.displayMetrics.density
    private val t0 = System.nanoTime()
    private fun now() = (System.nanoTime() - t0) / 1e9
    private var lastT = 0.0

    // ------------------------------------------------------------------ geometria

    private var cx = 0f
    private var cakeTopY = 0f
    private var cakeA = 0f
    private var cakeRy = 0f
    private var cakeH = 0f
    private var plateCY = 0f
    private var titleY = 0f
    private var subtitleY = 0f
    private var contentTop = 0f
    private var hintY = 0f
    private val boxRect = RectF()
    private val strikerRect = RectF()
    private val strikeZone = RectF()
    private var titleSize = 0f

    private var staticBmp: Bitmap? = null
    private var warmShader: RadialGradient? = null

    // ------------------------------------------------------------------ candeline

    private class Candle(
        val x: Float, val baseY: Float, val w: Float, val h: Float,
        val color: Int, val phase: Float, val row: Int
    ) {
        var wickX = 0f
        var wickY = 0f
        var wickBase = 0f
        var flameH = 0f
        var lit = false
        var litAt = -100.0
        var extinguishAt = -1.0
        var outAt = -100.0
        var path: Path? = null
        var shader: Shader? = null
        var outline = 0
    }

    private val candles = ArrayList<Candle>()

    private val candleColors = intArrayOf(
        0xFF42A5F5.toInt(), 0xFFEC407A.toInt(), 0xFF66BB6A.toInt(), 0xFFFFCA28.toInt(),
        0xFFAB47BC.toInt(), 0xFFFF7043.toInt(), 0xFF26C6DA.toInt()
    )

    // ------------------------------------------------------------------ fiammifero

    private enum class MatchMode { REST, DRAG, RETURN, FLIGHT, GONE }

    private var mMode = MatchMode.REST
    private var mx = 0f
    private var my = 0f
    private var mAng = 0f
    private var mLen = 0f
    private var restX = 0f
    private var restY = 0f
    private val restAng = 0.05f
    private val dragAng = 0.55f
    private val flightAng = 0.75f
    private var grabT = 0.5f
    private var burning = false
    private var burnStart = 0.0
    private var mAlpha = 1f
    private var retFromX = 0f
    private var retFromY = 0f
    private var retFromA = 0f
    private var retStart = 0.0
    private var strikeAccum = 0f
    private var lastInZone = 0.0
    private var lastMoveT = 0.0
    private var mVx = 0f
    private var prevMx = 0f
    private var prevMy = 0f

    private val keysT = ArrayList<Double>()
    private val keysX = ArrayList<Float>()
    private val keysY = ArrayList<Float>()
    private var celebrateAt = -1.0
    private var respawnAt = -1.0
    private var fadeStart = 0.0

    // ------------------------------------------------------------------ effetti

    private class P(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var life: Float, val maxLife: Float, var size: Float, val color: Int, val kind: Int,
        var rot: Float = 0f, val vr: Float = 0f
    )

    private val particles = ArrayList<P>()
    private val rnd = Random(System.nanoTime())

    private var micLevel = 0f
    private var blowLevel = 0f
    private var dim = 0f
    private var blowTime = 0.0
    private var confettiAt = -1.0
    private var pressStart = -1.0
    private var pressLevel = 0f

    // ------------------------------------------------------------------ paint

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(0x88FFD54F.toInt(), 0x33FF9800, 0x00FF9800),
        floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
    ).also { glowP.shader = it }
    private val glowM = Matrix()
    private val flamePath = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    // ================================================================== API

    fun configure(age: Int, name: String, mode: Mode) {
        this.age = age.coerceIn(1, 120)
        this.name = name.trim()
        this.mode = mode
        relayout()
        resetToIdle(notify = false)
    }

    fun changeMode(m: Mode) {
        if (m == mode) return
        mode = m
        relayout()
        resetToIdle(notify = true)
    }

    fun setInsets(top: Float, bottom: Float) {
        if (top == topInset && bottom == bottomInset) return
        topInset = top; bottomInset = bottom
        relayout()
    }

    fun setMicLevel(v: Float) {
        micLevel = v
    }

    fun resetToIdle(notify: Boolean = true) {
        state = State.IDLE
        particles.clear()
        for (c in candles) {
            c.lit = false; c.extinguishAt = -1.0; c.outAt = -100.0; c.litAt = -100.0
        }
        mMode = MatchMode.REST
        burning = false
        mAlpha = 1f
        mx = restX; my = restY; mAng = restAng
        micLevel = 0f; blowLevel = 0f; pressStart = -1.0; pressLevel = 0f
        confettiAt = -1.0
        celebrateAt = -1.0
        respawnAt = -1.0
        if (notify) host?.onReset()
        invalidate()
    }

    fun blowOut() {
        if (state != State.CELEBRATING) return
        val t = now()
        state = State.BLOWN
        blowTime = t
        pressStart = -1.0
        val minX = candles.minOfOrNull { it.wickX } ?: 0f
        val maxX = candles.maxOfOrNull { it.wickX } ?: 1f
        val span = max(1f, maxX - minX)
        for (c in candles) {
            c.extinguishAt = t + 0.04 + 0.28 * ((c.wickX - minX) / span) + rnd.nextDouble() * 0.05
        }
        confettiAt = t + 0.35
        host?.onCandlesBlown()
    }

    // ================================================================== layout

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        relayout()
    }

    private fun relayout() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        cx = w / 2
        titleY = topInset + 140 * dp
        subtitleY = titleY + 32 * dp
        contentTop = subtitleY + 20 * dp
        titleSize = 34 * dp

        val boxW = min(w * 0.56f, 250 * dp)
        val boxH = boxW * 0.44f
        val boxBottom = h - bottomInset - 26 * dp
        boxRect.set(cx - boxW / 2, boxBottom - boxH, cx + boxW / 2, boxBottom)
        strikerRect.set(
            boxRect.left + boxW * 0.05f, boxRect.top + boxH * 0.08f,
            boxRect.right - boxW * 0.05f, boxRect.top + boxH * 0.32f
        )
        strikeZone.set(strikerRect)
        strikeZone.inset(-10 * dp, -16 * dp)
        hintY = boxRect.top - 26 * dp

        val cakeAreaBottom = hintY - 34 * dp
        val cw = min(w * 0.8f, (cakeAreaBottom - contentTop - 66 * dp) / 0.97f).coerceAtLeast(120 * dp)
        cakeA = cw / 2
        cakeRy = cw * 0.13f
        cakeH = cw * 0.36f
        val plateRy = cakeRy * 1.25f
        cakeTopY = cakeAreaBottom - (cakeH + cakeRy * 0.15f + plateRy + 6 * dp)
        plateCY = cakeTopY + cakeH + cakeRy * 0.15f

        mLen = boxW * 0.95f
        restX = boxRect.left + boxW * 0.12f
        restY = boxRect.top + boxH * 0.80f
        if (mMode == MatchMode.REST || mMode == MatchMode.GONE) {
            mx = restX; my = restY; mAng = restAng
        }

        warmShader = RadialGradient(
            cx, cakeTopY - cakeRy, cw * 0.95f,
            intArrayOf(0x55FFB74D, 0x22FF8A65, 0x00FF8A65), floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )

        // se il layout cambia (es. barre di sistema) non perdiamo lo stato delle fiamme
        val old = candles.map { Triple(it.lit, it.litAt, it.extinguishAt to it.outAt) }
        layoutCandles()
        if (old.size == candles.size) {
            candles.forEachIndexed { i, c ->
                c.lit = old[i].first; c.litAt = old[i].second
                c.extinguishAt = old[i].third.first; c.outAt = old[i].third.second
            }
        }
        buildStatic(w.toInt(), h.toInt())
        invalidate()
    }

    private fun layoutCandles() {
        candles.clear()
        val r = Random(age * 31 + 7)
        if (mode == Mode.CANDLES) layoutSticks(r) else layoutDigits(r)
        candles.sortBy { it.baseY }
    }

    private fun layoutSticks(r: Random) {
        val n = age
        val perRowMax = max(1, ceil(sqrt(n * 3.2)).toInt())
        val rows = ceil(n / perRowMax.toFloat()).toInt()
        val rowScale = when {
            rows <= 1 -> 1f
            rows == 2 -> 0.85f
            rows == 3 -> 0.72f
            else -> max(0.42f, 0.62f - (rows - 4) * 0.05f)
        }
        val baseH = min(cakeA * 2 * 0.30f, cakeTopY - contentTop - 48 * dp) * rowScale
        val cw = min(14 * dp, (cakeA * 2 * 0.8f / perRowMax) * 0.42f).coerceAtLeast(3.5f * dp)

        // le file centrali (più larghe) ricevono le candeline in più
        val base = n / rows
        val rem = n % rows
        val extra = (0 until rows).sortedBy { abs(it - (rows - 1) / 2f) }.take(rem).toSet()

        var ci = 0
        for (row in 0 until rows) {
            val k = base + if (row in extra) 1 else 0
            val y = if (rows == 1) cakeTopY + cakeRy * 0.15f
            else cakeTopY - cakeRy * 0.5f + row * (cakeRy * 1.05f / (rows - 1))
            val rel = (y - cakeTopY) / cakeRy
            val half = cakeA * sqrt(max(0f, 1 - rel * rel)) * 0.8f
            val spacing = if (k <= 1) 0f else min(2 * half / (k - 1), cw * 3.4f)
            val startX = cx - spacing * (k - 1) / 2
            for (i in 0 until k) {
                val x = startX + i * spacing + (r.nextFloat() - 0.5f) * cw * 0.3f
                val h = baseH * (0.94f + r.nextFloat() * 0.12f)
                val c = Candle(x, y, cw, h, candleColors[ci % candleColors.size], r.nextFloat() * 10f, row)
                val wick = max(3 * dp, cw * 0.55f)
                c.wickX = x
                c.wickY = y - h - wick
                c.wickBase = y - h
                c.flameH = (cw * 2.4f).coerceIn(11 * dp, 30 * dp)
                candles.add(c)
                ci++
            }
        }
    }

    private fun layoutDigits(r: Random) {
        val text = age.toString()
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            textSize = 100f
        }
        val b = Rect()
        tp.getTextBounds("8", 0, 1, b)
        val h100 = b.height().toFloat()
        val maxH = min(cakeA * 2 * 0.62f, cakeTopY + cakeRy * 0.2f - contentTop - 50 * dp).coerceAtLeast(40 * dp)
        tp.textSize = 100f * maxH / h100
        val gap = tp.textSize * 0.04f
        var total = text.sumOf { tp.measureText(it.toString()).toDouble() }.toFloat() + gap * (text.length - 1)
        val maxW = cakeA * 2 * 0.86f
        if (total > maxW) {
            tp.textSize *= maxW / total
            total = maxW
        }
        val gap2 = tp.textSize * 0.04f
        val baseline = cakeTopY + cakeRy * 0.25f
        var x = cx - total / 2
        text.forEachIndexed { i, ch ->
            val s = ch.toString()
            val wch = tp.measureText(s)
            val path = Path()
            tp.getTextPath(s, 0, 1, x, baseline, path)
            val bb = RectF()
            path.computeBounds(bb, true)
            val color = candleColors[(i * 3 + age) % candleColors.size]
            val c = Candle(x + wch / 2, baseline, wch, bb.height(), color, r.nextFloat() * 10f, 0)
            c.path = path
            val s2 = tp.textSize * 0.09f
            c.shader = LinearGradient(
                0f, 0f, s2, s2,
                intArrayOf(color, color, Color.WHITE, Color.WHITE),
                floatArrayOf(0f, 0.55f, 0.55f, 1f), Shader.TileMode.REPEAT
            )
            c.outline = blend(color, Color.BLACK, 0.35f)
            // punto più alto della cifra → lì va lo stoppino
            val clip = Region(
                floor(bb.left).toInt() - 1, floor(bb.top).toInt() - 1,
                ceil(bb.right).toInt() + 1, ceil(bb.bottom).toInt() + 1
            )
            val reg = Region()
            reg.setPath(path, clip)
            var wx = bb.centerX()
            var wy = bb.top
            val minRun = max(2, (wch * 0.06f).toInt())
            run scan@{
                for (yy in bb.top.toInt()..(bb.top + bb.height() * 0.3f).toInt()) {
                    var lo = Int.MAX_VALUE
                    var hi = Int.MIN_VALUE
                    for (xx in bb.left.toInt()..bb.right.toInt()) {
                        if (reg.contains(xx, yy)) { lo = min(lo, xx); hi = max(hi, xx) }
                    }
                    if (lo <= hi && hi - lo >= minRun) {
                        wx = (lo + hi) / 2f; wy = yy.toFloat(); return@scan
                    }
                }
            }
            val wick = tp.textSize * 0.07f
            c.wickX = wx
            c.wickY = wy + 1 * dp - wick
            c.wickBase = wy + 1 * dp
            c.flameH = (tp.textSize * 0.17f).coerceIn(18 * dp, 40 * dp)
            candles.add(c)
            x += wch + gap2
        }
    }

    // ================================================================== scena statica

    private fun buildStatic(w: Int, h: Int) {
        staticBmp?.recycle()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = Random(42)
        val fw = w.toFloat()
        val fh = h.toFloat()

        // sfondo
        p.shader = LinearGradient(
            0f, 0f, 0f, fh,
            intArrayOf(0xFF2A1B4D.toInt(), 0xFF4A2C6B.toInt(), 0xFF6B3A6E.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, fw, fh, p)
        p.shader = null

        // luci sfocate (bokeh)
        val bokeh = intArrayOf(0xFFFFF59D.toInt(), 0xFFF8BBD0.toInt(), 0xFFB3E5FC.toInt(), 0xFFFFFFFF.toInt())
        repeat(28) {
            p.color = bokeh[it % bokeh.size]
            p.alpha = 14 + r.nextInt(30)
            c.drawCircle(r.nextFloat() * fw, r.nextFloat() * cakeTopY, (8 + r.nextFloat() * 34) * dp, p)
        }

        // festoni
        val gTop = topInset + 58 * dp
        val sag = 22 * dp
        sp.color = 0xCCFFFFFF.toInt(); sp.strokeWidth = 1.5f * dp
        tmpPath.reset(); tmpPath.moveTo(-10f, gTop); tmpPath.quadTo(cx, gTop + sag * 2, fw + 10, gTop)
        c.drawPath(tmpPath, sp)
        val flagCols = intArrayOf(0xFFEF5350.toInt(), 0xFFFFCA28.toInt(), 0xFF66BB6A.toInt(), 0xFF42A5F5.toInt(), 0xFFAB47BC.toInt())
        val flags = max(7, (fw / (34 * dp)).toInt())
        for (i in 0 until flags) {
            val t = (i + 0.5f) / flags
            val x0 = bez(-10f, cx, fw + 10, t)
            val y0 = bez(gTop, gTop + sag * 2, gTop, t)
            val t2 = t + 0.6f / flags
            val x1 = bez(-10f, cx, fw + 10, t2)
            val y1 = bez(gTop, gTop + sag * 2, gTop, t2)
            p.color = flagCols[i % flagCols.size]
            tmpPath.reset()
            tmpPath.moveTo(x0, y0); tmpPath.lineTo(x1, y1)
            tmpPath.lineTo((x0 + x1) / 2, (y0 + y1) / 2 + 22 * dp); tmpPath.close()
            c.drawPath(tmpPath, p)
        }

        // tavolo
        val tableY = cakeTopY + cakeH * 0.55f
        p.shader = LinearGradient(
            0f, tableY, 0f, fh,
            intArrayOf(0xFF8E4A6E.toInt(), 0xFF5E2E4F.toInt(), 0xFF3A1B33.toInt()),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, tableY, fw, fh, p)
        p.shader = null
        p.color = 0x33FFFFFF
        c.drawRect(0f, tableY, fw, tableY + 2 * dp, p)

        drawPlateAndCake(c, r)
        drawMatchbox(c, r)

        staticBmp = bmp
    }

    private fun bez(a: Float, b: Float, c: Float, t: Float) = (1 - t) * (1 - t) * a + 2 * (1 - t) * t * b + t * t * c

    private fun drawPlateAndCake(c: Canvas, r: Random) {
        val a = cakeA
        val ry = cakeRy
        val top = cakeTopY
        val bottom = top + cakeH
        val pRx = a * 1.22f
        val pRy = ry * 1.25f

        // piatto
        p.color = 0x55000000
        c.drawOval(cx - pRx * 1.05f, plateCY - pRy + 10 * dp, cx + pRx * 1.05f, plateCY + pRy + 12 * dp, p)
        p.color = 0xFFB0BEC5.toInt()
        c.drawOval(cx - pRx, plateCY - pRy + 4 * dp, cx + pRx, plateCY + pRy + 4 * dp, p)
        p.shader = LinearGradient(cx - pRx, 0f, cx + pRx, 0f,
            intArrayOf(0xFFCFD8DC.toInt(), 0xFFFFFFFF.toInt(), 0xFFECEFF1.toInt()), null, Shader.TileMode.CLAMP)
        c.drawOval(cx - pRx, plateCY - pRy, cx + pRx, plateCY + pRy, p)
        p.shader = null
        sp.color = 0x33000000; sp.strokeWidth = 1.2f * dp
        c.drawOval(cx - pRx * 0.86f, plateCY - pRy * 0.8f, cx + pRx * 0.86f, plateCY + pRy * 0.8f, sp)

        // corpo della torta
        tmpPath.reset()
        tmpPath.moveTo(cx - a, top)
        tmpPath.lineTo(cx - a, bottom)
        tmpRect.set(cx - a, bottom - ry, cx + a, bottom + ry)
        tmpPath.arcTo(tmpRect, 180f, -180f)
        tmpPath.lineTo(cx + a, top)
        tmpPath.close()
        p.shader = LinearGradient(cx - a, 0f, cx + a, 0f,
            intArrayOf(0xFFC95A82.toInt(), 0xFFF4A3C0.toInt(), 0xFFFAD0DF.toInt(), 0xFFF1A1BE.toInt(), 0xFFB94A74.toInt()),
            floatArrayOf(0f, 0.25f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(tmpPath, p)
        p.shader = null

        // strato di crema a metà
        val midY = top + cakeH * 0.52f
        val band = cakeH * 0.11f
        tmpPath.reset()
        tmpRect.set(cx - a, midY - ry, cx + a, midY + ry)
        tmpPath.arcTo(tmpRect, 180f, -180f, true)
        tmpRect.set(cx - a, midY + band - ry, cx + a, midY + band + ry)
        tmpPath.arcTo(tmpRect, 0f, 180f)
        tmpPath.close()
        p.color = 0xFFFFF3E0.toInt()
        c.drawPath(tmpPath, p)
        // fragoline nel ripieno
        p.color = 0xFFE53935.toInt()
        for (i in 0 until 9) {
            val th = PI * (i + 0.5) / 9
            val x = cx - a * cos(th).toFloat()
            val y = midY + band * 0.5f + ry * sin(th).toFloat()
            c.drawCircle(x, y, band * 0.28f, p)
        }

        // decorazioni di panna alla base
        val dots = 20
        for (i in 0..dots) {
            val th = PI * i / dots
            val x = cx - a * cos(th).toFloat()
            val y = bottom + ry * sin(th).toFloat()
            p.color = 0xFFE8D5C4.toInt()
            c.drawCircle(x, y + 1.5f * dp, a * 0.06f, p)
            p.color = 0xFFFFFBF5.toInt()
            c.drawCircle(x, y, a * 0.055f, p)
        }

        // riflesso
        p.color = 0x30FFFFFF
        c.drawRoundRect(cx - a * 0.78f, top + cakeH * 0.15f, cx - a * 0.66f, bottom - cakeH * 0.05f, 6 * dp, 6 * dp, p)

        // colature di glassa
        val drips = 11
        val dx = FloatArray(drips) { cx - a + (2 * a) * (it + 0.3f + r.nextFloat() * 0.4f) / drips }
        val dw = FloatArray(drips) { a * (0.05f + r.nextFloat() * 0.05f) }
        val dl = FloatArray(drips) { cakeH * (0.12f + r.nextFloat() * 0.32f) }
        tmpPath.reset()
        val steps = 140
        for (s in 0..steps) {
            val th = PI - PI * s / steps
            val x = cx + a * cos(th).toFloat()
            val edge = top + ry * sin(th).toFloat()
            var d = cakeH * 0.06f
            for (k in 0 until drips) {
                val u = (x - dx[k]) / dw[k]
                if (abs(u) < 1f) d = max(d, cakeH * 0.06f + dl[k] * sqrt(1 - u * u))
            }
            if (s == 0) tmpPath.moveTo(x, edge) else tmpPath.lineTo(x, edge + d)
        }
        tmpPath.lineTo(cx + a, top)
        tmpPath.close()
        p.color = 0xFFFFF8F0.toInt()
        c.drawPath(tmpPath, p)

        // superficie
        p.shader = RadialGradient(cx - a * 0.2f, top - ry * 0.3f, a * 1.1f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFBE9E7.toInt()), null, Shader.TileMode.CLAMP)
        c.drawOval(cx - a, top - ry, cx + a, top + ry, p)
        p.shader = null

        // codette colorate
        val sprinkle = intArrayOf(0xFFEF5350.toInt(), 0xFF42A5F5.toInt(), 0xFFFFCA28.toInt(), 0xFF66BB6A.toInt(), 0xFFAB47BC.toInt())
        repeat(70) {
            val ang = r.nextDouble() * 2 * PI
            val rad = sqrt(r.nextDouble()) * 0.88
            val x = cx + (a * rad * cos(ang)).toFloat()
            val y = top + (ry * rad * sin(ang)).toFloat()
            p.color = sprinkle[it % sprinkle.size]
            c.save()
            c.rotate(r.nextFloat() * 180f, x, y)
            c.drawRoundRect(x - 3 * dp, y - 0.9f * dp, x + 3 * dp, y + 0.9f * dp, dp, dp, p)
            c.restore()
        }
    }

    private fun drawMatchbox(c: Canvas, r: Random) {
        val b = boxRect
        val bw = b.width()
        val bh = b.height()
        p.color = 0x66000000
        c.drawOval(b.left - bw * 0.04f, b.bottom - bh * 0.05f, b.right + bw * 0.06f, b.bottom + bh * 0.22f, p)
        // spessore
        p.color = 0xFF7F1B1B.toInt()
        c.drawRoundRect(b.left, b.top + bh * 0.12f, b.right, b.bottom + bh * 0.12f, 6 * dp, 6 * dp, p)
        // faccia
        p.shader = LinearGradient(0f, b.top, 0f, b.bottom,
            intArrayOf(0xFFE53935.toInt(), 0xFFC62828.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(b, 6 * dp, 6 * dp, p)
        p.shader = null
        // cornice dell'etichetta
        sp.color = 0xFFFFD54F.toInt(); sp.strokeWidth = 1.6f * dp
        c.drawRoundRect(b.left + bw * 0.04f, b.top + bh * 0.38f, b.right - bw * 0.04f, b.bottom - bh * 0.07f, 4 * dp, 4 * dp, sp)
        // striscia per sfregare
        p.color = 0xFF4E342E.toInt()
        c.drawRoundRect(strikerRect, 4 * dp, 4 * dp, p)
        c.save()
        c.clipRect(strikerRect)
        repeat((strikerRect.width() * strikerRect.height() / (dp * dp * 6)).toInt()) {
            p.color = if (r.nextBoolean()) 0xFF6D4C41.toInt() else 0xFF3E2723.toInt()
            if (r.nextInt(8) == 0) p.color = 0xFF8D6E63.toInt()
            c.drawCircle(
                strikerRect.left + r.nextFloat() * strikerRect.width(),
                strikerRect.top + r.nextFloat() * strikerRect.height(), (0.6f + r.nextFloat()) * dp, p
            )
        }
        c.restore()
        // scritta
        textP.textSize = bh * 0.17f
        textP.color = 0xFFFFE082.toInt()
        textP.letterSpacing = 0.15f
        c.drawText("FIAMMIFERI", b.centerX(), b.top + bh * 0.58f, textP)
        textP.letterSpacing = 0f
        textP.color = Color.WHITE
    }

    // ================================================================== disegno

    override fun onDraw(canvas: Canvas) {
        val t = now()
        val dt = (t - lastT).coerceIn(0.0, 0.05).toFloat()
        lastT = t
        update(t, dt)

        staticBmp?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        // candeline (corpo)
        for (c in candles) drawCandleBody(canvas, c)

        // luci soffuse durante la festa
        if (dim > 0.01f) {
            p.color = Color.BLACK
            p.alpha = (dim * 255).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
            p.alpha = 255
        }

        val litCount = candles.count { it.lit }
        if (litCount > 0 && warmShader != null) {
            p.shader = warmShader
            p.alpha = (255 * min(1f, litCount / candles.size.toFloat())).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
            p.shader = null
            p.alpha = 255
        }

        drawTitle(canvas)

        // fiamme
        val glowScale = min(1f, 3f / sqrt(max(1, candles.size).toFloat()))
        for (c in candles) drawCandleFlame(canvas, c, t, glowScale)

        // fumo
        for (q in particles) if (q.kind == 1) drawParticle(canvas, q)

        drawMatch(canvas, t)

        for (q in particles) if (q.kind == 0) drawParticle(canvas, q)

        drawHints(canvas, t)

        for (q in particles) if (q.kind == 2) drawParticle(canvas, q)

        postInvalidateOnAnimation()
    }

    private fun drawTitle(c: Canvas) {
        val title = if (name.isEmpty()) "Tanti auguri!" else "Tanti auguri $name!"
        textP.textSize = titleSize
        textP.typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        val maxW = width - 32 * dp
        val tw = textP.measureText(title)
        if (tw > maxW) textP.textSize = titleSize * maxW / tw
        textP.setShadowLayer(8 * dp, 0f, 2 * dp, 0x99000000.toInt())
        textP.color = 0xFFFFF59D.toInt()
        c.drawText(title, cx, titleY, textP)
        textP.textSize = 18 * dp
        textP.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textP.color = Color.WHITE
        c.drawText("🎉  $age ${if (age == 1) "anno" else "anni"}  🎉", cx, subtitleY, textP)
        textP.clearShadowLayer()
    }

    private fun drawCandleBody(c: Canvas, k: Candle) {
        val path = k.path
        if (path != null) {
            // candela a forma di numero
            p.color = 0x33000000
            c.drawOval(k.x - k.w * 0.45f, k.baseY - cakeRy * 0.12f, k.x + k.w * 0.45f, k.baseY + cakeRy * 0.12f, p)
            sp.color = k.outline; sp.strokeWidth = 5 * dp; sp.strokeJoin = Paint.Join.ROUND
            c.drawPath(path, sp)
            p.color = Color.WHITE
            p.shader = k.shader
            c.drawPath(path, p)
            p.shader = null
            sp.color = 0x66FFFFFF; sp.strokeWidth = 1.5f * dp
            c.drawPath(path, sp)
            sp.strokeJoin = Paint.Join.MITER
        } else {
            val w = k.w
            val l = k.x - w / 2
            val top = k.baseY - k.h
            p.color = 0x40000000
            c.drawOval(l - w * 0.3f, k.baseY - w * 0.3f, l + w * 1.3f, k.baseY + w * 0.3f, p)
            p.color = k.color
            c.drawRoundRect(l, top, l + w, k.baseY, w * 0.2f, w * 0.2f, p)
            c.save()
            c.clipRect(l, top, l + w, k.baseY)
            sp.color = 0xB0FFFFFF.toInt(); sp.strokeWidth = w * 0.3f; sp.strokeCap = Paint.Cap.BUTT
            var yy = top - w
            while (yy < k.baseY + w) {
                c.drawLine(l, yy + w, l + w, yy, sp)
                yy += w * 1.15f
            }
            sp.strokeCap = Paint.Cap.ROUND
            p.color = 0x40FFFFFF
            c.drawRect(l + w * 0.12f, top, l + w * 0.3f, k.baseY, p)
            p.color = 0x30000000
            c.drawRect(l + w * 0.75f, top, l + w, k.baseY, p)
            c.restore()
            p.color = blend(k.color, Color.WHITE, 0.3f)
            c.drawOval(l, top - w * 0.15f, l + w, top + w * 0.15f, p)
        }
        // stoppino
        val baseY = k.wickBase
        sp.color = if (k.lit) 0xFF5D4037.toInt() else 0xFF3E2723.toInt()
        sp.strokeWidth = max(1.5f * dp, k.w * 0.12f).coerceAtMost(2.6f * dp)
        tmpPath.reset()
        tmpPath.moveTo(k.wickX, baseY)
        tmpPath.quadTo(k.wickX + 1.5f * dp, (baseY + k.wickY) / 2, k.wickX + 0.5f * dp, k.wickY)
        c.drawPath(tmpPath, sp)
        if (!k.lit && k.outAt > 0) {
            // brace che si spegne
            val e = (1 - (now() - k.outAt) / 1.5).toFloat()
            if (e > 0) {
                p.color = 0xFFFF7043.toInt(); p.alpha = (e * 255).toInt()
                c.drawCircle(k.wickX + 0.5f * dp, k.wickY, 1.4f * dp, p)
                p.alpha = 255
            }
        }
    }

    private fun drawCandleFlame(c: Canvas, k: Candle, t: Double, glowScale: Float) {
        if (!k.lit) return
        var scale = min(1.0, (t - k.litAt) / 0.25).toFloat()
        scale = scale * (1f + 0.25f * sin(scale * PI.toFloat()))
        if (k.extinguishAt > 0 && t >= k.extinguishAt) {
            scale *= (1 - (t - k.extinguishAt) / 0.18).toFloat().coerceAtLeast(0f)
        }
        val lvl = blowLevel
        val flick = 1f + 0.08f * sin((t * 13 + k.phase).toFloat()) + 0.05f * sin((t * 23.7 + k.phase * 2).toFloat()) +
            lvl * 0.25f * sin((t * 40 + k.phase).toFloat())
        val h = k.flameH * scale * flick * (1f - 0.35f * lvl)
        val sway = (0.08f * sin((t * 7 + k.phase).toFloat()) + 0.04f * sin((t * 17.3 + k.phase).toFloat())) * h + lvl * h * 0.9f
        drawFlame(c, k.wickX, k.wickY + 1 * dp, h, sway, glowScale * scale)
    }

    /** Fiamma a goccia con alone luminoso. (bx,by) = base della fiamma. */
    private fun drawFlame(c: Canvas, bx: Float, by: Float, h: Float, sway: Float, glow: Float) {
        if (h < 0.5f) return
        val gr = h * 2.4f
        val gcy = by - h * 0.45f
        glowM.setScale(gr, gr)
        glowM.postTranslate(bx + sway * 0.3f, gcy)
        glowShader.setLocalMatrix(glowM)
        glowP.alpha = (255 * glow.coerceIn(0f, 1f)).toInt()
        c.drawCircle(bx + sway * 0.3f, gcy, gr, glowP)

        val fw = h * 0.42f
        fun tear(scaleW: Float, scaleH: Float, color: Int) {
            val th = h * scaleH
            val tw = fw * scaleW
            val tx = bx + sway * scaleH
            val ty = by - th
            flamePath.reset()
            flamePath.moveTo(tx, ty)
            flamePath.cubicTo(tx + tw * 0.15f, ty + th * 0.35f, bx + tw * 0.8f, by - th * 0.25f, bx, by + th * 0.06f)
            flamePath.cubicTo(bx - tw * 0.8f, by - th * 0.25f, tx - tw * 0.15f, ty + th * 0.35f, tx, ty)
            p.color = color
            c.drawPath(flamePath, p)
        }
        tear(1f, 1f, 0xEEFF9800.toInt())
        tear(0.8f, 0.82f, 0xFFFFC107.toInt())
        tear(0.55f, 0.55f, 0xFFFFF9C4.toInt())
        p.color = 0x995C6BC0.toInt()
        c.drawOval(bx - fw * 0.22f, by - h * 0.16f, bx + fw * 0.22f, by + h * 0.04f, p)
    }

    private fun drawMatch(c: Canvas, t: Double) {
        if (mMode == MatchMode.GONE || mAlpha <= 0f) return
        val dx = cos(mAng)
        val dy = sin(mAng)
        val stickW = mLen * 0.05f
        val tailX = mx + dx * mLen
        val tailY = my + dy * mLen
        val a = (mAlpha * 255).toInt()

        if (mMode == MatchMode.REST) {
            p.color = 0x55000000
            sp.color = 0x44000000; sp.strokeWidth = stickW
            c.drawLine(mx + 2 * dp, my + 4 * dp, tailX + 2 * dp, tailY + 4 * dp, sp)
        }
        // bastoncino
        sp.strokeCap = Paint.Cap.BUTT
        sp.color = 0xFFE9C987.toInt(); sp.alpha = a; sp.strokeWidth = stickW
        c.drawLine(mx, my, tailX, tailY, sp)
        sp.color = 0xFFC9A463.toInt(); sp.alpha = a; sp.strokeWidth = stickW * 0.35f
        c.drawLine(mx + dy * stickW * 0.3f, my - dx * stickW * 0.3f + stickW * 0.25f, tailX, tailY + stickW * 0.25f, sp)
        if (burning) {
            val frac = min(0.45f, ((t - burnStart) * 0.07).toFloat())
            sp.color = 0xFF2B1D16.toInt(); sp.alpha = a; sp.strokeWidth = stickW * 1.02f
            c.drawLine(mx, my, mx + dx * mLen * frac, my + dy * mLen * frac, sp)
        }
        sp.strokeCap = Paint.Cap.ROUND
        // capocchia
        c.save()
        c.rotate((mAng * 180 / PI).toFloat(), mx, my)
        p.color = if (burning) 0xFF3B2A22.toInt() else 0xFFC62828.toInt()
        p.alpha = a
        c.drawOval(mx - stickW * 1.5f, my - stickW * 1.0f, mx + stickW * 1.4f, my + stickW * 1.0f, p)
        if (!burning) {
            p.color = 0x66FFFFFF; p.alpha = a * 0x66 / 255
            c.drawOval(mx - stickW * 0.9f, my - stickW * 0.7f, mx + stickW * 0.2f, my - stickW * 0.15f, p)
        } else {
            p.color = 0xFFFF6F00.toInt(); p.alpha = a / 2
            c.drawOval(mx - stickW * 1.0f, my - stickW * 0.6f, mx + stickW * 0.9f, my + stickW * 0.6f, p)
        }
        p.alpha = 255
        c.restore()

        if (burning) {
            val age = (t - burnStart).toFloat()
            val flare = 1f + 1.3f * exp(-age * 7f)
            val fh = 24 * dp * flare * (1f + 0.1f * sin(t.toFloat() * 15f) + 0.06f * sin(t.toFloat() * 31f)) * mAlpha
            val lean = (-mVx * 0.025f).coerceIn(-fh * 0.9f, fh * 0.9f)
            drawFlame(c, mx, my, fh, lean + 0.06f * fh * sin(t.toFloat() * 9f), mAlpha)
        }
    }

    private fun drawParticle(c: Canvas, q: P) {
        val lf = (q.life / q.maxLife).coerceIn(0f, 1f)
        when (q.kind) {
            0 -> {
                p.color = q.color; p.alpha = (255 * lf).toInt()
                c.drawCircle(q.x, q.y, q.size * (0.4f + 0.6f * lf), p)
            }
            1 -> {
                p.color = q.color; p.alpha = (110 * lf * min(1f, (1 - lf) * 6f)).toInt()
                c.drawCircle(q.x, q.y, q.size, p)
            }
            else -> {
                p.color = q.color; p.alpha = (255 * min(1f, lf * 4f)).toInt()
                c.save()
                c.translate(q.x, q.y)
                c.rotate(q.rot * 57.3f)
                c.scale(cos(q.rot * 2.3f), 1f)
                c.drawRect(-q.size, -q.size * 0.55f, q.size, q.size * 0.55f, p)
                c.restore()
            }
        }
        p.alpha = 255
    }

    private fun drawHints(c: Canvas, t: Double) {
        val pulse = (0.65f + 0.35f * sin(t * 3.2).toFloat())
        val text: String? = when (state) {
            State.IDLE -> if (mMode == MatchMode.DRAG) "Strofinalo sulla striscia marrone! ↔" else "Prendi il fiammifero e strofinalo sulla scatola 🔥"
            State.LIGHTING -> when {
                celebrateAt > 0 -> null
                burning && mMode == MatchMode.DRAG -> "Avvicina la fiamma agli stoppini  ${candles.count { it.lit }}/${candles.size}"
                burning -> null
                else -> "Il fiammifero si è spento: prendine un altro 🔥  ${candles.count { it.lit }}/${candles.size}"
            }
            State.CELEBRATING -> if (micAvailable) "Esprimi un desiderio… e soffia! 🌬️" else "Tieni premuto sulla torta per soffiare 🌬️"
            State.BLOWN -> if (t - blowTime > 2.0) "Tocca per riaccendere 🔁" else null
        }
        if (text != null) {
            textP.textSize = 16 * dp
            textP.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textP.setShadowLayer(4 * dp, 0f, 1 * dp, 0xAA000000.toInt())
            textP.color = Color.WHITE
            textP.alpha = (255 * pulse).toInt()
            val maxW = width - 24 * dp
            val tw = textP.measureText(text)
            if (tw > maxW) textP.textSize *= maxW / tw
            c.drawText(text, cx, hintY - 4 * dp, textP)
            textP.alpha = 255
            textP.clearShadowLayer()
        }

        // misuratore del soffio
        if (state == State.CELEBRATING) {
            val mw = 150 * dp
            val l = cx - mw / 2
            val y = hintY + 6 * dp
            p.color = 0x44FFFFFF
            c.drawRoundRect(l, y, l + mw, y + 6 * dp, 3 * dp, 3 * dp, p)
            p.color = 0xFF81D4FA.toInt()
            c.drawRoundRect(l, y, l + mw * blowLevel.coerceIn(0.02f, 1f), y + 6 * dp, 3 * dp, 3 * dp, p)
        }

        // suggerimento animato sulla striscia
        if (state == State.IDLE && mMode == MatchMode.REST) {
            val ph = ((t % 1.8) / 1.8).toFloat()
            val x = strikerRect.left + strikerRect.width() * ph
            p.color = Color.WHITE
            p.alpha = (110 * sin(ph * PI).toFloat()).toInt()
            c.drawRoundRect(x - 14 * dp, strikerRect.top + 2 * dp, x + 14 * dp, strikerRect.bottom - 2 * dp, 6 * dp, 6 * dp, p)
            // anello sulla capocchia
            p.alpha = 255
            sp.color = Color.WHITE
            sp.alpha = (160 * (1 - ph)).toInt()
            sp.strokeWidth = 2 * dp
            c.drawCircle(mx, my, (8 + 16 * ph) * dp, sp)
            sp.alpha = 255
        }
    }

    // ================================================================== logica

    private fun update(t: Double, dt: Float) {
        // livello del soffio (microfono o pressione prolungata)
        if (pressStart > 0 && state == State.CELEBRATING) {
            pressLevel = ((t - pressStart) / 1.4).toFloat()
            if (pressLevel >= 1f) blowOut()
        } else pressLevel = 0f
        val target = if (state == State.CELEBRATING) max(micLevel, pressLevel.coerceAtMost(1f)) else 0f
        blowLevel += (target - blowLevel) * min(1f, dt * 10f)

        val dimTarget = when (state) {
            State.LIGHTING -> 0.25f
            State.CELEBRATING -> 0.5f
            else -> 0f
        }
        dim += (dimTarget - dim) * min(1f, dt * 2.5f)

        // fiammifero
        when (mMode) {
            MatchMode.RETURN -> {
                val u = ((t - retStart) / 0.35).toFloat().coerceIn(0f, 1f)
                val e = smooth(u)
                mx = retFromX + (restX - retFromX) * e
                my = retFromY + (restY - retFromY) * e
                mAng = retFromA + (restAng - retFromA) * e
                if (u >= 1f) mMode = MatchMode.REST
            }
            MatchMode.FLIGHT -> {
                sampleKeys(t)
                mAng += (flightAng - mAng) * min(1f, dt * 6f)
                if (t > fadeStart) {
                    val u = ((t - fadeStart) / 0.7).toFloat()
                    mAlpha = (1 - u).coerceIn(0f, 1f)
                    mx += sin(t.toFloat() * 45f) * 3 * dp * (1 - mAlpha) // scuote il fiammifero per spegnerlo
                    if (u >= 1f) { mMode = MatchMode.GONE; burning = false }
                }
                if (t < fadeStart && rnd.nextFloat() < dt * 25) {
                    spawnSpark(mx, my - 6 * dp, 0.6f)
                }
            }
            else -> {}
        }
        if (dt > 0) {
            val vx = (mx - prevMx) / dt
            mVx += (vx - mVx) * min(1f, dt * 8f)
        }
        prevMx = mx; prevMy = my

        // accensione delle candeline (manuale)
        if (state == State.LIGHTING) {
            lightTouchedCandles(t)
            if (celebrateAt > 0 && t >= celebrateAt) {
                state = State.CELEBRATING
                host?.onAllCandlesLit()
            }
            // fiammifero lasciato prima di finire: se ne prende un altro dalla scatola
            if (mMode == MatchMode.GONE && celebrateAt < 0) {
                if (respawnAt < 0) respawnAt = t + 0.6
                if (t >= respawnAt) {
                    respawnAt = -1.0
                    burning = false
                    mAlpha = 1f
                    mx = restX; my = restY; mAng = restAng
                    mMode = MatchMode.REST
                }
            }
        }

        // spegnimento
        if (state == State.BLOWN) {
            val smokeRate = 16f * min(1f, 20f / candles.size)
            for (c in candles) {
                if (c.lit && c.extinguishAt > 0 && t >= c.extinguishAt + 0.18) {
                    c.lit = false; c.outAt = t
                }
                if (!c.lit && c.outAt > 0 && t - c.outAt < 1.3 && rnd.nextFloat() < dt * smokeRate) {
                    particles.add(
                        P(c.wickX, c.wickY, (rnd.nextFloat() - 0.5f) * 8 * dp, -(28 + rnd.nextFloat() * 22) * dp,
                            2f, 2f, (2 + rnd.nextFloat() * 2) * dp, 0xFFB0BEC5.toInt(), 1, rnd.nextFloat() * 6f)
                    )
                }
            }
            if (confettiAt > 0 && t >= confettiAt) {
                confettiAt = -1.0
                spawnConfetti()
            }
        }

        // particelle
        val it = particles.iterator()
        while (it.hasNext()) {
            val q = it.next()
            q.life -= dt
            if (q.life <= 0) { it.remove(); continue }
            when (q.kind) {
                0 -> { q.vy += 500 * dp * dt }
                1 -> {
                    q.rot += dt * 2f
                    q.vx = sin(q.rot) * 10 * dp
                    q.size += dt * 6 * dp
                }
                else -> {
                    q.vy += (110 * dp - q.vy) * min(1f, dt * 2f)
                    q.vx = sin(q.rot * 0.7f) * 40 * dp
                    q.rot += q.vr * dt
                }
            }
            q.x += q.vx * dt
            q.y += q.vy * dt
        }
    }

    private fun smooth(u: Float) = u * u * (3 - 2 * u)

    private fun spawnSpark(x: Float, y: Float, scale: Float) {
        val ang = rnd.nextFloat() * 2 * PI.toFloat()
        val v = (40 + rnd.nextFloat() * 160) * dp * scale
        val col = if (rnd.nextBoolean()) 0xFFFFD54F.toInt() else 0xFFFF8A65.toInt()
        val life = 0.25f + rnd.nextFloat() * 0.35f
        particles.add(P(x, y, cos(ang) * v, sin(ang) * v - 60 * dp, life, life, (1.2f + rnd.nextFloat() * 1.6f) * dp, col, 0))
    }

    private fun spawnConfetti() {
        val cols = intArrayOf(0xFFEF5350.toInt(), 0xFFFFCA28.toInt(), 0xFF66BB6A.toInt(), 0xFF42A5F5.toInt(),
            0xFFAB47BC.toInt(), 0xFFFF7043.toInt(), 0xFFFFFFFF.toInt())
        repeat(170) {
            val life = 4.5f + rnd.nextFloat() * 2f
            particles.add(
                P(rnd.nextFloat() * width, -rnd.nextFloat() * height * 0.4f - 10 * dp, 0f, (60 + rnd.nextFloat() * 120) * dp,
                    life, life, (3 + rnd.nextFloat() * 3) * dp, cols[it % cols.size], 2,
                    rnd.nextFloat() * 6f, (rnd.nextFloat() - 0.5f) * 10f)
            )
        }
    }

    private fun ignite(t: Double) {
        burning = true
        burnStart = t
        repeat(26) { spawnSpark(mx, my, 1f) }
        host?.onMatchStruck()
        state = State.LIGHTING
        // il fiammifero resta in mano: è chi lo tiene ad accendere le candeline
    }

    /** Punto da cui la fiamma del fiammifero accende gli stoppini. */
    private fun flameTipX() = mx
    private fun flameTipY() = my - 12 * dp

    private fun lightTouchedCandles(t: Double) {
        if (!burning || mMode != MatchMode.DRAG) return
        val fx = flameTipX(); val fy = flameTipY()
        val r = 22 * dp
        var lit = 0
        for (c in candles) {
            if (!c.lit && hypot(c.wickX - fx, c.wickY - fy) < r) {
                c.lit = true; c.litAt = t
                repeat(6) { spawnSpark(c.wickX, c.wickY, 0.7f) }
            }
            if (c.lit) lit++
        }
        if (lit == candles.size && celebrateAt < 0) {
            // ultima candelina accesa: la musica parte subito, il fiammifero viene scosso e sparisce
            celebrateAt = t + 0.15
            flyAway(t, width * 0.84f, max(contentTop, cakeTopY - cakeRy * 3), 0.55, t + 0.2)
        }
    }

    /** Il fiammifero lascia la mano e si allontana spegnendosi. */
    private fun flyAway(t: Double, tx: Float, ty: Float, dur: Double, fade: Double) {
        keysT.clear(); keysX.clear(); keysY.clear()
        keysT.add(t); keysX.add(mx); keysY.add(my)
        keysT.add(t + dur); keysX.add(tx); keysY.add(ty)
        fadeStart = fade
        mMode = MatchMode.FLIGHT
    }

    private fun sampleKeys(t: Double) {
        if (keysT.isEmpty()) return
        if (t <= keysT[0]) { mx = keysX[0]; my = keysY[0]; return }
        val last = keysT.size - 1
        if (t >= keysT[last]) { mx = keysX[last]; my = keysY[last]; return }
        var i = 0
        while (i < last && keysT[i + 1] < t) i++
        val span = keysT[i + 1] - keysT[i]
        val u = if (span <= 0) 1f else ((t - keysT[i]) / span).toFloat()
        val e = smooth(u)
        mx = keysX[i] + (keysX[i + 1] - keysX[i]) * e
        my = keysY[i] + (keysY[i + 1] - keysY[i]) * e
    }

    // ================================================================== tocco

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = now()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                when (state) {
                    State.IDLE, State.LIGHTING -> {
                        if (!burning && (mMode == MatchMode.REST || mMode == MatchMode.RETURN)) {
                            if (nearMatch(e.x, e.y)) {
                                val dx = cos(mAng); val dy = sin(mAng)
                                grabT = (((e.x - mx) * dx + (e.y - my) * dy) / mLen).coerceIn(0.3f, 0.9f)
                                mMode = MatchMode.DRAG
                                strikeAccum = 0f
                                lastMoveT = t
                                followFinger(e.x, e.y, t)
                                return true
                            }
                        }
                    }
                    State.CELEBRATING -> {
                        if (e.y < boxRect.top) { pressStart = t; return true }
                    }
                    State.BLOWN -> {
                        if (t - blowTime > 1.2) { resetToIdle(notify = true); return true }
                    }
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (mMode == MatchMode.DRAG) followFinger(e.x, e.y, t)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressStart = -1.0
                if (mMode == MatchMode.DRAG) {
                    if (burning) {
                        // fiammifero lasciato acceso: cade e si spegne con un filo di fumo
                        repeat(8) {
                            particles.add(P(mx, my - 8 * dp, (rnd.nextFloat() - 0.5f) * 10 * dp, -(25 + rnd.nextFloat() * 20) * dp,
                                1.6f, 1.6f, (2 + rnd.nextFloat() * 2) * dp, 0xFFB0BEC5.toInt(), 1, rnd.nextFloat() * 6f))
                        }
                        flyAway(t, mx, my + 40 * dp, 0.4, t)
                    } else {
                        mMode = MatchMode.RETURN
                        retFromX = mx; retFromY = my; retFromA = mAng; retStart = t
                    }
                }
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun nearMatch(x: Float, y: Float): Boolean {
        val dx = cos(mAng); val dy = sin(mAng)
        val tx = x - mx; val ty = y - my
        val u = (tx * dx + ty * dy).coerceIn(-12 * dp, mLen)
        val px = mx + dx * u; val py = my + dy * u
        return hypot(x - px, y - py) < 34 * dp
    }

    private fun followFinger(x: Float, y: Float, t: Double) {
        mAng += (dragAng - mAng) * 0.25f
        val dx = cos(mAng); val dy = sin(mAng)
        val nx = x - dx * mLen * grabT
        val ny = y - dy * mLen * grabT
        val dtm = (t - lastMoveT).toFloat().coerceAtLeast(0.001f)
        val moved = hypot(nx - mx, ny - my)
        val speed = moved / dtm
        if (!burning && strikeZone.contains(nx, ny)) {
            lastInZone = t
            if (speed > 180 * dp) {
                strikeAccum += abs(nx - mx) + abs(ny - my) * 0.3f
                if (rnd.nextFloat() < 0.5f) spawnSpark(nx, ny, 0.25f)
            }
        } else if (t - lastInZone > 0.3) {
            strikeAccum = 0f
        }
        mx = nx; my = ny
        lastMoveT = t
        if (burning) lightTouchedCandles(t)
        else if (strikeAccum > strikerRect.width() * 0.4f) ignite(t)
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        val r = (Color.red(a) * (1 - f) + Color.red(b) * f).toInt()
        val g = (Color.green(a) * (1 - f) + Color.green(b) * f).toInt()
        val bl = (Color.blue(a) * (1 - f) + Color.blue(b) * f).toInt()
        return Color.rgb(r, g, bl)
    }
}
