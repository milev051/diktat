package studio.room211.diktat

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi

/** Kojim putem tekst ide u polje (1.126). Clipboard nije nijedan od njih. */
internal object PutUpisa {
    enum class Put { VEZA, SET_TEXT, NISTA }

    /**
     * `veza`: aktivna veza sa urednikom (API 33+), upisuje na kursor i menja
     * selekciju. `praznoPolje`: SET_TEXT menja ceo sadrzaj, pa sme samo tada.
     * `cekajVezu`: veza ume da kasni za fokusom, pa SET_TEXT ne ide odmah.
     */
    fun izaberi(veza: Boolean, praznoPolje: Boolean, zabranjeno: Boolean, cekajVezu: Boolean): Put = when {
        zabranjeno -> Put.NISTA
        veza -> Put.VEZA
        praznoPolje && !cekajVezu -> Put.SET_TEXT
        else -> Put.NISTA
    }

    fun lozinka(tip: Int): Boolean {
        val varijanta = tip and InputType.TYPE_MASK_VARIATION
        return when (tip and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> varijanta == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                varijanta == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                varijanta == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> varijanta == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}

/** Aplikacija ispred korisnika (1.131), da upis tokom govora stane kad se promeni. */
internal object PrednjaAplikacija {
    /**
     * Tastatura, zavesa i Diktatov okvir nisu prozori aplikacije. Diktatove
     * providne aktivnosti i sistemski dijalozi jesu, ali korisnik nije presao
     * u drugu aplikaciju. Null znaci „ne zna se“, a ne „promenjena je“.
     */
    fun iz(prozori: List<AccessibilityWindowInfo>, nas: String): String? = prozori
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
        ?.root?.packageName?.toString()?.takeUnless { it == nas || sistemski(it) }

    private fun sistemski(paket: String) = paket == "android" || paket == "com.android.systemui" ||
        paket.endsWith(".permissioncontroller") || paket.endsWith(".packageinstaller") ||
        paket.endsWith(".intentresolver")
}

/**
 * Upisuje prepoznat tekst u polje u kome je kursor, bez clipboard-a (1.126).
 *
 * Glavni put je veza sa urednikom teksta koju Android 13+ daje servisu
 * Pristupacnosti (`flagInputMethodEditor`): isti upis kao sa tastature, na
 * kursor, nezavisno od toga koja je tastatura ukljucena.
 *
 * Trazi se u vise pokusaja. Aktivnost pokrenuta bocnim tasterom tek sto se
 * zatvorila, pa fokus jos nije stigao nazad u polje i prvi pokusaj skoro uvek
 * promasi. Zato se zove iz radne niti.
 */
class InsertService : AccessibilityService() {

    enum class Ishod { UPISANO, NEMA_POLJA, NIJE_PRIMLJENO }

    companion object {
        private const val TRIES = 12
        private const val WAIT_MS = 120L
        /** Toliko posle dodira na Send praznjenje polja jos pripada njemu. */
        private const val KLIK_VAZI_MS = 1_000L
        private const val SNIMAK_MS = 150L
        /** Toliko pokusaja se ceka veza pre nego sto SET_TEXT dobije red. */
        private const val CEKAJ_VEZU = 3

        @Volatile
        private var instance: InsertService? = null

        val isRunning: Boolean get() = instance != null

        /**
         * Kontekst za prozor trake (1.103). Prozor servisa pristupacnosti je
         * pouzdan, pa ga sistem crta kako je zadato i kad propusta dodire;
         * obican prozor preko aplikacija Android 12+ tada svede na ~80 %.
         */
        fun kontekstZaTraku(): android.content.Context? = instance

        /** U testu se zamenjuje, jer tamo nema sistema koji daje mogućnosti. */
        internal var mogucnosti: (InsertService) -> Int = { it.serviceInfo?.capabilities ?: 0 }

        /** Netačno i kad je dozvola ostala od verzije koja gestove nije tražila. */
        val primaGestove: Boolean get() = instance?.let {
            mogucnosti(it) and AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES != 0
        } == true

        /** Vraća razlog odbijanja ili null; [kraj] dobija true za potvrdu, false za otkaz. */
        internal fun prosledi(dodir: SnimljenDodir, kraj: (Boolean) -> Unit): String? {
            val servis = instance ?: return "nema_servisa"
            if (!primaGestove) return "nema_dozvole_za_gest"
            return runCatching {
                val gest = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(dodir.put, 0, dodir.ms)).build()
                val primljeno = servis.dispatchGesture(gest, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) = kraj(true)
                    override fun onCancelled(gestureDescription: GestureDescription?) = kraj(false)
                }, null)
                if (primljeno) null else "sistem"
            }.getOrElse { it.javaClass.simpleName }
        }

