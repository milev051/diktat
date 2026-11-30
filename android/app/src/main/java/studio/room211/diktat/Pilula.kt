package studio.room211.diktat

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Okvir preko ekrana dok diktat traje (1.98): crna traka gore, od ivice do
 * ivice, 100 % neprovidna. Crno ide i ispod statusne trake, pa vrh telefona
 * izgleda kao jedan crni header; sat i ikonice sistem crta preko nje. Tastatura
 * dole ostaje slobodna. Fiksna visina tacno 5 redova (1.99), tekst levo, novi red ulazi
 * dole, a stari izlaze gore (vidi [OkvirTekst]). Ivice ravne (1.99). Zuta traka i crn tekst kad prepis kasni. Bez dugmeta.
 *
 * Prozor je FLAG_NOT_FOCUSABLE i FLAG_NOT_TOUCHABLE: polje u koje tekst ide
 * mora da zadrzi fokus, a dodiri prolaze kroz okvir.
 */
class Pilula(
    private val context: Context,
    private val cfg: Config,
    private val granica: () -> Int,
    private val onStop: () -> Unit,
) {
    // Bira se pri svakom prikazu (1.103): prozor servisa pristupacnosti kad je
    // ukljucen, inace obican prozor preko aplikacija. Android 12+ obican prozor
    // koji propusta dodire crta sa najvise ~80 % neprozirnosti (zastita od
    // „prozirnih” prozora preko tudjih dugmadi), pa je traka bila providna.
    private var ctx: Context = context
    private var windows: WindowManager = context.getSystemService(WindowManager::class.java)
    private var tipProzora = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private var pill: FrameLayout? = null
    private var preview: TextView? = null
    private val kartica = GradientDrawable()
    private var kasni = false
    private var poslednjiTekst = ""
    private var pocetak = 0
    private var raspored = ""

    /** Postavlja servis: snima li se ili se diktat jos zavrsava. */
    var jeAktivno: () -> Boolean = { true }
    /** Zove se kad traka predugo stoji bez snimanja i obrade. */
    var posleSirocenja: () -> Unit = {}
    private var neaktivnoOd = 0L

    /** Postavlja servis: da li prepis kasni (glas se cuje, a teksta nema). */
    var proveraKasnjenja: () -> Boolean = { false }

    private val sat = object : Runnable {
        override fun run() {
            val v = pill ?: return
            // Osigurac (1.100): traka bez snimanja i obrade ne sme da ostane.
            val sada = android.os.SystemClock.elapsedRealtime()
            if (jeAktivno()) neaktivnoOd = 0L
            else if (neaktivnoOd == 0L) neaktivnoOd = sada
            else if (sada - neaktivnoOd >= SIROCE_MS) {
                sakrij()
                posleSirocenja()
                return
            }
            postaviKasnjenje(proveraKasnjenja())
            // Okret ekrana: prozor preko drugih aplikacija se ne pravi iznova,
            // pa se sirina, statusna traka i izrez za kameru proveravaju ovde.
            if (kljucRasporeda() != raspored) primeniRaspored()
            v.postDelayed(this, 500)
        }
    }

    fun prikazi(): Boolean {
        if (pill != null) return true
        val servis = InsertService.kontekstZaTraku()
        ctx = servis ?: context
        windows = ctx.getSystemService(WindowManager::class.java)
        tipProzora = if (servis != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                     else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val text = TextView(ctx).apply {
            text = LISTENING
            textSize = 16f
            setTextColor(DIM)
            gravity = Gravity.TOP or Gravity.START
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = false
            includeFontPadding = true
            // Podrazumevano (HIGH_QUALITY) prelamanje preuredi i ranije redove
            // kad stigne nova rec, pa bi reci skakale. Jednostavno prelamanje
            // menja samo poslednji red.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            }
        }
        // Pravougaona traka, bez zaobljenja (1.99), potpuno neprovidna.
        kartica.setColor(CRNO)
        val view = FrameLayout(ctx).apply {
            background = kartica
            addView(text, FrameLayout.LayoutParams(-1, visinaTeksta(text)))
        }
        pill = view
        preview = text
        val params = parametri()
        return runCatching { windows.addView(view, params) }.onSuccess {
            kasni = false
            poslednjiTekst = ""
            pocetak = 0
            view.post(sat)
        }.onFailure {
            pill = null
            preview = null
        }.isSuccess
    }

    fun osvezi(seconds: Int, busy: Boolean, polishing: Boolean) { /* No elapsed-time UI. */ }

    /** Ceo prepis do sada; okvir sam bira sta se vidi. */
    fun pregled(tekst: String) {
        val t = preview ?: return
        poslednjiTekst = tekst.trim()
        pocetak = OkvirTekst.vidljiviPocetak(poslednjiTekst, pocetak)
        postaviTekst(t)
        oboji()
    }

    private fun postaviTekst(t: TextView) {
        val deo = poslednjiTekst.substring(pocetak)
        t.text = deo.ifBlank { LISTENING }
        // setText pravi nov raspored odmah kad view vec ima sirinu; post je
        // za prvi prikaz, dok sirina jos nije poznata.
        pomeri(t)
        t.post { pomeri(t) }
    }

    private fun pomeri(t: TextView) {
        val layout = t.layout ?: return
        if (poslednjiTekst.isNotBlank()) {
            val poceci = (0 until layout.lineCount).map { layout.getLineStart(it) }
            val novi = OkvirTekst.noviPocetak(pocetak, poceci)
            if (novi != pocetak) {
                pocetak = novi
                t.text = poslednjiTekst.substring(pocetak)
                t.post { pomeri(t) }
                return
            }
        }
        val vidljivo = t.height - t.totalPaddingTop - t.totalPaddingBottom
        t.scrollTo(0, OkvirTekst.pomak(layout.height, vidljivo))
    }

    /** Kratka poruka u istoj traci (npr. „Kopirano” kad nije bilo polja). */
    fun poruka(tekst: String) {
        val t = preview ?: return
        poslednjiTekst = tekst
        pocetak = 0
        kasni = false
        kartica.setColor(CRNO)
        t.text = tekst
        t.scrollTo(0, 0)
        t.setTextColor(Color.WHITE)
    }

    private fun postaviKasnjenje(novo: Boolean) {
        if (novo == kasni) return
        kasni = novo
        kartica.setColor(if (kasni) ZUTO else CRNO)
        oboji()
    }

    private fun oboji() {
        val prazno = poslednjiTekst.isBlank()
        preview?.setTextColor(when {
            kasni && prazno -> 0xFF4D4D4D.toInt()
            kasni -> Color.BLACK
            prazno -> DIM
            else -> Color.WHITE
        })
    }

    fun sakrij() {
        pill?.let {
            it.removeCallbacks(sat)
            runCatching { windows.removeView(it) }
        }
        pill = null
        preview = null
    }

    /** Pet redova teksta plus isti luft gore i dole kao do sada (12 dp). */
    private fun visinaTeksta(t: TextView) = t.lineHeight * MAX_REDOVA + dp(12) * 2

    private data class Uvuceno(val gore: Int, val levo: Int, val desno: Int)

    /** Statusna traka gore i izrez za kameru sa strane (u polozenom ekranu). */
    private fun uvuceno(): Uvuceno {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windows.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            )
            return Uvuceno(insets.top, insets.left, insets.right)
        }
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val gore = if (id > 0) context.resources.getDimensionPixelSize(id) else dp(24)
        return Uvuceno(gore, 0, 0)
    }

    private fun kljucRasporeda(): String {
        val u = uvuceno()
        val sirina = context.resources.displayMetrics.widthPixels
        return "$sirina/${u.gore}/${u.levo}/${u.desno}"
    }

    private fun parametri(): WindowManager.LayoutParams {
        val u = uvuceno()
        raspored = kljucRasporeda()
        val t = preview!!
        t.setPadding(dp(14) + u.levo, dp(12), dp(14) + u.desno, dp(12))
        pill!!.setPadding(0, u.gore, 0, 0)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            u.gore + visinaTeksta(t),
            tipProzora,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1f
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Bez ovoga sistem gura prozor ispod statusne trake.
                fitInsetsTypes = 0
            }
        }
    }

    private fun primeniRaspored() {
        val v = pill ?: return
        val params = parametri()
        runCatching { windows.updateViewLayout(v, params) }
        preview?.let { t -> t.post { pomeri(t) } }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val LISTENING = "Listening…"
        // Natpis „Listening…” je siv, ali neproziran (1.103), da ne izgleda mutno.
        const val DIM = 0xFFB0B0B0.toInt()
        const val MAX_REDOVA = 5
        const val SIROCE_MS = 3_000L
        const val CRNO = 0xFF000000.toInt()  // 100 % crno (od 1.98)
        const val ZUTO = 0xFFFFCC0D.toInt()  // neprovidno zuto (od 1.98)
    }
}
