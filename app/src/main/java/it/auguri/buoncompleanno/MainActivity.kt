package it.auguri.buoncompleanno

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import it.auguri.buoncompleanno.audio.AudioFx
import java.util.concurrent.atomic.AtomicBoolean
import it.auguri.buoncompleanno.audio.BlowDetector

class MainActivity : Activity(), CakeView.Host, BlowDetector.Listener {

    private lateinit var prefs: SharedPreferences
    private lateinit var audio: AudioFx
    private lateinit var detector: BlowDetector

    private lateinit var setupScreen: ScrollView
    private lateinit var setupContent: LinearLayout
    private lateinit var agePicker: NumberPicker
    private lateinit var nameInput: EditText
    private lateinit var sensBar: SeekBar
    private lateinit var setupModeCandles: TextView
    private lateinit var setupModeNumber: TextView

    private lateinit var cakeScreen: FrameLayout
    private lateinit var cakeView: CakeView
    private lateinit var topBar: LinearLayout
    private lateinit var barModeCandles: TextView
    private lateinit var barModeNumber: TextView

    private lateinit var adContainer: FrameLayout
    private lateinit var adSize: AdSize
    private var adView: AdView? = null
    private val adsStarted = AtomicBoolean(false)
    private var bannerH = 0

    private var mode = CakeView.Mode.CANDLES
    private var sensitivity = 1
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("auguri", Context.MODE_PRIVATE)
        mode = if (prefs.getString("mode", "candles") == "number") CakeView.Mode.NUMBER else CakeView.Mode.CANDLES
        sensitivity = prefs.getInt("sens", 1)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        edgeToEdge()
        volumeControlStream = AudioManager.STREAM_MUSIC

        audio = AudioFx(this).also { it.prepare() }
        detector = BlowDetector(this)

