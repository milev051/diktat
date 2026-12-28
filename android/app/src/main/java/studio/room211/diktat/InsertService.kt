package studio.room211.diktat

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Upisuje prepoznat tekst u polje u kome je kursor.
 *
 * Dve stvari koje nisu ocigledne:
 *
 *   * ACTION_PASTE ide PRE ACTION_SET_TEXT. Paste postuje poziciju kursora i
 *     prolazi u aplikacijama koje SET_TEXT tiho odbijaju, a SET_TEXT zamenjuje
 *     ceo sadrzaj polja pa mora rucno da vraca kursor na kraj.
 *
 *   * Trazi se u vise pokusaja. Aktivnost pokrenuta bocnim tasterom tek sto se
 *     zatvorila, pa fokus jos nije stigao nazad u polje — prvi pokusaj skoro
 *     uvek promasi. To je bio razlog zasto je tekst zavrsavao u clipboard-u.
 *
 * Zove se iz radne niti, jer ceka izmedju pokusaja.
 */
class InsertService : AccessibilityService() {

    companion object {
        private const val TRIES = 12
        private const val WAIT_MS = 120L
        private const val CLIP_RESTORE_MS = 450L

        @Volatile
        private var instance: InsertService? = null

        val isRunning: Boolean get() = instance != null

        /**
         * Kontekst za prozor trake (1.103). Prozor servisa pristupacnosti je
         * pouzdan, pa ga sistem crta potpuno neprovidno i kad propusta dodire;
         * obican prozor preko aplikacija Android 12+ tada svede na ~80 %.
         */
        fun kontekstZaTraku(): android.content.Context? = instance

        /** Vraca true ako je tekst zaista negde upisan. */
        fun insert(text: String, restoreClipboard: Boolean = false): Boolean =
            instance?.insertNow(text, restoreClipboard) ?: false

        fun previewLive(text: String): Boolean = instance?.previewNow(text) ?: false

        fun commitLive(text: String, restoreClipboard: Boolean): Boolean =
            instance?.commitNow(text, restoreClipboard) ?: false

        fun finishLive() { instance?.finishNow() }

        /**
         * Ima li uopste polja u koje bi tekst mogao da udje.
         * Bez pokusaja i cekanja — zove se pre snimanja, mora da bude trenutno.
         */
        fun hasInputField(): Boolean = instance?.findEditable()?.let {
            runCatching { @Suppress("DEPRECATION") it.recycle() }
            true
        } ?: false
    }

