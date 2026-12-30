package studio.room211.diktat

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * Glasovna tastatura, isto kao Google Voice Typing.
 *
 * Samsung tastatura u „Voice input" nudi GLASOVNE TASTATURE: tastature sa
 * podtipom `imeSubtypeMode="voice"` i `isAuxiliary="true"` (tako je prijavljen
 * i Google-ov `VoiceInputMethodService`, provereno preko `dumpsys input_method`
 * 22.09.2026). `SttService` (RecognitionService) je druga vrsta komponente i u
 * tu listu ne ulazi, pa je mikrofon na tastaturi i dalje zvao Google, koji bez
 * Google aplikacije ne radi.
 *
 * Tok: tastatura se prebaci na nas, mi odmah pocnemo da slusamo, dodir na
 * panel zavrsi, tekst ide pravo u polje (`commitText`, bez Pristupacnosti), a
 * tastatura se vrati na prethodnu.
 */
class GlasovnaTastatura : InputMethodService() {

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    private var recorder: Recorder? = null
    private var pocetak = 0L
    private var obradjuje = false
    private val zakljucavanje by lazy { Zakljucavanje.za(this) }
    private var panel: View? = null
    /** Posle Stop-a ili odbijenog starta zbog zakljucavanja snimanje ne krece samo (1.111). */
    private var zaustavljenZakljucavanjem = false
    private var poljeNaPocetku: Pair<String?, Int>? = null
    private var natpis: TextView? = null
    private var brojac: TextView? = null
    private val tik = Runnable { osvezi() }

    override fun onCreate() {
        super.onCreate()
        cfg = Config(this)
    }

    override fun onCreateInputView(): View {
        val tamno = Color.parseColor("#1F2933")
        val brojacView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(10), dp(22), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#1C8F3D"))
            }
            text = "00"
        }
        val natpisView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.parseColor("#CCFFFFFF"))
            gravity = Gravity.CENTER
            text = "Listening… tap to finish"
        }
        val otkazi = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#99FFFFFF"))
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            text = "Cancel"
            setOnClickListener { otkazi() }
        }
        natpis = natpisView
        brojac = brojacView
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(tamno)
            setPadding(dp(16), dp(20), dp(16), dp(8))
            minimumHeight = dp(220)
            // Ceo panel je dugme: prst ide na tastaturu ne gledajuci.
            isClickable = true
            setOnClickListener { zavrsi() }
            addView(brojacView)
            addView(natpisView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14) })
            addView(otkazi, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) })
        }.also { panel = it }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        cfg = Config(this)
        if (zaustavljenZakljucavanjem) {
            if (!obradjuje) natpis?.text = "Recording stopped. Tap to go back."
            return
        }
        if (recorder != null || obradjuje) return
        if (!Pokretanje.sme(this)) {
            // Ni posle otkljucavanja ne krece samo (1.113).
            zaustavljenZakljucavanjem = true
            natpis?.text = "Phone is locked. Tap to go back."
            return
        }
        pocni()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Korisnik je otisao iz polja: snimak nema gde da ode.
        if (recorder != null) {
            // Zakljucavanje sakrije tastaturu: to je Stop, ne otkaz (1.111).
            if (Zakljucavanje.ekranUpaljen(this)) odbaci() else zaustaviZbogZakljucavanja()
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        odbaci()
        super.onDestroy()
    }

    private fun pocni() {
        try {
            recorder = Recorder(cfg.sampleRate, Tisina.za(this, cfg)).also { it.start() }
        } catch (exc: Exception) {
            natpis?.text = "Microphone unavailable"
            return
        }
        pocetak = System.currentTimeMillis()
        poljeNaPocetku = polje()
        panel?.keepScreenOn = true
        zakljucavanje.prati { zaustaviZbogZakljucavanja() }
        natpis?.text = "Listening… tap to finish"
        boja("#1C8F3D")
        handler.post(tik)
    }

    private fun polje() = currentInputEditorInfo?.let { it.packageName to it.fieldId }

    private fun zaustaviZbogZakljucavanja() {
        if (recorder == null) return
        zaustavljenZakljucavanjem = true
        Zakljucavanje.budanZaPrepis(this)
        zavrsi()
    }

    private fun pustiEkran() {
        zakljucavanje.pusti()
        panel?.keepScreenOn = false
    }

    private fun osvezi() {
        if (recorder == null) return
        val sekundi = ((System.currentTimeMillis() - pocetak) / 1000).toInt()
        brojac?.text = if (sekundi >= 60) "%d:%02d".format(sekundi / 60, sekundi % 60)
        else "%02d".format(sekundi)
        // Ista granica kao kod bocnog tastera: zaboravljen mikrofon ne sme da snima satima.
        if (sekundi >= Prepoznaj.granica(cfg)) {
            zavrsi()
            return
        }
        handler.postDelayed(tik, 250)
    }

    private fun zavrsi() {
        if (obradjuje) return
        // Posle greske dodir samo vraca tastaturu, da korisnik ne ostane zaglavljen.
        val snimac = recorder ?: return vratiTastaturu()
        handler.removeCallbacks(tik)
        recorder = null
        pustiEkran()
        val pcm = snimac.stop()
        cfg.addRecordedSeconds(pcm.size / 2.0 / cfg.sampleRate)
        obradjuje = true
        natpis?.text = "Processing…"
        boja("#E08A00")
        thread {
            val tekst = runCatching { Prepoznaj.tekst(pcm, cfg) }
            handler.post {
                obradjuje = false
                tekst.onSuccess { t ->
                    if (t.isNotBlank()) {
                        // Razmak na kraju, osim kad se diktat zavrsio komandom
                        // „novi red": tada prelom pojede i razmak.
                        val gotov = TextPolish.glasovneKomande(t.trim() + " ").trimStart()
                        upisi(gotov)
                        cfg.addHistory(gotov)
                    }
                    vratiTastaturu()
                }.onFailure { greska ->
                    if (greska is Prepoznaj.Nepotpuno) {
                        // Deo se ne upisuje kao ceo diktat, ali se ni ne gubi (1.122).
                        cfg.addHistory(greska.deo)
                        kopiraj(greska.deo)
                        natpis?.text = "Transcription was interrupted. The recognized part is in the clipboard and history."
                    } else {
                        natpis?.text = "Failed: ${greska.message ?: "unknown error"}"
                    }
                    boja("#C62828")
                }
            }
        }
    }

    /** Polje, a ako vise nije dostupno (zakljucan telefon), clipboard. */
    private fun upisi(tekst: String) {
        val uPolje = !zaustavljenZakljucavanjem ||
            (!Zakljucavanje.zakljucan(this) && polje() == poljeNaPocetku)
        if (uPolje && currentInputConnection?.commitText(tekst, 1) == true) return
        kopiraj(tekst)
    }

    private fun kopiraj(tekst: String) {
        getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("diktat", tekst))
    }

    private fun otkazi() {
        odbaci()
        vratiTastaturu()
    }

    private fun odbaci() {
        handler.removeCallbacks(tik)
        pustiEkran()
        recorder?.stop()?.let { cfg.addRecordedSeconds(it.size / 2.0 / cfg.sampleRate) }
        recorder = null
    }

    private fun vratiTastaturu() {
        zaustavljenZakljucavanjem = false
        val vraceno = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else false
        if (!vraceno) requestHideSelf(0)
    }

    private fun boja(hex: String) {
        (brojac?.background as? GradientDrawable)?.setColor(Color.parseColor(hex))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
