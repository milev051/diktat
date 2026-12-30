package studio.room211.diktat

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

internal class PotezIvice(private val levo: Boolean, private val prag: Float) {
    var spreman = false
        private set

    fun pomak(dx: Float): Float {
        val kaSredini = (if (levo) dx else -dx).coerceAtLeast(0f)
        if (kaSredini >= prag) spreman = true
        return kaSredini
    }
}

internal object Ivica {
    private lateinit var app: Context
    private val pref get() = app.getSharedPreferences("ivica", Context.MODE_PRIVATE)
    private var pokrenuto = false
    private var podesavanje = false
    private var traka: Traka? = null
    private var wm: WindowManager? = null
    private var parametri: WindowManager.LayoutParams? = null
    private var tip = 0
    private var imeGore: Int? = null
    private var bezbedno = Rect()
    private var klizacVisine: SeekBar? = null

    private val levo get() = pref.getBoolean("levo", false)
    private val rucica get() = pref.getBoolean("rucica", true)
    private val vibracija get() = pref.getBoolean("vibracija", true)
    private val visina get() = pref.getInt("visina", 49).coerceIn(0, 100)
    internal fun duzina(dp: Int) = dp.coerceIn(40, 200)

    private val ekran = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = osvezi()
    }

    private val konfiguracija = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            ukloni()
            imeGore = null
            osvezi()
        }
        override fun onLowMemory() = Unit
    }

    fun pripremi(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
        osvezi()
    }

    fun pratiProzore() = pokrenuto

    fun tastatura(vrh: Int?) {
        if (imeGore == vrh) return
        imeGore = vrh
        osvezi()
    }

    fun osvezi() {
        if (!::app.isInitialized) return
        val ukljuceno = pref.getBoolean("ukljuceno", false)
        if (ukljuceno && !pokrenuto) {
            app.registerReceiver(ekran, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            })
            app.registerComponentCallbacks(konfiguracija)
            pokrenuto = true
        } else if (!ukljuceno && pokrenuto) {
            app.unregisterReceiver(ekran)
            app.unregisterComponentCallbacks(konfiguracija)
            pokrenuto = false
        }
        val servis = InsertService.kontekstZaTraku()
        if (!ukljuceno || !Pokretanje.sme(app) || (servis == null && !Settings.canDrawOverlays(app))) {
            ukloni()
            return
        }

        val noviTip = if (servis != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        if (noviTip != tip) ukloni()
        val context = traka?.context ?: servis ?: if (Build.VERSION.SDK_INT >= 30) {
            val display = app.getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)
            app.createDisplayContext(display).createWindowContext(noviTip, null)
        } else app
        val windows = wm ?: context.getSystemService(WindowManager::class.java)
        val okvir = prostor(context, windows)
        if (okvir.isEmpty || okvir.height() < dp(context, 72)) {
            ukloni()
            return
        }
        bezbedno = okvir
        val duzinaPx = minOf(dp(context, duzina(pref.getInt("duzina", 84))), okvir.height())
        val sirinaPx = dp(context, pref.getInt("sirina", 22).coerceIn(12, 48))
        val y = okvir.top + ((okvir.height() - duzinaPx) * visina / 100f).roundToInt()
        val x = if (levo) okvir.left else okvir.right - sirinaPx
        val view = traka ?: Traka(context)
        try {
            val stari = parametri
            if (stari == null) {
                val lp = prozor(noviTip, sirinaPx, duzinaPx, x, y)
                windows.addView(view, lp)
                parametri = lp
                wm = windows
                traka = view
                tip = noviTip
            } else if (stari.x != x || stari.y != y || stari.width != sirinaPx || stari.height != duzinaPx) {
                stari.x = x
                stari.y = y
                stari.width = sirinaPx
                stari.height = duzinaPx
                windows.updateViewLayout(view, stari)
            }
            view.invalidate()
        } catch (e: RuntimeException) {
            ukloni()
            IvicaStart.zapis(app, "prozor_odbijen", e.javaClass.simpleName)
        }
    }

    @Suppress("DEPRECATION")
    private fun prostor(context: Context, windows: WindowManager): Rect {
        val bounds = if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            Rect(bars.left, bars.top, metrics.bounds.width() - bars.right,
                metrics.bounds.height() - maxOf(bars.bottom, ime))
        } else {
            val size = android.graphics.Point()
            windows.defaultDisplay.getRealSize(size)
            Rect(0, dp(context, 32), size.x, size.y - dp(context, 52))
        }
        imeGore?.let { bounds.bottom = minOf(bounds.bottom, it) }
        return bounds
    }

    private fun prozor(tip: Int, w: Int, h: Int, x: Int, y: Int, dodir: Boolean = true) =
        WindowManager.LayoutParams(w, h, tip,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                if (dodir) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (!dodir && tip == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && Build.VERSION.SDK_INT >= 31) {
                alpha = 0.8f
            }
        }

    private fun dp(ctx: Context, vrednost: Int) =
        (vrednost * ctx.resources.displayMetrics.density).roundToInt()

    private fun ukloni() {
        val view = traka
        view?.skloniMikrofon()
        if (view != null) runCatching { wm?.removeViewImmediate(view) }
        wm = null
        traka = null
        parametri = null
        tip = 0
    }

    internal class Traka(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var potez: PotezIvice? = null
        private var pocX = 0f
        private var pocY = 0f
        private var pocVisina = 0
        private var smer = 0
        private var mikrofon: View? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            if (Build.VERSION.SDK_INT >= 29)
                systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
        }

        override fun onDraw(canvas: Canvas) {
            if (!rucica && !podesavanje) return
            paint.color = if (DictationService.isRecording) 0xffcbefac.toInt()
                else if (podesavanje) 0xff687962.toInt() else 0xffa3ab9b.toInt()
            val w = if (podesavanje) width.toFloat() else dp(context, 5).toFloat()
            val x = if (levo) 0f else width - w
            canvas.drawRoundRect(x, 0f, x + w, height.toFloat(), w / 2, w / 2, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pocX = event.rawX
                    pocY = event.rawY
                    pocVisina = visina
                    smer = 0
                    potez = PotezIvice(levo, dp(context, 54).toFloat())
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val p = potez ?: return true
                    val dx = event.rawX - pocX
                    val dy = event.rawY - pocY
                    if (smer == 0 && maxOf(abs(dx), abs(dy)) > dp(context, 8)) {
                        smer = if (abs(dy) > abs(dx)) 2 else 1
                    }
                    if (smer == 2 && podesavanje) {
                        val raspon = (bezbedno.height() - height).coerceAtLeast(1)
                        upisiVisinu((pocVisina + 100f * dy / raspon).roundToInt().coerceIn(0, 100))
                    } else if (smer == 1) {
                        val vec = p.spreman
                        val pomak = p.pomak(dx)
                        if (p.spreman && !vec && vibracija)
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        if (pomak > 0 || p.spreman) prikaziMikrofon(event.rawY, pomak, p.spreman)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - pocX
                    val dy = event.rawY - pocY
                    if (smer == 1 || (smer == 0 && abs(dx) > abs(dy))) potez?.pomak(dx)
                    val spreman = potez?.spreman == true
                    skloniMikrofon()
                    potez = null
                    if (spreman) IvicaStart.gest(context)
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    potez = null
                    skloniMikrofon()
                }
            }
            return true
        }

        fun skloniMikrofon() {
            mikrofon?.let { runCatching { wm?.removeViewImmediate(it) } }
            mikrofon = null
        }

        private fun prikaziMikrofon(y: Float, pomak: Float, spreman: Boolean) {
            val width = if (spreman) dp(context, 71) else
                (pomak + dp(context, 14)).roundToInt().coerceIn(dp(context, 29), dp(context, 68))
            val height = dp(context, 52)
            val x = if (levo) bezbedno.left else bezbedno.right - width
            val lp = prozor(tip, width, height, x,
                (y.toInt() - height / 2).coerceIn(bezbedno.top, bezbedno.bottom - height), false)
            val view = (mikrofon as? MikrofonGesta) ?: MikrofonGesta(context)
            view.spreman = spreman
            try {
                if (mikrofon == null) wm?.addView(view, lp) else wm?.updateViewLayout(view, lp)
                mikrofon = view
                view.invalidate()
            } catch (_: RuntimeException) {
                skloniMikrofon()
            }
        }
    }

    internal class MikrofonGesta(context: Context) : View(context) {
        var spreman = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = if (spreman) 0xffcbefac.toInt() else 0xff24331f.toInt()
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), height / 2f, height / 2f, paint)
            canvas.save()
            canvas.translate(width / 2f, height / 2f)
            val unit = resources.displayMetrics.density
            canvas.scale(unit, unit)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = if (spreman) 0xff182215.toInt() else 0xffcbefac.toInt()
            canvas.drawRoundRect(-3f, -9f, 3f, 2f, 3f, 3f, paint)
            canvas.drawArc(-7f, -7f, 7f, 6f, 0f, 180f, false, paint)
            canvas.drawLine(0f, 6f, 0f, 10f, paint)
            canvas.drawLine(-3f, 10f, 3f, 10f, paint)
            canvas.restore()
        }
    }

    private fun upisiVisinu(vrednost: Int) {
        if (visina == vrednost) return
        pref.edit().putInt("visina", vrednost).apply()
        klizacVisine?.progress = vrednost
        osvezi()
    }

    fun podesavanja(activity: Activity) {
        pripremi(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padding = dp(activity, 22)
            setPadding(padding, dp(activity, 8), padding, dp(activity, 12))
        }
        fun prekidac(label: String, key: String, podrazumevano: Boolean) {
            root.addView(CheckBox(activity).apply {
                text = label
                isChecked = pref.getBoolean(key, podrazumevano)
                setOnCheckedChangeListener { _, checked ->
                    pref.edit().putBoolean(key, checked).apply()
                    osvezi()
                }
            })
        }
        fun klizac(label: String, key: String, min: Int, max: Int, vrednost: Int, jedinica: String) {
            val naslov = TextView(activity)
            val bar = SeekBar(activity)
            bar.max = max - min
            bar.progress = pref.getInt(key, vrednost).coerceIn(min, max) - min
            bar.contentDescription = label
            naslov.text = "$label · ${bar.progress + min} $jedinica"
            root.addView(naslov)
            root.addView(bar)
            if (key == "visina") klizacVisine = bar
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    naslov.text = "$label · ${progress + min} $jedinica"
                    if (fromUser) {
                        pref.edit().putInt(key, progress + min).apply()
                        osvezi()
                    }
                }
            })
        }
        prekidac("Pokretanje sa ivice", "ukljuceno", false)
        prekidac("Leva strana (isključeno za desnu)", "levo", false)
        klizac("Visina", "visina", 0, 100, 49, "%")
        klizac("Dužina trake", "duzina", 40, 200, 84, "dp")
        klizac("Širina zone", "sirina", 12, 48, 22, "dp")
        prekidac("Vidljiva ručica", "rucica", true)
        prekidac("Vibracija", "vibracija", true)
        val scroll = android.widget.ScrollView(activity).apply { addView(root) }
        podesavanje = true
        AlertDialog.Builder(activity).setTitle("Pokretanje sa ivice").setView(scroll)
            .setPositiveButton("Gotovo", null).create().apply {
                setOnDismissListener {
                    podesavanje = false
                    klizacVisine = null
                    osvezi()
                }
            }.show()
        osvezi()
    }
}