    private var odjavaEkrana: (() -> Unit)? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (odjavaEkrana == null) odjavaEkrana = Pokretanje.pratiEkran(this)
    }

    override fun onDestroy() {
        instance = null
        odjavaEkrana?.invoke()
        odjavaEkrana = null
        super.onDestroy()
    }

    /**
     * Dodir na polje za unos dok se snima = pauza ili nastavak (1.104).
     * Gleda se samo klik na polje koje se moze menjati; nasi prozori se
     * preskacu (traka ima svoj dodir).
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        if (!DictationService.isRecording || event.packageName == packageName) return
        val polje = runCatching { event.source?.isEditable == true }.getOrDefault(false) ||
            event.className?.toString()?.contains("EditText") == true
        if (polje) DictationService.prebaciPauzu()
    }
    override fun onInterrupt() {}

    private var liveNode: AccessibilityNodeInfo? = null
    private var livePreview = ""
    private var liveBlocked = false

    @Synchronized
    private fun previewNow(text: String): Boolean {
        if (text.isBlank() || liveBlocked) return false
        val node = findEditable() ?: return false.also { liveBlocked = true }
        try {
            if (liveNode != null && node != liveNode) {
                liveBlocked = true
                return false
            }
            val (kind, current) = sadrzaj(node)
            if (kind == Sadrzaj.NEJASNO) {
                liveBlocked = true
                return false
            }
            val replacement = if (livePreview.isEmpty()) current + text else {
                if (!current.endsWith(livePreview)) {
                    liveBlocked = true
                    return false
                }
                current.dropLast(livePreview.length) + text
            }
            if (!setExact(node, replacement)) {
                liveBlocked = true
                return false
            }
            if (liveNode == null) liveNode = AccessibilityNodeInfo.obtain(node)
            livePreview = text
            return true
        } finally {
            @Suppress("DEPRECATION") node.recycle()
        }
    }

    @Synchronized
    private fun commitNow(text: String, restoreClipboard: Boolean): Boolean {
        val oldNode = liveNode
        val oldPreview = livePreview
        val node = findEditable()
        if (node != null) {
            try {
                if (oldNode != null && node == oldNode) {
                    val (kind, current) = sadrzaj(node)
                    if (kind != Sadrzaj.NEJASNO && !current.endsWith(oldPreview)) {
                        // Korisnik je izmenio privremeni tekst: ne dodaj duplikat.
                        clearLive()
                        return true
                    }
                    if (kind != Sadrzaj.NEJASNO && current.endsWith(oldPreview) &&
                        setExact(node, current.dropLast(oldPreview.length) + text)
                    ) {
                        clearLive()
                        return true
                    }
                }
            } finally {
                @Suppress("DEPRECATION") node.recycle()
            }
        }
        // Ako je fokus presao u drugo polje, ukloni samo svoj nedovrseni rep.
        rollbackLive()
        clearLive()
        return insertNow(text, restoreClipboard)
    }

    @Synchronized
    private fun finishNow() {
        rollbackLive()
        clearLive()
    }

    private fun rollbackLive() {
        val oldNode = liveNode ?: return
        if (!oldNode.refresh()) return
        val (kind, current) = sadrzaj(oldNode)
        if (kind != Sadrzaj.NEJASNO && livePreview.isNotEmpty() &&
            current.endsWith(livePreview)) {
            setExact(oldNode, current.dropLast(livePreview.length))
        }
    }

    private fun clearLive() {
        liveNode?.let { @Suppress("DEPRECATION") it.recycle() }
        liveNode = null
        livePreview = ""
        liveBlocked = false
    }

    // ------------------------------------------------------------------

    /**
     * PASTE je prvi: ciljna aplikacija sama obradjuje natpis i selekciju.
     *
     * Accessibility tekst moze biti natpis i kada postoji selekcija.
     * Zato ne rekonstruisemo sadrzaj polja. SET_TEXT je rezerva samo za
     * eksplicitno prazno polje; ostalo ostaje u clipboard-u ako PASTE ne radi.
     */
    @Synchronized
    private fun insertNow(text: String, restoreClipboard: Boolean): Boolean {
        repeat(TRIES) {
            val node = findEditable()?.takeUnless { zakljucanEkran(it) }
            if (node != null) {
                // Native PASTE sam razlikuje natpis i tekst i postuje kursor.
                // node.text se nikad ne nadovezuje: WebView ume da prijavi
                // natpis kao tekst cak i sa selekcijom na njegovom kraju.
                val previous = if (restoreClipboard) currentClip() else null
                putOnClipboard(text)
                val done = paste(node)
                runCatching { @Suppress("DEPRECATION") node.recycle() }
                if (done) {
                    if (restoreClipboard) {
                        Thread.sleep(CLIP_RESTORE_MS)
                        putOnClipboard(previous ?: "")
                    }
                    return true
                }
                // SET_TEXT je dozvoljen samo kad nema sadrzaja za cuvanje.
                // Ne ponavljaj PASTE posle uspesnog upisa.
                val fallbackNode = findEditable()?.takeUnless { zakljucanEkran(it) }
                if (fallbackNode != null) {
                    try {
                        val replacement = InputContent.setTextFallback(
                            fallbackNode.text?.toString().orEmpty(),
                            fallbackNode.isShowingHintText,
                            text,
                        )
                        if (replacement != null && setText(fallbackNode, "", replacement)) {
                            if (restoreClipboard) putOnClipboard(previous ?: "")
                            return true
                        }
                    } finally {
                        @Suppress("DEPRECATION") fallbackNode.recycle()
                    }
                }
            }
            Thread.sleep(WAIT_MS)
        }
        // Upis nije prosao — tekst ide u clipboard i kad je vracanje ukljuceno,
        // jer je izgubiti ga gore od toga da ostane zapisan.
        putOnClipboard(text)
        return false
    }

    /** Polje zakljucanog ekrana (PIN, lozinka): diktat tu nikad ne ide (1.111). */
    private fun zakljucanEkran(node: AccessibilityNodeInfo): Boolean =
        Zakljucavanje.zakljucan(this) &&
            (node.isPassword || node.packageName?.toString() == "com.android.systemui")

    private fun currentClip(): String =
        getSystemService(ClipboardManager::class.java)
            ?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
            ?: ""

    private fun paste(node: AccessibilityNodeInfo): Boolean =
        runCatching {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)

    /** Sta `node.text` zapravo znaci na ovom polju. */
    private enum class Sadrzaj { PRAZNO, TEKST, NEJASNO }

    /**
     * `node.text` na PRAZNOM polju vraca njegov NATPIS — „Message" u caskanju,
     * „Ovde probaj diktat" u nasoj probi — pa bi nadovezivanje upisalo taj
     * natpis ispred izdiktiranog teksta.
     *
     * Kursor na nuli postoji i kada WebView prikazuje samo natpis. Takvo
     * polje je NEJASNO i ide kroz PASTE, bez nadovezivanja na node.text.
     * Isti put cuva stvaran tekst kada korisnik postavi kursor na pocetak.
     */
    private fun sadrzaj(node: AccessibilityNodeInfo): Pair<Sadrzaj, String> {
        val tekst = node.text?.toString().orEmpty()
        if (tekst.isEmpty() || node.isShowingHintText) return Sadrzaj.PRAZNO to ""
        val hint = runCatching { node.hintText?.toString() }.getOrNull()
        if (InputContent.canAppend(tekst, hint, node.textSelectionStart, node.textSelectionEnd)) {
            return Sadrzaj.TEKST to tekst
        }
        return Sadrzaj.NEJASNO to tekst
    }

    private fun setText(node: AccessibilityNodeInfo, postojece: String, text: String): Boolean =
        setExact(node, postojece + text)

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

    private fun putOnClipboard(text: String) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("diktat", text))
    }
}
