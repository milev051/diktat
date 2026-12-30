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
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.net.Uri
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
    private var proveraDozvola: (() -> Unit)? = null

    private val levo get() = pref.getBoolean("levo", false)
    private val rucica get() = pref.getBoolean("rucica", true)
    private val vibracija get() = pref.getBoolean("vibracija", true)
    private val visina get() = pref.getInt("visina", 49).coerceIn(0, 100)
    /** Back se po ivici potiskuje na najviše 200 dp (Android 10+). */
    internal const val ZASTICENO_DP = 200
    internal const val NAJKRACA_DP = 40

    internal fun duzina(dp: Int, najveca: Int) = dp.coerceIn(NAJKRACA_DP, maxOf(NAJKRACA_DP, najveca))

    /** Izuzeće za Back: cela traka, a na dužoj 200 dp oko sredine. */
    internal fun zasticeno(sirina: Int, visina: Int, density: Float): Rect {
        // Naniže: piksel preko granice sistem bi odsekao sa jednog kraja.
        val najvise = minOf(visina, (ZASTICENO_DP * density).toInt())
        val gore = (visina - najvise) / 2
        return Rect(0, gore, sirina, gore + najvise)
    }

    /** Cela bezbedna visina ekrana u trenutnoj orijentaciji, bez tastature. */
    internal fun najvecaDuzina(context: Context): Int {
        val servis = InsertService.kontekstZaTraku()
        val ctx = traka?.context ?: kontekst(servis, tipProzora(servis != null))
        val visinaPx = prostor(ctx, ctx.getSystemService(WindowManager::class.java), tastatura = false).height()
        return (visinaPx / context.resources.displayMetrics.density).toInt().coerceAtLeast(NAJKRACA_DP)
    }

    private fun tipProzora(imaServis: Boolean) =
        if (imaServis) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun kontekst(servis: Context?, tip: Int): Context = servis ?: if (Build.VERSION.SDK_INT >= 30) {
        val display = app.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        app.createDisplayContext(display).createWindowContext(tip, null)
    } else app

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
        app = context.applicationContext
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
        proveraDozvola?.invoke()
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

        val noviTip = tipProzora(servis != null)
        if (noviTip != tip) ukloni()
        val context = traka?.context ?: kontekst(servis, noviTip)
        val windows = wm ?: context.getSystemService(WindowManager::class.java)
        val okvir = prostor(context, windows)
        if (okvir.isEmpty || okvir.height() < dp(context, 72)) {
            ukloni()
            return
        }
        bezbedno = okvir
        val duzinaPx = minOf(dp(context, pref.getInt("duzina", 84).coerceAtLeast(NAJKRACA_DP)), okvir.height())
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
    private fun prostor(context: Context, windows: WindowManager, tastatura: Boolean = true): Rect {
        val bounds = if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
            )
            val ime = if (tastatura) insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            Rect(bars.left, bars.top, metrics.bounds.width() - bars.right,
                metrics.bounds.height() - maxOf(bars.bottom, ime))
        } else {
            val size = android.graphics.Point()
            windows.defaultDisplay.getRealSize(size)
            Rect(0, dp(context, 32), size.x, size.y - dp(context, 52))
        }
        if (tastatura) imeGore?.let { bounds.bottom = minOf(bounds.bottom, it) }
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
        private val boja = Ui.boja(Ui.tema(context), androidx.appcompat.R.attr.colorPrimary)
        private var potez: PotezIvice? = null
        private var pocX = 0f
        private var pocY = 0f
        private var pocVisina = 0
        private var smer = 0
        private var mikrofon: View? = null

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            if (Build.VERSION.SDK_INT >= 29)
                systemGestureExclusionRects = listOf(zasticeno(w, h, resources.displayMetrics.density))
        }

        override fun onDraw(canvas: Canvas) {
            if (!rucica && !podesavanje) return
            paint.color = boja
            // Ista boja, jača dok se snima.
            paint.alpha = if (DictationService.isRecording) 255 else 165
            val w = if (podesavanje) width.toFloat() else dp(context, 5).toFloat()
            val x = if (levo) 0f else width - w
            val zona = zasticeno(width, height, resources.displayMetrics.density)
            if (!podesavanje || zona.height() == height) {
                canvas.drawRoundRect(x, 0f, x + w, height.toFloat(), w / 2, w / 2, paint)
                return
            }
            // Pregled: jače je obojen deo na kome je Back potisnut.
            paint.alpha = 80
            canvas.drawRoundRect(x, 0f, x + w, height.toFloat(), w / 2, w / 2, paint)
            paint.alpha = 165
            canvas.drawRect(x, zona.top.toFloat(), x + w, zona.bottom.toFloat(), paint)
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
                        val raspon = bezbedno.height() - height
                        if (raspon > 0) upisiVisinu((pocVisina + 100f * dy / raspon).roundToInt().coerceIn(0, 100))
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
        private val tema = Ui.tema(context)
        private val naglasak = Ui.boja(tema, androidx.appcompat.R.attr.colorPrimary)
        private val naNaglasku = Ui.boja(tema, com.google.android.material.R.attr.colorOnPrimary)
        private val povrsina = Ui.boja(tema, com.google.android.material.R.attr.colorSurfaceContainer)
        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = if (spreman) naglasak else povrsina
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), height / 2f, height / 2f, paint)
            canvas.save()
            canvas.translate(width / 2f, height / 2f)
            val unit = resources.displayMetrics.density
            canvas.scale(unit, unit)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = if (spreman) naNaglasku else naglasak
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
        val ctx = Ui.tema(activity)
        val naglasak = Ui.boja(ctx, androidx.appcompat.R.attr.colorPrimary)
        val priguseno = Ui.boja(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val linija = Ui.boja(ctx, com.google.android.material.R.attr.colorOutlineVariant)
        fun px(n: Int) = dp(ctx, n)
        fun kolona() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun red() = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(48)
        }
        fun natpis(sadrzaj: String, boja: Int? = null) = TextView(ctx).apply {
            text = sadrzaj
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            boja?.let { setTextColor(it) }
        }
        fun opis(sadrzaj: String) = natpis(sadrzaj, priguseno).apply { textSize = 12f }
        fun crta() = View(ctx).apply { setBackgroundColor(linija) }
        val kartica = kolona().apply {
            tag = "ivica-kartica"
            background = Kartica(px(22).toFloat()).apply {
                postavi(Ui.boja(ctx, com.google.android.material.R.attr.colorSurfaceContainer), linija, 1f)
            }
            setPadding(px(18), px(16), px(18), px(12))
        }
        kartica.addView(TextView(ctx).apply {
            text = "Start from edge"
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            setPadding(0, 0, 0, px(6))
        })
        val kontrole = kolona().apply { tag = "ivica-kontrole" }
        fun primeniStanje(ukljuceno: Boolean) {
            kontrole.alpha = if (ukljuceno) 1f else 0.45f
            fun dostupno(v: View) {
                v.isEnabled = ukljuceno
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) dostupno(v.getChildAt(i))
            }
            dostupno(kontrole)
        }
        fun prekidac(gde: LinearLayout, tekst: String, key: String, pocetno: Boolean, objasnjenje: String? = null) {
            val row = red()
            val reci = kolona()
            reci.addView(natpis(tekst))
            if (objasnjenje != null) reci.addView(opis(objasnjenje))
            row.addView(reci, LinearLayout.LayoutParams(0, -2, 1f))
            val switch = Ui.switch(ctx, "", pref.getBoolean(key, pocetno)) { checked ->
                pref.edit().putBoolean(key, checked).apply()
                if (key == "ukljuceno") primeniStanje(checked)
                osvezi()
            }.apply {
                tag = key
                contentDescription = tekst
            }
            row.addView(switch, LinearLayout.LayoutParams(-2, -2))
            reci.setOnClickListener { if (switch.isEnabled) switch.toggle() }
            gde.addView(row)
            gde.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
        }

        prekidac(kartica, "Enabled", "ukljuceno", false)
        kartica.addView(kontrole)
        kontrole.addView(natpis("Screen side").apply { setPadding(0, px(10), 0, 0) })
        kontrole.addView(Ui.choice(ctx, listOf("left" to "Left", "right" to "Right"), if (levo) "left" else "right") {
            pref.edit().putBoolean("levo", it == "left").apply()
            osvezi()
        }.apply { tag = "strana" })
        kontrole.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
        val napomenaBack = opis("Android blocks Back only on the middle 200 dp. Elsewhere on the strip, Back may still trigger.").apply {
            tag = "napomena-back"
            setPadding(0, 0, 0, px(8))
        }
        fun klizac(tekst: String, key: String, min: Int, max: Int, pocetno: Int, jedinica: String,
                   ispod: View? = null, promena: (Int) -> Unit = {}) {
            val gornji = red().apply { minimumHeight = px(34) }
            gornji.addView(natpis(tekst), LinearLayout.LayoutParams(0, -2, 1f))
            val vrednost = natpis("", naglasak)
            gornji.addView(vrednost)
            kontrole.addView(gornji)
            val bar = SeekBar(ctx).apply {
                tag = key
                this.max = max - min
                progress = pref.getInt(key, pocetno).coerceIn(min, max) - min
                contentDescription = tekst
                progressTintList = ColorStateList.valueOf(naglasak)
                thumbTintList = ColorStateList.valueOf(naglasak)
                setPadding(px(10), 0, px(10), 0)
            }
            vrednost.text = "${bar.progress + min} $jedinica"
            promena(bar.progress + min)
            kontrole.addView(bar, LinearLayout.LayoutParams(-1, px(34)))
            ispod?.let { kontrole.addView(it) }
            kontrole.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
            if (key == "visina") klizacVisine = bar
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    vrednost.text = "${progress + min} $jedinica"
                    promena(progress + min)
                    if (fromUser) {
                        pref.edit().putInt(key, progress + min).apply()
                        osvezi()
                    }
                }
            })
        }
        klizac("Position", "visina", 0, 100, 49, "%")
        klizac("Strip length", "duzina", NAJKRACA_DP, najvecaDuzina(ctx), 84, "dp", napomenaBack) {
            napomenaBack.visibility = if (it > ZASTICENO_DP) View.VISIBLE else View.GONE
        }
        klizac("Strip width", "sirina", 12, 48, 22, "dp")
        prekidac(kontrole, "Visible handle", "rucica", true, "The swipe still works when this is off.")
        prekidac(kontrole, "Vibration", "vibracija", true)
        val dozvole = kolona().apply {
            setPadding(0, px(8), 0, px(4))
            addView(natpis("To show the strip, turn on Diktat in Accessibility or allow display over other apps.", priguseno))
            addView(Ui.button(ctx, "Accessibility") {
                activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(Ui.button(ctx, "Display over other apps") {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${activity.packageName}")))
            })
        }
        kartica.addView(dozvole)
        proveraDozvola = {
            dozvole.visibility = if (InsertService.isRunning || Settings.canDrawOverlays(activity)) View.GONE else View.VISIBLE
        }
        primeniStanje(pref.getBoolean("ukljuceno", false))
        val scroll = android.widget.ScrollView(ctx).apply { addView(kartica) }
        val dijalog = AlertDialog.Builder(activity).setView(scroll).create()
        kartica.addView(Ui.button(ctx, "Done") { dijalog.dismiss() })
        podesavanje = true
        dijalog.setOnDismissListener {
            podesavanje = false
            klizacVisine = null
            proveraDozvola = null
            osvezi()
        }
        dijalog.show()
        dijalog.window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        osvezi()
    }
}