        val root = FrameLayout(this)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF2A1B4D.toInt(), 0xFF4A2C6B.toInt(), 0xFF6B3A6E.toInt())
        )
        cakeScreen = buildCakeScreen()
        setupScreen = buildSetupScreen()
        root.addView(cakeScreen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(setupScreen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cakeScreen.visibility = View.GONE

        // banner pubblicitario in basso: lo spazio è riservato subito, così la scena non salta quando arriva l'annuncio
        val widthDp = (resources.displayMetrics.widthPixels / dp).toInt()
        adSize = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, widthDp)
        bannerH = adSize.getHeightInPixels(this)
        adContainer = FrameLayout(this).apply { setBackgroundColor(0xFF1E1233.toInt()) }
        root.addView(adContainer, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        adContainer.minimumHeight = bannerH

        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val top = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bottom = insets.systemWindowInsetBottom
            topBar.setPadding((16 * dp).toInt(), top + (10 * dp).toInt(), (16 * dp).toInt(), 0)
            adContainer.setPadding(0, 0, 0, bottom)
            adContainer.minimumHeight = bannerH + bottom
            cakeView.setInsets(top.toFloat(), (bottom + bannerH).toFloat())
            setupContent.setPadding((24 * dp).toInt(), top + (16 * dp).toInt(), (24 * dp).toInt(), bottom + bannerH + (24 * dp).toInt())
            insets
        }
        setContentView(root)
        setupAds()
    }

    // ------------------------------------------------------------------ pubblicità

    private fun usingTestAds() = getString(R.string.admob_banner_id).startsWith("ca-app-pub-3940256099942544/")

    /** Chiede il consenso GDPR (UMP) quando serve, poi avvia AdMob. */
    private fun setupAds() {
        val consent = UserMessagingPlatform.getConsentInformation(this)
        consent.requestConsentInfoUpdate(
            this, ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) {
                    if (consent.canRequestAds() || usingTestAds()) startAds()
                }
            },
            { if (consent.canRequestAds() || usingTestAds()) startAds() }
        )
        if (consent.canRequestAds()) startAds()
    }

    private fun startAds() {
        if (!adsStarted.compareAndSet(false, true)) return
        Thread { MobileAds.initialize(this) {} }.start()
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val av = AdView(this)
            av.adUnitId = getString(R.string.admob_banner_id)
            av.setAdSize(adSize)
            adContainer.addView(av, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP))
            av.loadAd(AdRequest.Builder().build())
            adView = av
        }
    }

    @Suppress("DEPRECATION")
    private fun edgeToEdge() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    // ------------------------------------------------------------------ UI

    private fun text(s: String, sizeSp: Float, bold: Boolean = false, color: Int = Color.WHITE) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    }

    private fun pillBg(selected: Boolean, radius: Float = 999f) = GradientDrawable().apply {
        cornerRadius = radius * dp
        if (selected) setColor(0xFFFFFFFF.toInt()) else setColor(0x26FFFFFF)
        setStroke((1 * dp).toInt(), 0x66FFFFFF)
    }

    private fun segment(label: String): TextView = text(label, 15f).apply {
        setPadding((16 * dp).toInt(), (9 * dp).toInt(), (16 * dp).toInt(), (9 * dp).toInt())
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun styleSegments(candles: TextView, number: TextView) {
        val c = mode == CakeView.Mode.CANDLES
        candles.background = pillBg(c)
        number.background = pillBg(!c)
        candles.setTextColor(if (c) 0xFF4A2C6B.toInt() else Color.WHITE)
        number.setTextColor(if (!c) 0xFF4A2C6B.toInt() else Color.WHITE)
    }

    private fun segmentRow(onPick: (CakeView.Mode) -> Unit): Triple<LinearLayout, TextView, TextView> {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val a = segment("🕯️ Candeline")
        val b = segment("🔢 Numero")
        row.addView(a)
        row.addView(View(this), LinearLayout.LayoutParams((8 * dp).toInt(), 1))
        row.addView(b)
        a.setOnClickListener { onPick(CakeView.Mode.CANDLES) }
        b.setOnClickListener { onPick(CakeView.Mode.NUMBER) }
        return Triple(row, a, b)
    }

    private fun buildSetupScreen(): ScrollView {
        val sv = ScrollView(this).apply { isFillViewport = true }
        setupContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
        }
        sv.addView(setupContent, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val lp = { top: Int -> LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = (top * dp).toInt() } }

        setupContent.addView(text("🎂", 72f))
        setupContent.addView(text("Buon Compleanno!", 34f, bold = true, color = 0xFFFFF59D.toInt()), lp(4))
        setupContent.addView(text("Quanti anni compie?", 18f, color = 0xDDFFFFFF.toInt()), lp(24))

        agePicker = NumberPicker(this).apply {
            minValue = 1
            maxValue = 120
            value = prefs.getInt("age", 18).coerceIn(1, 120)
            wrapSelectorWheel = false
            descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            scaleX = 1.5f
            scaleY = 1.5f
        }
        setupContent.addView(agePicker, lp(28).apply { bottomMargin = (28 * dp).toInt() })

        nameInput = EditText(this).apply {
            hint = "Nome del festeggiato (facoltativo)"
            setText(prefs.getString("name", ""))
            setSingleLine()
            setTextColor(Color.WHITE)
            setHintTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = pillBg(false, 14f)
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
        }
        setupContent.addView(nameInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() })

        setupContent.addView(text("Tipo di candele", 15f, color = 0xBBFFFFFF.toInt()), lp(26))
        val (row, a, b) = segmentRow { m ->
            mode = m
            styleSegments(setupModeCandles, setupModeNumber)
        }
        setupModeCandles = a; setupModeNumber = b
        styleSegments(a, b)
        setupContent.addView(row, lp(10))

        setupContent.addView(text("Sensibilità al soffio", 15f, color = 0xBBFFFFFF.toInt()), lp(26))
        sensBar = SeekBar(this).apply {
            max = 2
            progress = sensitivity
        }
        setupContent.addView(sensBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (6 * dp).toInt() })
        val labels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Bassa", "Media", "Alta").forEachIndexed { i, s ->
            labels.addView(text(s, 13f, color = 0x99FFFFFF.toInt()).apply {
                gravity = when (i) { 0 -> Gravity.START; 1 -> Gravity.CENTER; else -> Gravity.END }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        setupContent.addView(labels, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            leftMargin = (16 * dp).toInt(); rightMargin = (16 * dp).toInt()
        })

        val start = text("🎉  Inizia la festa", 20f, bold = true).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFFFF8A65.toInt(), 0xFFEC407A.toInt())
            ).apply { cornerRadius = 999 * dp }
            setPadding((32 * dp).toInt(), (16 * dp).toInt(), (32 * dp).toInt(), (16 * dp).toInt())
            elevation = 6 * dp
            setOnClickListener { onStartPressed() }
        }
        setupContent.addView(start, lp(34))
        return sv
    }

    private fun buildCakeScreen(): FrameLayout {
        val fl = FrameLayout(this)
        cakeView = CakeView(this).also { it.host = this }
        fl.addView(cakeView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = segment("✎ Anni").apply {
            background = pillBg(false)
            setOnClickListener { showSetup() }
        }
        topBar.addView(back)
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val (row, a, b) = segmentRow { m ->
            if (m == mode) return@segmentRow
            mode = m
            prefs.edit().putString("mode", if (m == CakeView.Mode.NUMBER) "number" else "candles").apply()
            styleSegments(barModeCandles, barModeNumber)
            cakeView.changeMode(m)
        }
        barModeCandles = a; barModeNumber = b
        a.text = "🕯️"; b.text = "🔢"
        a.contentDescription = "Candeline"; b.contentDescription = "Numero"
        topBar.addView(row)
        fl.addView(topBar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        return fl
    }

    // ------------------------------------------------------------------ navigazione

    private fun onStartPressed() {
        nameInput.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(nameInput.windowToken, 0)
        sensitivity = sensBar.progress
        prefs.edit()
            .putInt("age", agePicker.value)
            .putString("name", nameInput.text.toString().trim())
            .putString("mode", if (mode == CakeView.Mode.NUMBER) "number" else "candles")
            .putInt("sens", sensitivity)
            .apply()
        if (!hasMic()) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        } else {
            showCake()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) showCake()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun showCake() {
        cakeView.micAvailable = hasMic()
        cakeView.configure(agePicker.value, nameInput.text.toString(), mode)
        styleSegments(barModeCandles, barModeNumber)
        setupScreen.visibility = View.GONE
        cakeScreen.visibility = View.VISIBLE
        cakeView.invalidate()
    }

    private fun showSetup() {
        cakeView.resetToIdle(notify = true)
        styleSegments(setupModeCandles, setupModeNumber)
        cakeScreen.visibility = View.GONE
        setupScreen.visibility = View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (cakeScreen.visibility == View.VISIBLE) showSetup()
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ------------------------------------------------------------------ eventi della torta

    override fun onMatchStruck() = audio.playStrike()

    override fun onAllCandlesLit() {
        audio.startMusic()
        startListening()
    }

    override fun onCandlesBlown() {
        detector.stop()
        audio.stopMusic()
        audio.playApplause()
    }

    override fun onReset() {
        detector.stop()
        audio.stopMusic()
        audio.stopApplause()
    }

    private fun startListening() {
        val ok = hasMic() && detector.start(sensitivity)
        cakeView.micAvailable = ok
    }

    // ------------------------------------------------------------------ microfono

    override fun onBlowLevel(intensity: Float) = cakeView.setMicLevel(intensity)

    override fun onBlow() = cakeView.blowOut()

    // ------------------------------------------------------------------ ciclo di vita

    override fun onPause() {
        super.onPause()
        detector.stop()
        audio.pauseAll()
        adView?.pause()
    }

    override fun onResume() {
        super.onResume()
        adView?.resume()
        audio.resumeAll()
        if (cakeScreen.visibility == View.VISIBLE && cakeView.state == CakeView.State.CELEBRATING) startListening()
    }

    override fun onDestroy() {
        detector.stop()
        audio.release()
        adView?.destroy()
        super.onDestroy()
    }

    companion object {
        private const val REQ_MIC = 1
    }
}