        internal fun generacija(): Long = instance?.editorGeneration?.get() ?: -1
        internal fun aplikacija(): String? = instance?.let {
            runCatching { PrednjaAplikacija.iz(it.windows, it.packageName) }.getOrNull()
        }
        internal fun izabrano(polje: AccessibilityNodeInfo): IzborPolja.Izabrano<AccessibilityNodeInfo>? =
            instance?.izbor?.izabrano?.takeIf { it.polje == polje }
        internal fun odbijeno(): String? = instance?.izbor?.odbijeno

        /** Nov diktat: raniji dodiri i raniji Send vise nista ne znace. */
        internal fun noviDiktat() {
            instance?.let {
                it.izbor.ponisti()
                it.klik = null
            }
        }

        /** Korisnik je dodirnuo ekran dok se snima; [prepis] je prikaz u tom trenutku. */
        internal fun dodir(prepis: String) { instance?.pratiDodir(prepis) }

        internal fun poljeUzivo(generacija: Long): PoljeUzivo? =
            if (Build.VERSION.SDK_INT >= 33) instance?.let { Veza.polje(it, generacija) } else null

        /** Tekst mora vec da bude u istoriji: ovde se nigde drugde ne cuva. */
        fun insert(text: String, pokusaja: Int = TRIES): Ishod =
            instance?.insertNow(text, pokusaja) ?: Ishod.NEMA_POLJA
    }

    private var odjavaEkrana: (() -> Unit)? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Ivica.pripremi(this)
        if (odjavaEkrana == null) odjavaEkrana = Pokretanje.pratiEkran(this)
    }

    override fun onDestroy() {
        instance = null
        Ivica.osvezi()
        odjavaEkrana?.invoke()
        odjavaEkrana = null
        nitIzbora.shutdownNow()
        super.onDestroy()
    }

    private val editorGeneration = java.util.concurrent.atomic.AtomicLong()
    private val selectionGeneration = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var kompozicija = false
    @Volatile private var poslednjaSelekcija = Long.MIN_VALUE
    @Volatile private var klik: Triple<String, Int, Long>? = null

    internal val izbor = IzborPolja<AccessibilityNodeInfo>()
    private val nitIzbora = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()

    private fun pratiDodir(prepis: String) {
        val vreme = android.os.SystemClock.elapsedRealtime()
        runCatching {
            nitIzbora.execute {
                runCatching {
                    oceniIzbor()           // sta je uradio prethodni dodir
                    izbor.dodirnuto(vreme, prepis)
                    snimiEkran(vreme)?.let { izbor.snimljeno(vreme, it) }
                }
            }
            for (ms in longArrayOf(120, 250, 450, 700, 1_000))
                nitIzbora.schedule({ runCatching { oceniIzbor() } }, ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    private fun oceniIzbor() {
        val pre = izbor.izabrano?.id
        val f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
        izbor.oceni(f, f?.windowId ?: -1, tastatura(windows), f?.text?.toString(), f?.textSelectionStart ?: -1,
            f != null && zabranjeno(f, null), android.os.SystemClock.elapsedRealtime())
        if (izbor.izabrano?.id != pre) DictationService.proveriSlanje?.invoke()
    }

    private fun tastatura(prozori: List<AccessibilityWindowInfo>) =
        prozori.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    /**
     * Polja koja su na ekranu u trenutku dodira. Trazi se od kraja stabla, jer
     * je polje za poruku obicno pri dnu. Kratak rok nije samo zbog brzine: kasnije
     * nadjeno polje je mozda vec otvorio sam dodir, pa se ne sme uzeti kao dokaz.
     */
    internal fun snimiEkran(vreme: Long): IzborPolja.Snimak<AccessibilityNodeInfo>? {
        val fokus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (android.os.SystemClock.elapsedRealtime() - vreme > SNIMAK_MS) return null
        val svi = windows
        val prozori = svi.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.isFocused }
        val polja = mutableListOf<AccessibilityNodeInfo>()
        val red = ArrayDeque<AccessibilityNodeInfo>()
        prozori.asReversed().forEach { p -> p.root?.let(red::addLast) }
        while (red.isNotEmpty() && android.os.SystemClock.elapsedRealtime() - vreme <= SNIMAK_MS) {
            val n = red.removeLast()
            if (n.isEditable) polja += n
            for (i in 0 until n.childCount) n.getChild(i)?.let(red::addLast)
        }
        return IzborPolja.Snimak(fokus, polja, prozori.map { it.id }.toSet(), tastatura(svi),
            fokus?.text?.toString(), fokus?.textSelectionStart ?: -1)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val proveri = DictationService.proveriSlanje ?: return
        val node = event.source ?: return
        if (node.isEditable) {
            if (zabranjeno(node, null)) return
            izbor.klik(node, android.os.SystemClock.elapsedRealtime(), DictationService.prepisSada?.invoke().orEmpty())
            proveri()
        } else if (DictationService.pratiSlanje &&
            znakSlanja(node.viewIdResourceName, node.contentDescription, node.text)) {
            val paket = event.packageName?.toString() ?: return
            klik = Triple(paket, event.windowId, android.os.SystemClock.elapsedRealtime())
            proveri()
        }
    }

    internal data class PoljeUzivo(
        val identitet: AccessibilityNodeInfo,
        val sadrzaj: String,
        val prazno: Boolean,
        val klik: Boolean,
        val selekcija: Boolean,
        val upisi: (String, () -> Boolean) -> Boolean,
    )
    override fun onInterrupt() {}

    @RequiresApi(33)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            kompozicija = false
            poslednjaSelekcija = Long.MIN_VALUE
            editorGeneration.incrementAndGet()
        }

        override fun onFinishInput() {
            editorGeneration.incrementAndGet()
        }

        override fun onUpdateSelection(
            oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
            candidatesStart: Int, candidatesEnd: Int,
        ) {
            kompozicija = candidatesStart >= 0 && candidatesEnd > candidatesStart
            if (newSelStart >= 0 && newSelStart != newSelEnd)
                poslednjaSelekcija = android.os.SystemClock.elapsedRealtime()
            selectionGeneration.incrementAndGet()
            // Polje je mozda upravo ispraznjeno: ne ceka se sledeca provera.
            if (newSelStart == 0 && newSelEnd == 0 && DictationService.pratiSlanje)
                DictationService.proveriSlanje?.invoke()
        }
    }

    // ------------------------------------------------------------------

    @Synchronized
    private fun insertNow(text: String, pokusaja: Int): Ishod {
        var imaPolja = false
        repeat(pokusaja) { i ->
            val node = findEditable()
            try {
                val urednik = if (Build.VERSION.SDK_INT >= 33) Veza.urednik(this, node != null) else null
                if (node != null || urednik != null) imaPolja = true
                val praznoPolje = node != null && InputContent.setTextFallback(
                    node.text?.toString().orEmpty(), node.isShowingHintText, text) != null
                when (PutUpisa.izaberi(
                    veza = urednik != null,
                    praznoPolje = praznoPolje,
                    zabranjeno = zabranjeno(node, urednik),
                    cekajVezu = Build.VERSION.SDK_INT >= 33 && i < minOf(CEKAJ_VEZU, pokusaja - 1),
                )) {
                    // Posle predaje se nikad ne pokusava ponovo: commitText ne
                    // vraca uspeh, a drugi pokusaj bi mogao da upise dvaput.
                    PutUpisa.Put.VEZA -> if (Veza.upisi(this, text)) return zapisi("veza")
                    PutUpisa.Put.SET_TEXT -> if (setExact(node!!, text)) return zapisi("set_text")
                    PutUpisa.Put.NISTA -> {}
                }
            } finally {
                runCatching { @Suppress("DEPRECATION") node?.recycle() }
            }
            if (i < pokusaja - 1) Thread.sleep(WAIT_MS)
        }
        val ishod = if (imaPolja) Ishod.NIJE_PRIMLJENO else Ishod.NEMA_POLJA
        zapisi(ishod.name.lowercase())
        return ishod
    }

    private fun zapisi(put: String): Ishod {
        runCatching {
            Potrosnja.pripremi(this)
            Potrosnja.upisi("upis put=$put")
        }
        return Ishod.UPISANO
    }

    /** Lozinka i PIN nikad, a na zakljucanom telefonu ni sistemska polja (1.111). */
    private fun zabranjeno(node: AccessibilityNodeInfo?, urednik: EditorInfo?): Boolean {
        if (node?.isPassword == true || (urednik != null && PutUpisa.lozinka(urednik.inputType))) return true
        return Zakljucavanje.zakljucan(this) &&
            (node?.packageName?.toString() == "com.android.systemui" || urednik?.packageName == "com.android.systemui")
    }

    /** API 33+ stoji zasebno, da stariji Android te klase nikad ne ucita. */
    @RequiresApi(33)
    private object Veza {
        /** Urednik u kome je unos poceo, ili null. TYPE_NULL bez polja nije polje za tekst. */
        fun urednik(servis: InsertService, imaPolje: Boolean): EditorInfo? {
            val metoda = servis.inputMethod ?: return null
            if (!metoda.currentInputStarted || metoda.currentInputConnection == null) return null
            val info = metoda.currentInputEditorInfo ?: return null
            return info.takeIf { it.inputType != InputType.TYPE_NULL || imaPolje }
        }

        fun polje(servis: InsertService, generacija: Long): PoljeUzivo? = runCatching {
            if (generacija != servis.editorGeneration.get() || Zakljucavanje.zakljucan(servis)) return null
            val metoda = servis.inputMethod ?: return null
            val info = urednik(servis, false) ?: return null
            val veza = metoda.currentInputConnection ?: return null
            val node = servis.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
            val paket = node.packageName?.toString() ?: return null
            if (!node.isEditable || !node.isFocused || paket != info.packageName ||
                servis.zabranjeno(node, info) || paket == "com.android.systemui") return null
            val selekcija = servis.selectionGeneration.get()
            val sadrzaj = veza.getSurroundingText(256, 256, 0) ?: return null
            if (generacija != servis.editorGeneration.get()) return null
            val klik = servis.klik?.let { (ime, prozor, vreme) ->
                ime == paket && prozor == node.windowId &&
                    android.os.SystemClock.elapsedRealtime() - vreme in 0..KLIK_VAZI_MS
            } == true
            val prazno = sadrzaj.offset <= 0 && sadrzaj.text.isEmpty()
            val birano = sadrzaj.selectionStart != sadrzaj.selectionEnd ||
                (prazno && android.os.SystemClock.elapsedRealtime() - servis.poslednjaSelekcija in 0..600)
            PoljeUzivo(node, sadrzaj.text.toString(), prazno, klik, birano) { tekst, dozvoljeno ->
                runCatching {
                    if (!node.refresh() || !node.isFocused || node.isPassword ||
                        (node.textSelectionStart >= 0 && node.textSelectionStart != node.textSelectionEnd) ||
                        generacija != servis.editorGeneration.get() || selekcija != servis.selectionGeneration.get() ||
                        servis.kompozicija || sadrzaj.selectionStart != sadrzaj.selectionEnd ||
                        Zakljucavanje.zakljucan(servis) || !dozvoljeno()) false
                    else {
                        // Povratna vrednost ne postoji: nakon pokušaja predaje nema ponavljanja.
                        runCatching { veza.commitText(tekst, 1, null) }
                        true
                    }
                }.getOrDefault(false)
            }
        }.getOrNull()

        fun upisi(servis: InsertService, text: String): Boolean {
            val veza = servis.inputMethod?.currentInputConnection ?: return false
            veza.commitText(text, 1, null)
            return true
        }
    }

    private fun setExact(node: AccessibilityNodeInfo, merged: String): Boolean =
        runCatching {
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, merged
                )
            }
            if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return@runCatching false
            }
            // SET_TEXT ostavi kursor na pocetku; vrati ga na kraj.
            node.performAction(
                AccessibilityNodeInfo.ACTION_SET_SELECTION,
                Bundle().apply {
                    putInt(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, merged.length
                    )
                    putInt(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, merged.length
                    )
                },
            )
            true
        }.getOrDefault(false)

    // ------------------------------------------------------------------

    /** Prvo pravi fokus unosa, pa tek onda trazenje po stablu prozora. */
    internal fun findEditable(): AccessibilityNodeInfo? {
        runCatching { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            .getOrNull()
            ?.let { if (it.isEditable) return it }

        // Fokus ume da bude u prozoru koji nije "aktivan" — npr. iznad tastature.
        runCatching { windows }.getOrNull().orEmpty().forEach { window ->
            val root = runCatching { window.root }.getOrNull() ?: return@forEach
            focusedEditable(root)?.let { return it }
        }

        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        return focusedEditable(root)
    }

    private fun focusedEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && (node.isFocused || node.isAccessibilityFocused)) return node
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            focusedEditable(child)?.let { return it }
        }
        return null
    }
}
