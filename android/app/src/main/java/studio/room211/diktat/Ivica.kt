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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    internal val pref get() = app.getSharedPreferences("ivica", Context.MODE_PRIVATE)
    private var pokrenuto = false
    private var podesavanje = false
    /** Po jedna traka za svaku stranu; kljuc je `levo`. */
    private val trake = mutableMapOf<Boolean, Traka>()
    /** Traka koja drzi prst. Potez poceo na drugoj strani se dotle ne racuna. */
    private var aktivna: Traka? = null
    /** Upis u fajl van glavne niti, jednim redom, da dodir ne čeka disk. */
    private val dnevnik = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "diktat-dodir").apply { isDaemon = true } }
    private val dodiri = ProslediDodir(
        posleKadrova = ::posleKadrova,
        zakaziRok = { ms, posao ->
            val handler = Handler(Looper.getMainLooper())
            val poziv = Runnable(posao)
            handler.postDelayed(poziv, ms)
            ({ handler.removeCallbacks(poziv) })
        },
        sat = SystemClock::uptimeMillis,
        zabelezi = { red -> dnevnik.execute { runCatching { Potrosnja.upisi(red) } } },
    )
    private var bezbedno = Rect()
    private var osveziKlizace: (() -> Unit)? = null
    private var proveraDozvola: (() -> Unit)? = null

    /** Do 1.125 je postojao samo prekidac `levo`; on vazi dok se strana ne izabere. */
    internal val strana get() = pref.getString("strana", null)
        ?: if (pref.getBoolean("levo", false)) "left" else "right"
    internal val isto get() = pref.getBoolean("isto", true)
    /** Strana koju menjaju klizaci kad su polozaji odvojeni. */
    internal val menjaSeLevo get() = when (strana) {
        "left" -> true
        "right" -> false
        else -> pref.getString("izmena", "left") == "left"
    }
    private val rucica get() = pref.getBoolean("rucica", true)
    private val vibracija get() = pref.getBoolean("vibracija", true)

    private val pocetno = mapOf("visina" to 49, "duzina" to 84, "sirina" to 22)
    private fun posebno(kljuc: String, levo: Boolean) = kljuc + if (levo) "_levo" else "_desno"
    internal fun vrednost(kljuc: String, levo: Boolean): Int {
        val zajednicko = pref.getInt(kljuc, pocetno.getValue(kljuc))
        return if (isto) zajednicko else pref.getInt(posebno(kljuc, levo), zajednicko)
    }
    internal fun upisi(kljuc: String, levo: Boolean, vrednost: Int) =
        pref.edit().putInt(if (isto) kljuc else posebno(kljuc, levo), vrednost).apply()

    /**
     * Razdvajanje: izabrana strana krece od zajednickih vrednosti, a druga od
     * svojih ranije sacuvanih, ili od zajednickih ako ih nema. Spajanje: obe
     * uzimaju vrednosti izabrane strane, a posebne ostaju sacuvane.
     */
    internal fun postaviIsto(novo: Boolean) {
        if (novo == isto) return
        val levo = menjaSeLevo
        val izmena = pref.edit()
        for (kljuc in pocetno.keys) {
            val vrednost = vrednost(kljuc, levo)
            if (novo) izmena.putInt(kljuc, vrednost)
            else {
                izmena.putInt(posebno(kljuc, levo), vrednost)
                val druga = posebno(kljuc, !levo)
                if (!pref.contains(druga)) izmena.putInt(druga, vrednost)
            }
        }
        izmena.putBoolean("isto", novo).apply()
    }

    private fun strane() = when (strana) {
        "both" -> listOf(true, false)
        "left" -> listOf(true)
        else -> listOf(false)
    }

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

    /** Cela bezbedna visina ekrana u trenutnoj orijentaciji. */
    internal fun najvecaDuzina(context: Context): Int {
        val servis = InsertService.kontekstZaTraku()
        val ctx = trake.values.firstOrNull()?.context ?: kontekst(servis, tipProzora(servis != null))
        val visinaPx = prostor(ctx, ctx.getSystemService(WindowManager::class.java)).height()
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
            osvezi()
        }
        override fun onLowMemory() = Unit
    }

    fun pripremi(context: Context) {
        app = context.applicationContext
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
        if (trake.values.any { it.tip != noviTip }) ukloni()
        val trazene = strane()
        for (levo in trake.keys.toList()) if (levo !in trazene) ukloni(levo)
        val context = trake.values.firstOrNull()?.context ?: kontekst(servis, noviTip)
        val windows = context.getSystemService(WindowManager::class.java)
        val okvir = prostor(context, windows)
        if (okvir.isEmpty || okvir.height() < dp(context, 72)) {
            ukloni()
            return
        }
        bezbedno = okvir
        try {
            for (levo in trazene) postavi(context, windows, noviTip, levo, okvir)
        } catch (e: RuntimeException) {
            ukloni()
            IvicaStart.zapis(app, "prozor_odbijen", e.javaClass.simpleName)
        }
    }

    /** Mesto trake zavisi samo od ekrana i podesavanja, nikad od tastature (1.126). */
    internal fun mesto(context: Context, okvir: Rect, levo: Boolean, najviseDp: Int = 48): Rect {
        val duzinaPx = minOf(dp(context, vrednost("duzina", levo).coerceAtLeast(NAJKRACA_DP)), okvir.height())
        val sirinaPx = dp(context, vrednost("sirina", levo).coerceIn(12, najviseDp))
        val y = okvir.top + ((okvir.height() - duzinaPx) * vrednost("visina", levo).coerceIn(0, 100) / 100f).roundToInt()
        val x = if (levo) okvir.left else okvir.right - sirinaPx
        return Rect(x, y, x + sirinaPx, y + duzinaPx)
    }

    private fun postavi(context: Context, windows: WindowManager, tip: Int, levo: Boolean, okvir: Rect) {
        val m = mesto(context, okvir, levo, if (InsertService.primaGestove) 48 else 12)
        val stara = trake[levo]
        if (stara == null) {
            val view = Traka(context, levo)
            windows.addView(view, prozor(tip, m.width(), m.height(), m.left, m.top))
            view.wm = windows
            view.tip = tip
            trake[levo] = view
            return
        }
        val lp = stara.layoutParams as WindowManager.LayoutParams
        if (lp.x != m.left || lp.y != m.top || lp.width != m.width() || lp.height != m.height()) {
            lp.x = m.left
            lp.y = m.top
            lp.width = m.width()
            lp.height = m.height()
            windows.updateViewLayout(stara, lp)
        }
        stara.invalidate()
    }

    @Suppress("DEPRECATION")
    private fun prostor(context: Context, windows: WindowManager): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            return bezbedanProstor(metrics.bounds, metrics.windowInsets)
        }
        val size = android.graphics.Point()
        windows.defaultDisplay.getRealSize(size)
        return Rect(0, dp(context, 32), size.x, size.y - dp(context, 52))
    }

    /** Bez sistemskih traka i izreza. Tastatura se namerno ne oduzima. */
    @androidx.annotation.RequiresApi(30)
    internal fun bezbedanProstor(ekran: Rect, insets: WindowInsets): Rect {
        val bars = insets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
        )
        return Rect(bars.left, bars.top, ekran.width() - bars.right, ekran.height() - bars.bottom)
    }

    internal fun prozor(tip: Int, w: Int, h: Int, x: Int, y: Int, dodir: Boolean = true) =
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
                alpha = propusnaNeprovidnost(app, tip)
            }
        }

    /** Servis radi bez prava na gestove samo kad je dozvola ostala od stare verzije. */
    internal fun pomocZaDodir(servisRadi: Boolean) =
        if (servisRadi) "Taps on the strip can't reach the app below yet. In Accessibility, turn Diktat off, then on again."
        else "Taps on the strip don't reach the app below. Turn on Diktat in Accessibility to fix this."

    internal fun dp(ctx: Context, vrednost: Int) =
        (vrednost * ctx.resources.displayMetrics.density).roundToInt()

    private fun ukloni() {
        PanelIstorije.zatvori()
        for (levo in trake.keys.toList()) ukloni(levo)
    }

    private fun ukloni(levo: Boolean) {
        val view = trake.remove(levo) ?: return
        dodiri.otkazi(view)
        view.prekiniPotez()
        dodiri.prstDignut()           // uklonjena traka vise ne dobija kraj dodira
        runCatching { view.wm?.removeViewImmediate(view) }
        view.wm = null
    }

    /** Pravougaonik kome je strana uz ivicu ekrana potpuno ravna. */
    internal fun uzIvicu(canvas: Canvas, r: RectF, levo: Boolean, ugao: Float, paint: Paint) {
        val l = if (levo) 0f else ugao
        val d = if (levo) ugao else 0f
        val oblik = android.graphics.Path()
        oblik.addRoundRect(r, floatArrayOf(l, l, d, d, d, d, l, l), android.graphics.Path.Direction.CW)
        canvas.drawPath(oblik, paint)
    }

    /** Potez i zadrzavanje bez pustanja otvara panel sa poslednjim diktatima. */
    internal const val DRZANJE_MS = 450L

    internal class Traka(context: Context, private val levo: Boolean) : View(context) {
        var wm: WindowManager? = null
        var tip = 0
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val boja = Ui.boja(Ui.tema(context), androidx.appcompat.R.attr.colorPrimary)
        private var potez: PotezIvice? = null
        private var pocX = 0f
        private var pocY = 0f
        private var pocVisina = 0
        private var smer = SmerIvice.CEKA
        private var snimakDodira: DodirIvice? = null
        private var sidroX = 0f
        private var sidroY = 0f
        private var mikrofon: View? = null
        private val drzanje = Runnable { zadrzano() }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            if (Build.VERSION.SDK_INT >= 29)
                systemGestureExclusionRects = listOf(zasticeno(w, h, resources.displayMetrics.density))
        }

        /**
         * Obojeno je tacno od prvog do poslednjeg piksela zone koja prima potez,
         * bez zaobljenja uz ivicu ekrana, da se vidi gde zona pocinje (1.126).
         */
        override fun onDraw(canvas: Canvas) {
            if (!rucica && !podesavanje) return
            val w = if (podesavanje) width.toFloat() else minOf(dp(context, 5), width).toFloat()
            val x = if (levo) 0f else width - w
            val cela = RectF(x, 0f, x + w, height.toFloat())
            val ugao = dp(context, 2).toFloat()
            paint.color = boja
            if (!podesavanje) {
                // Ista boja, jača dok se snima.
                paint.alpha = if (DictationService.isRecording) 255 else 165
                uzIvicu(canvas, cela, levo, ugao, paint)
                return
            }
            // Pregled: cela zona, a jače je obojen deo na kome je Back potisnut.
            // Kad su strane odvojene, ona koja se ne menja je bleda.
            val bledo = strana == "both" && !isto && levo != menjaSeLevo
            val zona = zasticeno(width, height, resources.displayMetrics.density)
            if (zona.height() < height) {
                paint.alpha = if (bledo) 30 else 80
                uzIvicu(canvas, cela, levo, ugao, paint)
            }
            paint.alpha = if (bledo) 60 else 165
            if (zona.height() < height) canvas.drawRect(x, zona.top.toFloat(), x + w, zona.bottom.toFloat(), paint)
            else uzIvicu(canvas, cela, levo, ugao, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    potez = null
                    snimakDodira = null
                    if (!Pokretanje.sme(context)) return true
                    if (dodiri.prst { abs(event.rawX - it.x) < 2 && abs(event.rawY - it.y) < 2 }) return true
                    // Dve trake: dok prst drzi jednu, potez na drugoj ne vazi, da
                    // istovremeni potezi ne bi okinuli start pa stop.
                    if (aktivna != null && aktivna !== this) return true
                    aktivna = this
                    // Otvoren panel: ovaj dodir ga samo zatvara.
                    if (PanelIstorije.zatvoriDodirom(event.eventTime)) return true
                    pocX = event.rawX
                    pocY = event.rawY
                    pocVisina = vrednost("visina", levo)
                    smer = SmerIvice.CEKA
                    if (InsertService.primaGestove) snimakDodira = DodirIvice(pocX, pocY, event.eventTime)
                    potez = PotezIvice(levo, dp(context, 54).toFloat())
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val p = potez ?: return true
                    val dx = event.rawX - pocX
                    val dy = event.rawY - pocY
                    if (smer == SmerIvice.CEKA) smer = smerIvice(dx, dy, levo, dp(context, 8).toFloat())
                    if (smer == SmerIvice.KA_UNUTRA || (smer == SmerIvice.USPRAVNO && podesavanje)) {
                        snimakDodira = null
                    } else {
                        snimakDodira?.let { snimak ->
                            val offsetX = event.rawX - event.x
                            val offsetY = event.rawY - event.y
                            for (i in 0 until event.historySize) {
                                snimak.dodaj(event.getHistoricalX(i) + offsetX, event.getHistoricalY(i) + offsetY)
                            }
                            snimak.dodaj(event.rawX, event.rawY)
                        }
                    }
                    if (smer == SmerIvice.USPRAVNO && podesavanje) {
                        val raspon = bezbedno.height() - height
                        if (raspon > 0) upisiVisinu(levo, (pocVisina + 100f * dy / raspon).roundToInt().coerceIn(0, 100))
                    } else if (smer == SmerIvice.KA_UNUTRA) {
                        val vec = p.spreman
                        val pomak = p.pomak(dx)
                        if (p.spreman && !vec && vibracija)
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        if (pomak > 0 || p.spreman) prikaziMikrofon(event.rawY, pomak, p.spreman)
                        // Prag drzanja tece dok prst miruje; dug potez ga pomera.
                        if (p.spreman && (!vec || maxOf(abs(event.rawX - sidroX), abs(event.rawY - sidroY)) > dp(context, 12))) {
                            sidroX = event.rawX
                            sidroY = event.rawY
                            removeCallbacks(drzanje)
                            postDelayed(drzanje, DRZANJE_MS)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - pocX
                    val dy = event.rawY - pocY
                    if (smer == SmerIvice.CEKA) smer = smerIvice(dx, dy, levo, dp(context, 8).toFloat())
                    val nas = smer == SmerIvice.KA_UNUTRA || (smer == SmerIvice.USPRAVNO && podesavanje)
                    if (smer == SmerIvice.KA_UNUTRA) potez?.pomak(dx)
                    val spreman = potez?.spreman == true
                    val prosledi = snimakDodira?.takeUnless { nas }?.let {
                        if (smer != SmerIvice.CEKA) it.dodaj(event.rawX, event.rawY)
                        it.zavrsi(smer, event.eventTime)
                    }
                    prekiniPotez()
                    if (spreman) IvicaStart.gest(context)
                    else if (prosledi != null) prosledi(prosledi, event.eventTime)
                    dodiri.prstDignut()
                }
                MotionEvent.ACTION_CANCEL -> {
                    prekiniPotez()
                    dodiri.prstDignut()
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Prvi prst jos drzi traku, pa ona ostaje zauzeta do kraja.
                    prekiniPotez()
                    aktivna = this
                }
            }
            return true
        }

        fun prekiniPotez() {
            removeCallbacks(drzanje)
            potez = null
            snimakDodira = null
            skloniMikrofon()
            if (aktivna === this) aktivna = null
        }

        private fun prosledi(snimak: SnimljenDodir, pustenoU: Long) {
            val windows = wm ?: return
            val lp = layoutParams as WindowManager.LayoutParams
            val nedodirljiv = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            dodiri.dodaj(Predaja(snimak, pustenoU, traka = this,
                propusti = {
                    lp.flags = lp.flags or nedodirljiv
                    runCatching { windows.updateViewLayout(this, lp) }.isSuccess
                },
                vrati = {
                    lp.flags = lp.flags and nedodirljiv.inv()
                    if (trake[levo] === this && runCatching { windows.updateViewLayout(this, lp) }.isFailure) {
                        ukloni(levo)
                        osvezi()
                    }
                },
                smeta = {
                    when {
                        trake[levo] !== this || !isAttachedToWindow -> "traka_uklonjena"
                        PanelIstorije.otvoren -> "otvoren_panel"
                        !Pokretanje.sme(context) -> "zakljucano"
                        else -> null
                    }
                },
                posalji = { kraj -> InsertService.prosledi(snimak, kraj) },
            ))
        }

        /** Prst miruje posle poteza: panel, a snimanje se ne menja. */
        private fun zadrzano() {
            if (potez == null) return
            potez = null
            skloniMikrofon()
            if (vibracija) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val windows = wm ?: return
            val lp = layoutParams as WindowManager.LayoutParams
            PanelIstorije.otvori(context, windows, tip, levo, lp.y + lp.height / 2, bezbedno)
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
            val view = (mikrofon as? MikrofonGesta) ?: MikrofonGesta(context, levo)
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

    internal class MikrofonGesta(context: Context, private val levo: Boolean) : View(context) {
        var spreman = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tema = Ui.tema(context)
        private val naglasak = Ui.boja(tema, androidx.appcompat.R.attr.colorPrimary)
        private val naNaglasku = Ui.boja(tema, com.google.android.material.R.attr.colorOnPrimary)
        private val povrsina = Ui.boja(tema, com.google.android.material.R.attr.colorSurfaceContainer)
        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = if (spreman) naglasak else povrsina
            uzIvicu(canvas, RectF(0f, 0f, width.toFloat(), height.toFloat()), levo, height / 2f, paint)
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

    private fun upisiVisinu(levo: Boolean, nova: Int) {
        if (vrednost("visina", levo) == nova) return
        upisi("visina", levo, nova)
        osveziKlizace?.invoke()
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
        })
        kartica.addView(opis("Swipe to start or stop. Swipe and hold for recent dictations.").apply {
            setPadding(0, px(2), 0, px(4))
        })
        val kontrole = kolona().apply { tag = "ivica-kontrole" }
        val klizaci = mutableListOf<() -> Unit>()
        /** Posle promene strane ili nacina: sta se vidi, sta klizaci pokazuju i gde su trake. */
        var uskladi: () -> Unit = {}
        fun primeniStanje(ukljuceno: Boolean) {
            kontrole.alpha = if (ukljuceno) 1f else 0.45f
            fun dostupno(v: View) {
                v.isEnabled = ukljuceno
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) dostupno(v.getChildAt(i))
            }
            dostupno(kontrole)
        }
        fun prekidac(gde: LinearLayout, tekst: String, key: String, pocetno: Boolean, objasnjenje: String? = null,
                     promena: (Boolean) -> Unit = { pref.edit().putBoolean(key, it).apply() }): View {
            val row = red()
            val reci = kolona()
            reci.addView(natpis(tekst))
            if (objasnjenje != null) reci.addView(opis(objasnjenje))
            row.addView(reci, LinearLayout.LayoutParams(0, -2, 1f))
            val switch = Ui.switch(ctx, "", pref.getBoolean(key, pocetno)) { checked ->
                promena(checked)
                if (key == "ukljuceno") primeniStanje(checked)
                osvezi()
            }.apply {
                tag = key
                contentDescription = tekst
            }
            row.addView(switch, LinearLayout.LayoutParams(-2, -2))
            reci.setOnClickListener { if (switch.isEnabled) switch.toggle() }
            val sve = kolona()
            sve.addView(row)
            sve.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
            gde.addView(sve)
            return sve
        }

        prekidac(kartica, "Enabled", "ukljuceno", false)
        kartica.addView(kontrole)
        kontrole.addView(natpis("Screen side").apply { setPadding(0, px(10), 0, 0) })
        kontrole.addView(Ui.choice(ctx, listOf("left" to "Left", "right" to "Right", "both" to "Both"), strana) {
            pref.edit().putString("strana", it).apply()
            uskladi()
        }.apply { tag = "strana" })
        val napomenaObe = opis("Back still works outside the bars.").apply {
            tag = "napomena-obe"
            setPadding(0, 0, 0, px(8))
        }
        kontrole.addView(napomenaObe)
        kontrole.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
        val redIsto = prekidac(kontrole, "Same position on both sides", "isto", true) {
            postaviIsto(it)
            uskladi()
        }
        val redIzmena = kolona().apply {
            tag = "red-izmena"
            addView(natpis("Edit").apply { setPadding(0, px(8), 0, 0) })
            addView(Ui.choice(ctx, listOf("left" to "Left", "right" to "Right"), pref.getString("izmena", "left")!!) {
                pref.edit().putString("izmena", it).apply()
                uskladi()
            }.apply { tag = "izmena" })
            addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
        }
        kontrole.addView(redIzmena)
        val napomenaBack = opis("Android blocks Back only on the middle 200 dp. Elsewhere on the strip, Back may still trigger.").apply {
            tag = "napomena-back"
            setPadding(0, 0, 0, px(8))
        }
        fun klizac(tekst: String, key: String, min: Int, max: Int, jedinica: String,
                   ispod: View? = null, promena: (Int) -> Unit = {}) {
            val gornji = red().apply { minimumHeight = px(34) }
            gornji.addView(natpis(tekst), LinearLayout.LayoutParams(0, -2, 1f))
            val vrednost = natpis("", naglasak)
            gornji.addView(vrednost)
            kontrole.addView(gornji)
            val bar = SeekBar(ctx).apply {
                tag = key
                this.max = max - min
                contentDescription = tekst
                progressTintList = ColorStateList.valueOf(naglasak)
                thumbTintList = ColorStateList.valueOf(naglasak)
                setPadding(px(10), 0, px(10), 0)
            }
            val natpisVrednosti = vrednost
            fun prikazi() {
                natpisVrednosti.text = "${bar.progress + min} $jedinica"
                promena(bar.progress + min)
            }
            klizaci += {
                bar.progress = Ivica.vrednost(key, menjaSeLevo).coerceIn(min, max) - min
                prikazi()
            }
            kontrole.addView(bar, LinearLayout.LayoutParams(-1, px(34)))
            ispod?.let { kontrole.addView(it) }
            kontrole.addView(crta(), LinearLayout.LayoutParams(-1, px(1)))
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    prikazi()
                    if (fromUser) {
                        upisi(key, menjaSeLevo, progress + min)
                        osvezi()
                    }
                }
            })
        }
        klizac("Position", "visina", 0, 100, "%")
        klizac("Strip length", "duzina", NAJKRACA_DP, najvecaDuzina(ctx), "dp", napomenaBack) {
            napomenaBack.visibility = if (it > ZASTICENO_DP) View.VISIBLE else View.GONE
        }
        klizac("Strip width", "sirina", 12, 48, "dp")
        osveziKlizace = { klizaci.forEach { it() } }
        uskladi = {
            val obe = strana == "both"
            napomenaObe.visibility = if (obe) View.VISIBLE else View.GONE
            redIsto.visibility = if (obe) View.VISIBLE else View.GONE
            redIzmena.visibility = if (obe && !isto) View.VISIBLE else View.GONE
            osveziKlizace?.invoke()
            osvezi()
        }
        uskladi()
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
        val pomocDodir = kolona().apply {
            tag = "ivica-dodir"
            setPadding(0, px(8), 0, px(4))
        }
        val pomocTekst = natpis("", priguseno)
        pomocDodir.addView(pomocTekst)
        pomocDodir.addView(Ui.button(ctx, "Open Accessibility") {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        kartica.addView(pomocDodir)
        proveraDozvola = {
            val nemaDozvola = !InsertService.isRunning && !Settings.canDrawOverlays(activity)
            dozvole.visibility = if (nemaDozvola) View.VISIBLE else View.GONE
            // Bez ijedne dozvole trake nema, pa je dovoljno prvo uputstvo.
            pomocDodir.visibility = if (InsertService.primaGestove || nemaDozvola) View.GONE else View.VISIBLE
            pomocTekst.text = pomocZaDodir(InsertService.isRunning)
        }
        primeniStanje(pref.getBoolean("ukljuceno", false))
        val scroll = android.widget.ScrollView(ctx).apply { addView(kartica) }
        val dijalog = AlertDialog.Builder(activity).setView(scroll).create()
        kartica.addView(Ui.button(ctx, "Done") { dijalog.dismiss() })
        podesavanje = true
        dijalog.setOnDismissListener {
            podesavanje = false
            osveziKlizace = null
            proveraDozvola = null
            osvezi()
        }
        dijalog.show()
        dijalog.window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        osvezi()
    }
}
