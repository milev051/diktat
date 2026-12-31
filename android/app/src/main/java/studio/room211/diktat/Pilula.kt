package studio.room211.diktat

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Okvir preko ekrana dok diktat traje. Od 1.115 je kartica po uzoru na Agent
 * Desk ([Kartica], [Izgled]): ispod statusne trake, odvojena od ivica ekrana,
 * tamna, squircle uglovi, podloga 85 % (1.126), a tekst i ivica neprovidni. Zamenjuje crnu traku ravnih ivica
 * iz 1.98 i 1.99. Raste red po red do 5 redova (1.104), tekst levo, novi red
 * ulazi dole, a stari izlaze gore (vidi [OkvirTekst]). Kad prepis kasni, ivica
 * je zuta i povrsina blago zuta. Bez dugmeta.
 *
 * Prozor je FLAG_NOT_FOCUSABLE i FLAG_NOT_TOUCHABLE: polje u koje tekst ide
 * mora da zadrzi fokus, a dodiri prolaze kroz okvir i ne menjaju snimanje.
 */
class Pilula(
    private val context: Context,
    private val cfg: Config,
    private val granica: () -> Int,
    private val onStop: () -> Unit,
) {
    // Bira se pri svakom prikazu (1.103): prozor servisa pristupacnosti kad je
    // ukljucen, inace obican prozor preko aplikacija. Android 12+ obican prozor
    // koji propusta dodire deli dozvoljenu neprovidnost sa prikazom mikrofona.
    private var ctx: Context = context
    private var windows: WindowManager = context.getSystemService(WindowManager::class.java)
    private var tipProzora = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private var pill: FrameLayout? = null
    private var preview: TextView? = null
    private val kartica = Kartica(dp(Izgled.UGAO_DP).toFloat())
    private var kasni = false
    private var poslednjiTekst = ""
    private var direktno = false
    private var mala = false
    private var pocetak = 0
    private var raspored = ""
    private var redova = 1

    /** Postavlja servis: snima li se ili se diktat jos zavrsava. */
    var jeAktivno: () -> Boolean = { true }
    /** Zove se kad traka predugo stoji bez snimanja i obrade. */
    var posleSirocenja: () -> Unit = {}
    private var neaktivnoOd = 0L

    /** Postavlja servis: da li prepis kasni (glas se cuje, a teksta nema). */
    var proveraKasnjenja: () -> Boolean = { false }

    /** Dodir bilo gde na ekranu; Android ne kaze gde (1.133). */
    var naDodir: () -> Unit = {}
    private var prikazanoOd = 0L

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
            drziEkran()
            // Okret ekrana: prozor preko drugih aplikacija se ne pravi iznova,
            // pa se sirina, statusna traka i izrez za kameru proveravaju ovde.
            if (kljucRasporeda() != raspored) primeniRaspored()
            v.postDelayed(this, 500)
        }
    }

    /** Ekran se ne gasi sam dok se snima (1.111), jer ugasen ekran znaci Stop. */
    private var drzi = true

    private fun drziEkran() {
        val treba = jeAktivno()
        if (treba == drzi) return
        drzi = treba
        primeniRaspored()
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
            setTextColor(Izgled.PRIGUSENO)
            setLineSpacing(dp(RAZMAK_REDOVA).toFloat(), 1f)
            gravity = Gravity.TOP or Gravity.START
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = false
            // 1.105: bez dodatnog lufta fonta. Sa njim je jedan red visi od
            // lineHeight (top/bottom umesto ascent/descent), pa je okvir od
            // jednog reda secao donji deo slova („g” u „Listening…”).
            includeFontPadding = false
            // Podrazumevano (HIGH_QUALITY) prelamanje preuredi i ranije redove
            // kad stigne nova rec, pa bi reci skakale. Jednostavno prelamanje
            // menja samo poslednji red.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            }
        }
        povrsina(false)
        val view = FrameLayout(ctx).apply {
            background = kartica
            addView(text, FrameLayout.LayoutParams(-1, visinaTeksta(text)))
            setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) naDodir()
                false
            }
        }
        prikazanoOd = android.os.SystemClock.elapsedRealtime()
        pill = view
        preview = text
        redova = 1
        drzi = true
        val params = parametri()
        return runCatching { windows.addView(view, params) }.onSuccess {
            kasni = false
            direktno = false
            mala = false
            poslednjiTekst = ""
            pocetak = 0
            view.post(sat)
            // I sam natpis „Listening…” se poravnava kao tekst (1.105).
            text.post { pomeri(text) }
        }.onFailure {
            pill = null
            preview = null
        }.isSuccess
    }

    /**
     * Dok snimanje traje oznaka mora da se vidi (1.133). Kad se servis
     * Pristupacnosti ponovo poveze, sistem skine njegov prozor, a okvir je i
     * dalje mislio da je prikazan. Tada se pravi iznova, sa istim sadrzajem.
     */
    fun odrzi() {
        if (pill?.isAttachedToWindow == true ||
            android.os.SystemClock.elapsedRealtime() - prikazanoOd < 1_000) return
        val (tekst, uPolju, bilaMala) = Triple(poslednjiTekst, direktno, mala)
        sakrij()
        if (!prikazi()) return
        postaviMalu(bilaMala)
        postavi(tekst, uPolju)
    }

    fun osvezi(seconds: Int, busy: Boolean, polishing: Boolean) { /* No elapsed-time UI. */ }

    /** Mala oznaka bez teksta, dok je korisnik u drugoj aplikaciji (1.132). */
    fun oznaka() {
        postaviMalu(true)
        postavi("", uPolju = true)
    }

    private fun postaviMalu(nova: Boolean) {
        if (mala == nova || pill == null) return
        mala = nova
        primeniRaspored()
    }

    /** Ceo prepis do sada; okvir sam bira sta se vidi. */
    fun pregled(tekst: String, uPolju: Boolean = false) {
        postaviMalu(false)
        postavi(tekst, uPolju)
    }

    private fun postavi(tekst: String, uPolju: Boolean) {
        val t = preview ?: return
        if (direktno != uPolju) pocetak = 0
        direktno = uPolju
        poslednjiTekst = tekst.trim()
        pocetak = OkvirTekst.vidljiviPocetak(poslednjiTekst, pocetak)
        postaviTekst(t)
        oboji()
    }

    private fun postaviTekst(t: TextView) {
        val deo = poslednjiTekst.substring(pocetak).ifBlank { if (direktno) SNIMA else LISTENING }
        t.text = deo
        // setText pravi nov raspored odmah kad view vec ima sirinu; post je
        // za prvi prikaz, dok sirina jos nije poznata.
        pomeri(t)
        t.post { pomeri(t) }
    }

    private fun pomeri(t: TextView) {
        val layout = t.layout ?: return
        // Okvir raste red po red do MAX_REDOVA (1.104), bez velike prazne trake.
        val novih = OkvirTekst.redovaOkvira(layout.lineCount, MAX_REDOVA)
        if (novih != redova) {
            redova = novih
            primeniRaspored()
            return
        }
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

    /** Kratka poruka u istoj traci (npr. „Saved in history” kad nije bilo polja). */
    fun poruka(tekst: String) {
        val t = preview ?: return
        postaviMalu(false)
        poslednjiTekst = tekst
        pocetak = 0
        kasni = false
        povrsina(false)
        t.text = tekst
        t.scrollTo(0, 0)
        t.setTextColor(Izgled.TEKST)
    }

    private fun postaviKasnjenje(novo: Boolean) {
        if (novo == kasni) return
        kasni = novo
        povrsina(kasni)
        oboji()
    }

    private fun povrsina(kasni: Boolean) =
        if (kasni) kartica.postavi(podloga(Izgled.ZUTA_POVRSINA), Izgled.ZUTO, dp(2).toFloat())
        else kartica.postavi(podloga(Izgled.POVRSINA), Izgled.IVICA, dp(1).toFloat())

    /** Obican prozor preko aplikacija Android 12+ sam svede na 80 %, pa se tu ne sabira. */
    private fun podloga(boja: Int) =
        if (sistemProvidi(tipProzora, Build.VERSION.SDK_INT)) boja else Izgled.providna(boja)

    private fun oboji() {
        preview?.setTextColor(
            if (poslednjiTekst.isBlank()) Izgled.PRIGUSENO else Izgled.TEKST)
    }

    fun sakrij() {
        pill?.let {
            it.removeCallbacks(sat)
            runCatching { windows.removeView(it) }
        }
        pill = null
        preview = null
    }

    /** Trenutni broj redova (1 do 5) plus luft gore i dole. */
    private fun visinaTeksta(t: TextView) =
        OkvirTekst.visinaOkvira(redova, t.lineHeight, dp(LUFT_Y), dp(RAZMAK_REDOVA))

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

    private fun sirinaEkrana(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.currentWindowMetrics.bounds.width()
        else context.resources.displayMetrics.widthPixels

    private fun kljucRasporeda(): String {
        val u = uvuceno()
        return "${sirinaEkrana()}/${u.gore}/${u.levo}/${u.desno}"
    }

    private fun parametri(): WindowManager.LayoutParams {
        val u = uvuceno()
        raspored = kljucRasporeda()
        val t = preview!!
        t.setPadding(dp(LUFT_X), dp(LUFT_Y), dp(LUFT_X), dp(LUFT_Y))
        val m = OkvirTekst.mesto(sirinaEkrana(), u.gore, u.levo, u.desno, dp(OD_IVICE), dp(NAJVISE))
        val sirina = if (!mala) m.sirina
            else minOf(m.sirina, kotlin.math.ceil(t.paint.measureText(SNIMA)).toInt() + dp(LUFT_X) * 2 + 1)
        return WindowManager.LayoutParams(
            sirina,
            visinaTeksta(t),
            tipProzora,
            zastavice(drzi),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = propusnaNeprovidnost(ctx, tipProzora)
            x = m.x + (m.sirina - sirina) / 2
            y = m.y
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
        preview?.let { t ->
            t.layoutParams = t.layoutParams.apply { height = visinaTeksta(t) }
        }
        runCatching { windows.updateViewLayout(v, params) }
        preview?.let { t -> t.post { pomeri(t) } }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    internal companion object {
        fun sistemProvidi(tip: Int, sdk: Int) =
            sdk >= 31 && tip == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        /** Traka nikad ne prima dodir: on ide aplikaciji ispod. */
        fun zastavice(drziEkran: Boolean): Int =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                // Samo javlja DA je ekran dodirnut, bez mesta (1.133).
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (drziEkran) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0)

        const val LISTENING = "Listening…"
        const val SNIMA = "Recording…"
        const val MAX_REDOVA = 5
        const val SIROCE_MS = 3_000L
        // Razmaci u dp.
        const val LUFT_X = 18
        const val LUFT_Y = 14
        const val RAZMAK_REDOVA = 4
        const val OD_IVICE = 10
        const val NAJVISE = 640
    }
}
