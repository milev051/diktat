package studio.room211.diktat

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.progressindicator.LinearProgressIndicator
import studio.room211.diktat.Ui.body
import studio.room211.diktat.Ui.button
import studio.room211.diktat.Ui.card
import studio.room211.diktat.Ui.choice
import studio.room211.diktat.Ui.indent
import studio.room211.diktat.Ui.setBranchEnabled
import studio.room211.diktat.Ui.dp
import studio.room211.diktat.Ui.field
import studio.room211.diktat.Ui.switch
import java.io.File

class MainActivity : AppCompatActivity() {

    private companion object {
        /** Zelena je ista u svetloj i tamnoj temi; Material You je ovde ne dira. */
        val ZELENA = 0xFF2E7D32.toInt()

        /** Izbor „Interpunkcija": kljuc -> natpis na dugmetu. Isto kao na Mac-u. */
        val INTERPUNKCIJA = listOf(
            "sva" to "All",
            "zarezi" to "Commas and ?",
            "bez" to "None",
        )
    }

    private lateinit var cfg: Config
    private lateinit var trafficLine: TextView
    private lateinit var polishLine: TextView
    private lateinit var previewOut: TextView
    private lateinit var dictationStart: MaterialButton
    private lateinit var dictationStop: MaterialButton
    private val dictationHandler = Handler(Looper.getMainLooper())
    private val dictationTick = object : Runnable {
        override fun run() {
            updateDictationButtons()
            maybeAutoUpdate()
            dictationHandler.postDelayed(this, 250)
        }
    }
    private lateinit var historyRows: LinearLayout
    private var spisak: SpisakIstorije? = null
    private var prikazanaIstorija: List<String>? = null
    private lateinit var permissionCard: ViewGroup
    private lateinit var dozvoleRows: LinearLayout
    private lateinit var permissionRows: LinearLayout
    private lateinit var updateButton: MaterialButton
    private var updateButtonBackground: ColorStateList? = null
    private var updateButtonStroke: ColorStateList? = null
    private var updateButtonText: ColorStateList? = null
    private var updateLineColor: ColorStateList? = null
    private var novoIzdanje: Azuriranje.Izdanje? = null
    private var dugmeVerzije: MaterialButton? = null
    private var proveraUToku = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // Boje se preuzimaju sa pozadine telefona (Material You).
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        cfg = Config(this)
        Ivica.pripremi(this)
        askForPermissions()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(16)
            setPadding(side, dp(8), side, dp(32))
        }

        root.addView(dugmeAzuriranja())
        root.addView(button(this, "Start from edge") { Ivica.podesavanja(this) })
        // Siguran izlaz (1.100): kad traka ostane i diktat nece da stane.
        root.addView(button(this, "Stop and restart Diktat") { zaustaviIRestartuj() })
        root.addView(Ui.upisUzivo(this, cfg))
        root.addView(switch(this, "Lowercase", cfg.lowercase) { cfg.lowercase = it })
        root.addView(switch(this, "Remove diacritics", cfg.asciiDiacritics) { cfg.asciiDiacritics = it })
        root.addView(switch(this, "Abbreviations", cfg.abbreviations) { cfg.abbreviations = it })
        // Negacija kao ostali prekidaci (od 1.92); stanje iz 1.91 ostaje isto
        // jer se i dalje cuva kao `punctuation_on` (Config.stripPunctuation).
        root.addView(switch(this, "Remove punctuation", cfg.stripPunctuation) {
            cfg.stripPunctuation = it
            cfg.samoZarezi = false
        })
        root.addView(compactProvider())
        root.addView(compactKey())
        root.addView(compactSonioxKey())
        pauzaSonioxRow = Ui.pauzaSoniox(this, cfg).apply {
            visibility = if (cfg.transcriptionProvider == "soniox") View.VISIBLE else View.GONE
        }
        root.addView(pauzaSonioxRow)
        root.addView(kompresija())
        root.addView(nedostajuceDozvole())
        root.addView(istorija())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)

        // Tiha provera: nista ne iskace, dugme samo pozeleni ako ima nove verzije.
        if (cfg.updateCheckOnStart) proveriAzuriranje(tiho = true)
        val posleRestarta = cfg.porukaPosleRestarta
        if (posleRestarta.isNotBlank()) {
            cfg.porukaPosleRestarta = ""
            Toast.makeText(this, posleRestarta, Toast.LENGTH_LONG).show()
        }
        vratiPrekinutPrepis()

        // Sadrzaj ide ispod statusne trake, pa se razmak dodaje rucno. Visina
        // tastature se mora dodati na dno: bez toga tastatura prekrije polje u
        // koje se kuca i ne vidi se sta pises.
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom))
            // Kad tastatura izadje, polje u koje se kuca mora samo da dodje u
            // vidno polje — inace se do njega skroluje rukom svaki put.
            if (ime.bottom > 0) {
                view.post {
                    currentFocus?.let { fokus ->
                        fokus.requestRectangleOnScreen(
                            Rect(0, 0, fokus.width, fokus.height + dp(24)), false
                        )
                    }
                }
            }
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        Ivica.osvezi()
        showPermissions()
        showHistory()
        dictationHandler.post(dictationTick)
    }

    override fun onPause() {
        dictationHandler.removeCallbacks(dictationTick)
        super.onPause()
    }

    private fun updateDictationButtons() {
        if (!::dictationStart.isInitialized) return
        val recording = DictationService.isRecording
        dictationStart.isEnabled = true
        dictationStart.text = if (recording) "Stop" else "Record"

    }

    /**
     * Gasi proces i otvara aplikaciju iznova.
     *
     * Ako je prepis ostao samo na prikazu, ide u istoriju pre gašenja.
     */
    /**
     * Gasi snimanje, traku i servis (prikazan tekst ide u istoriju),
     * pa aplikaciju pokrece iznova. Proces se gasi, pa nestaje i traka koja bi
     * ostala posle kvara.
     */
    private fun zaustaviIRestartuj() {
        if (DictationService.isActive) {
            runCatching {
                startService(Intent(this, DictationService::class.java)
                    .setAction(DictationService.ACTION_RESET))
            }
        }
        android.os.Handler(mainLooper).postDelayed({ ponovoPokreni() }, 700)
    }

    private fun ponovoPokreni() {
        val tekst = cfg.nedovrseniPrepis.trim()
        if (tekst.isNotBlank()) {
            cfg.addHistory(TextPolish.glasovneKomande(tekst))
            cfg.nedovrseniPrepis = ""
            cfg.porukaPosleRestarta = "The interrupted transcript is saved in history."
        }
        val restart = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pending = PendingIntent.getActivity(
            applicationContext,
            77,
            restart,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
        )
        getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC, System.currentTimeMillis() + 400, pending)
        finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(0)
    }

    private fun vratiPrekinutPrepis() {
        if (DictationService.isRecording) return
        val tekst = cfg.nedovrseniPrepis.trim()
        if (tekst.isBlank()) return
        cfg.addHistory(TextPolish.glasovneKomande(tekst))
        cfg.nedovrseniPrepis = ""
        Toast.makeText(
            this,
            "The interrupted transcript is saved in history.",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun dictationCommand(action: String) {
        if (action == DictationService.ACTION_START) Pokretanje.posalji(this, action)
        else startService(Intent(this, DictationService::class.java).setAction(action))
        updateDictationButtons()
    }

    // ------------------------------------------------------------ kartice

    /**
     * Sta jos nije odobreno, sa dugmetom koje vodi tacno tamo.
     *
     * Podesavanja su na Samsungu razbacana po pet ekrana, pa je bez ovoga
     * korisnik morao da zna gde je sta. Kartica se crta pri svakom povratku u
     * aplikaciju i nestaje sama kada je sve odobreno.
     */
    private fun nedostajuceDozvole(): ViewGroup {
        permissionRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        permissionCard = permissionRows
        return permissionRows
    }

    /** Jedna stavka provere: ime, zasto treba, da li je odobrena i gde se odobrava. */
    private data class Provera(
        val naziv: String,
        val zasto: String,
        val odobreno: () -> Boolean,
        val otvori: () -> Unit,
        /** Neobavezne stavke se ne guraju na vrh ekrana, samo se vidi stanje. */
        val obavezna: Boolean = true,
    )

    private fun provere(): List<Provera> {
        val spisak = mutableListOf(
            Provera(
                "Microphone",
                "needed for recording",
                { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
                { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) },
            ),
            Provera(
                "Digital assistant",
                "the side button starts dictation",
                { jeNas(secure("assistant")) || jeNas(secure("voice_interaction_service")) },
                {
                    openAny(
                        "android.settings.VOICE_INPUT_SETTINGS",
                        Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS,
                    )
                },
            ),
            Provera(
                "Display over other apps",
                "timer while recording",
                { Settings.canDrawOverlays(this) },
                {
                    runCatching {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName"),
                            )
                        )
                    }
                },
            ),
            Provera(
                "Text input (Accessibility)",
                "without it, text is only saved in history",
                { InsertService.isRunning },
                { openAny(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            ),
            Provera(
                "Install updates",
                "installs new versions from the app",
                { Azuriranje.smeDaInstalira(this) },
                { Azuriranje.otvoriDozvolu(this) },
            ),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            spisak += Provera(
                "Notifications",
                "dictation status in the status bar",
                {
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                },
                { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) },
            )
        }
        // Samsung tastatura za mikrofon prihvata samo Google-ove pakete
        // (`com.google.android…`), pa Diktat tamo ne moze; Gboard pita sistem
        // koja je glasovna tastatura izabrana i poštuje izbor (22.09.2026).
        spisak += Provera(
            "Gboard microphone",
            "turn on “Diktat voice input” in the keyboard list; the Gboard " +
                "microphone then uses Diktat. Samsung Keyboard does not allow this.",
            { jeNas(secure("enabled_input_methods")) },
            { openAny(Settings.ACTION_INPUT_METHOD_SETTINGS) },
            obavezna = false,
        )
        return spisak
    }

    private fun odobreno(stavka: Provera) =
        runCatching { stavka.odobreno() }.getOrDefault(false)

    private fun showPermissions() {
        val sve = provere()

        if (::permissionRows.isInitialized) {
            permissionRows.removeAllViews()
            val nedostaju = sve.filter { it.obavezna && !odobreno(it) }
            permissionCard.visibility = if (nedostaju.isEmpty()) View.GONE else View.VISIBLE
            for (stavka in nedostaju) {
                permissionRows.addView(button(this, "Allow: ${stavka.naziv}") { stavka.otvori() })
            }
        }

        // Puna lista istih ekrana: odobreno nosi kvacicu i pritajeno je, jer
        // sluzi samo za kasniju promenu, a neodobreno ostaje da se istice.
        if (!::dozvoleRows.isInitialized) return
        dozvoleRows.removeAllViews()
        for (stavka in sve) {
            val ok = odobreno(stavka)
            val dugme = button(this, if (ok) "✓ ${stavka.naziv}" else stavka.naziv) {
                stavka.otvori()
            }
            if (ok) dugme.alpha = 0.55f
            dozvoleRows.addView(dugme)
            if (!ok) dozvoleRows.addView(indent(this, body(this, stavka.zasto)))
        }
    }

    /** Sistemsko podesavanje kao tekst; nedostupno se ponasa kao prazno. */
    private fun secure(kljuc: String): String =
        runCatching { Settings.Secure.getString(contentResolver, kljuc).orEmpty() }
            .getOrDefault("")

    private fun jeNas(vrednost: String) = vrednost.contains(packageName)

    /**
     * Azuriranje sa GitHub izdanja, bez natpisa na ekranu.
     *
     * Aplikacija nije na Google Play-u. Nova verzija se preuzima sama kada se
     * ne snima; Android i dalje trazi potvrdu instalacije.
     */
    private var downloadRunning = false
    private var attemptedUpdate = ""
    private var pendingApk: File? = null
    private lateinit var geminiKeyRow: LinearLayout
    private lateinit var sonioxKeyRow: LinearLayout
    private lateinit var pauzaSonioxRow: LinearLayout
    private lateinit var geminiCheck: MaterialButton
    private var keyCheckGeneration = 0

    private fun prikaziStanje(poruka: String, izdanje: Azuriranje.Izdanje?) {
        novoIzdanje = izdanje
        dugmeVerzije?.text = "Version ${versionName()}\n$poruka"
    }

    /**
     * Veliko dugme na vrhu: pokazuje instaliranu verziju i na klik pita GitHub
     * za novo izdanje. Ako ga ima, preuzima APK i otvara sistemsku instalaciju.
     */
    private fun dugmeAzuriranja(): MaterialButton {
        val dugme = button(this, "Version ${versionName()}\nCheck for updates") {
            val izdanje = novoIzdanje
            when {
                izdanje != null && !Azuriranje.smeDaInstalira(this) -> {
                    Toast.makeText(this, "Allow installing updates, then tap again.", Toast.LENGTH_LONG).show()
                    Azuriranje.otvoriDozvolu(this)
                }
                izdanje != null -> {
                    attemptedUpdate = ""
                    prikaziStanje("Downloading ${izdanje.oznaka}\u2026", izdanje)
                    preuzmiIzdanje(izdanje)
                }
                else -> proveriAzuriranje(tiho = false)
            }
        }
        dugme.minHeight = dp(64)
        dugme.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        dugme.contentDescription = "Check for updates"
        (dugme.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8)
        dugmeVerzije = dugme
        return dugme
    }

    private fun maybeAutoUpdate() {
        if (DictationService.isActive || downloadRunning || isFinishing || isDestroyed) return
        val apk = pendingApk
        if (apk != null) {
            pendingApk = null
            runCatching { Azuriranje.instaliraj(this, apk) }
            return
        }
        val release = novoIzdanje ?: return
        if (attemptedUpdate == release.oznaka || !Azuriranje.smeDaInstalira(this)) return
        attemptedUpdate = release.oznaka
        preuzmiIzdanje(release)
    }

    private fun compactProvider(): ViewGroup {
        val providers = listOf("gemini_live", "google", "soniox")
        val spinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Gemini Transcribe Live 1", "Google Speech-to-Text", "Soniox"))
            setSelection(providers.indexOf(cfg.transcriptionProvider).coerceAtLeast(0))
            contentDescription = "Transcription service"
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    cfg.transcriptionProvider = providers[position]
                    val isGemini = GeminiStt.isGeminiProvider(providers[position])
                    if (::geminiKeyRow.isInitialized) geminiKeyRow.visibility =
                        if (isGemini) View.VISIBLE else View.GONE
                    if (::sonioxKeyRow.isInitialized) sonioxKeyRow.visibility =
                        if (providers[position] == "soniox") View.VISIBLE else View.GONE
                    if (::pauzaSonioxRow.isInitialized) pauzaSonioxRow.visibility =
                        if (providers[position] == "soniox") View.VISIBLE else View.GONE
                    osveziKompresiju()
                }
            }
        }
        // Ceo izbor servisa stoji u okviru, istom kao polje kljuca ispod njega.
        return android.widget.FrameLayout(this).apply {
            background = okvir()
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
            addView(spinner, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.CENTER_VERTICAL,
            ))
        }
    }

    private fun bojaTeme(attr: Int): Int {
        val v = android.util.TypedValue()
        theme.resolveAttribute(attr, v, true)
        return v.data
    }

    private fun okvir() = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setStroke(dp(1), bojaTeme(com.google.android.material.R.attr.colorOutline))
    }

    private fun compactKey(): ViewGroup {
        geminiKeyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val (layout, edit) = field(this, "", cfg.polishApiKey) { cfg.polishApiKey = it }
        layout.isHintEnabled = false
        edit.contentDescription = "Gemini API key"
        // Polje kljuca je uokvireno, kao izbor servisa iznad njega.
        layout.boxBackgroundMode = com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE
        layout.boxStrokeWidth = dp(1)
        layout.boxStrokeWidthFocused = dp(2)
        layout.setBoxStrokeColorStateList(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(
                bojaTeme(androidx.appcompat.R.attr.colorPrimary),
                bojaTeme(com.google.android.material.R.attr.colorOutline),
            ),
        ))
        val r = dp(14).toFloat()
        layout.setBoxCornerRadii(r, r, r, r)
        geminiKeyRow.setPadding(0, dp(8), 0, 0)
        geminiKeyRow.gravity = Gravity.CENTER_VERTICAL
        edit.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        edit.setOnFocusChangeListener { _, focused -> if (!focused) checkGeminiKey() }
        geminiKeyRow.addView(layout, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        geminiCheck = button(this, "✓") { checkGeminiKey() }
        geminiCheck.contentDescription = "Check Gemini key"
        geminiKeyRow.addView(geminiCheck, LinearLayout.LayoutParams(dp(56), dp(56)).apply {
            marginStart = dp(8)
        })
        geminiKeyRow.visibility = if (GeminiStt.enabled(cfg)) View.VISIBLE else View.GONE
        checkGeminiKey()
        return geminiKeyRow
    }

    /** Polje za Soniox ključ; vidi se samo kad je Soniox izabran. */
    private fun compactSonioxKey(): ViewGroup {
        sonioxKeyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val (layout, edit) = field(this, "Soniox API key", cfg.sonioxApiKey) { cfg.sonioxApiKey = it }
        edit.contentDescription = "Soniox API key"
        layout.boxBackgroundMode = com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE
        val r = dp(14).toFloat()
        layout.setBoxCornerRadii(r, r, r, r)
        edit.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        sonioxKeyRow.setPadding(0, dp(8), 0, 0)
        sonioxKeyRow.addView(layout, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sonioxKeyRow.visibility = if (cfg.transcriptionProvider == "soniox") View.VISIBLE else View.GONE
        return sonioxKeyRow
    }

    private lateinit var kompresijaSwitch: com.google.android.material.materialswitch.MaterialSwitch
    private lateinit var kompresijaOpis: TextView

    /** Prekidac i razlog kad uz izabrani servis nema dejstva. */
    private fun kompresija(): ViewGroup {
        kompresijaSwitch = switch(this, "Compress audio", cfg.compressAudio) { cfg.compressAudio = it }
        kompresijaOpis = body(this, "")
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(kompresijaSwitch)
            addView(kompresijaOpis)
            osveziKompresiju()
        }
    }

    private fun osveziKompresiju() {
        if (!::kompresijaOpis.isInitialized) return
        val napomena = cfg.kompresijaNapomena()
        kompresijaSwitch.isEnabled = napomena == null
        kompresijaOpis.text = napomena.orEmpty()
        kompresijaOpis.visibility = if (napomena == null) View.GONE else View.VISIBLE
    }

    private fun checkGeminiKey() {
        if (!::geminiCheck.isInitialized) return
        val key = cfg.polishApiKey
        val generation = ++keyCheckGeneration
        geminiCheck.text = "…"
        Thread {
            val ok = runCatching { Polish.testKey(Config(this)) }.isSuccess
            runOnUiThread {
                if (isDestroyed || generation != keyCheckGeneration || key != cfg.polishApiKey) return@runOnUiThread
                geminiCheck.text = if (ok) "✓" else "×"
                geminiCheck.setTextColor(if (ok) ZELENA else 0xFFB3261E.toInt())
                geminiCheck.contentDescription = if (ok) "Gemini key works" else "Gemini key check failed"
            }
        }.start()
    }

    /** `tiho` je provera pri pokretanju: ne otvara prozore i ne javlja gresku. */
    private fun proveriAzuriranje(tiho: Boolean) {
        if (proveraUToku) return
        proveraUToku = true
        if (!tiho) prikaziStanje("Checking\u2026", null)
        Thread {
            val ishod = runCatching { Azuriranje.poslednje() }
            runOnUiThread {
                proveraUToku = false
                if (isDestroyed) return@runOnUiThread
                val trenutna = versionName()
                ishod.onSuccess { izdanje ->
                    if (Azuriranje.novije(trenutna, izdanje.oznaka)) {
                        prikaziStanje(
                            "Update ${izdanje.oznaka} available, tap to install",
                            izdanje,
                        )
                    } else {
                        prikaziStanje("Up to date", null)
                    }
                }.onFailure { greska ->
                    prikaziStanje(
                        "Check failed: ${greska.message ?: "unknown error"}",
                        null,
                    )
                }
            }
        }.start()
    }

    private fun preuzmiIzdanje(izdanje: Azuriranje.Izdanje) {
        if (!Azuriranje.smeDaInstalira(this) || downloadRunning) return
        downloadRunning = true
        Thread {
            val result = runCatching { Azuriranje.preuzmi(applicationContext, izdanje.adresaApk) {} }
            runOnUiThread {
                downloadRunning = false
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { pendingApk = it; maybeAutoUpdate() }
                    .onFailure { prikaziStanje("Download failed, tap to retry", izdanje) }
            }
        }.start()
    }

    /**
     * Istorija je obican spisak sa linijama izmedju
     * redova, bez zaobljenih dugmadi. Vidi se pet diktata, a ostali (do 100) se
     * skroluju unutar spiska; na kraju spiska potez nastavlja stranicu.
     */
    private fun istorija(): ViewGroup {
        historyRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        showHistory()
        return SpisakIstorije(this, historyRows).also { spisak = it }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                // Levo ponistava razmak stranice, jer ga red vec ima. Desno ostaje
                // u koloni: traka skrola se u razmaku stranice ne bi videla.
                marginStart = -dp(16)
                topMargin = dp(16)
            }
        }
    }

    private fun linija() = View(this).apply {
        setBackgroundColor(bojaTeme(com.google.android.material.R.attr.colorOutlineVariant))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun showHistory() {
        if (!::historyRows.isInitialized) return
        historyRows.removeAllViews()
        val items = cfg.history()
        // Nov diktat je na vrhu, pa se spisak vraca na njega.
        if (items != prikazanaIstorija) spisak?.scrollTo(0, 0)
        prikazanaIstorija = items
        if (items.isEmpty()) {
            historyRows.addView(body(this, "No dictation yet.").apply {
                setPadding(dp(16), dp(12), dp(16), dp(12))
            })
            return
        }
        val talas = android.util.TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }.resourceId
        historyRows.addView(linija())
        items.forEachIndexed { index, text ->
            val item = TextView(this).apply {
                this.text = (index + 1).toString() + ". " +
                    text.replace(Regex("\\s+"), " ").trim()
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(52)
                setPadding(dp(16), 0, dp(16), 0)
                setBackgroundResource(talas)
                isClickable = true
                setOnClickListener { copyHistory(text) }
            }
            historyRows.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
            historyRows.addView(linija())
        }
    }

    private fun copyHistory(text: String) {
        // Razmak na kraju, kao posle diktata: sledeca rec se inace zalepi za
        // nalepljen tekst. Isto radi i Mac.
        getSystemService(ClipboardManager::class.java).setPrimaryClip(
            ClipData.newPlainText("Diktat", text.trimEnd() + " ")
        )
        Toast.makeText(this, "Copied.", Toast.LENGTH_SHORT).show()
    }

    private fun dozvole(): ViewGroup {
        val (card, box) = card(this, "Permissions")
        box.addView(
            body(
                this,
                "A check mark means the item is allowed. The button still works " +
                    "if you want to change something.",
            )
        )
        dozvoleRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(dozvoleRows)
        box.addView(
            body(
                this,
                "Without Accessibility, dictation still works, but the text is only saved in history. " +
                    "Instead of the side button, you can choose Diktat as " +
                    "Voice input; the keyboard microphone then works the same way.",
            )
        )
        return card
    }

    private fun glasovniUnos(): ViewGroup {
        val (card, box) = card(this, "Voice input")
        box.addView(
            body(this, "Choose the service that turns speech into text. Recording " +
                "settings depend on the selected service.")
        )

        val googleRecording = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(switch(this@MainActivity, "Google continuous recording", cfg.continuous) {
                cfg.continuous = it
            })
            addView(
                body(
                    this@MainActivity,
                    "Splits at pauses and sends parts while you speak. Off: " +
                        "one recording up to 30 seconds.",
                )
            )
        }
        val openAiRecording = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                switch(
                    this@MainActivity,
                    "OpenAI long dictation (up to 60 min)",
                    cfg.openAiLongRecording,
                ) { cfg.openAiLongRecording = it },
            )
            addView(
                body(
                    this@MainActivity,
                    "Sends the finished recording after Stop. Off: one recording " +
                        "up to 30 seconds.",
                )
            )
            addView(body(this@MainActivity, "OpenAI output script"))
            addView(
                choice(
                    this@MainActivity,
                    listOf(
                        "auto" to "Auto",
                        "cyrillic" to "Cyrillic",
                        "latin" to "Latin",
                    ),
                    cfg.openAiOutputScript,
                ) { cfg.openAiOutputScript = it },
            )
        }
        val geminiRecording = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(switch(
                this@MainActivity,
                "Show live transcript while recording",
                cfg.geminiLivePreview,
            ) { cfg.geminiLivePreview = it })
        }
        val showProviderOptions: (String) -> Unit = { provider ->
            val isGemini = GeminiStt.isGeminiProvider(provider)
            googleRecording.visibility =
                if (provider == "google" || isGemini) View.VISIBLE else View.GONE
            openAiRecording.visibility = if (provider == "openai") View.VISIBLE else View.GONE
            geminiRecording.visibility = if (isGemini) View.VISIBLE else View.GONE
        }

        box.addView(body(this, "Transcription service"))
        box.addView(
            choice(
                this,
                listOf(
                    "google" to "Google Speech-to-Text",
                    "openai" to "OpenAI GPT Transcribe",
                    "gemini_live" to "Gemini Transcribe Live 1",
                ),
                cfg.transcriptionProvider,
            ) { provider ->
                cfg.transcriptionProvider = provider
                showProviderOptions(provider)
            },
        )
        box.addView(
            body(
                this,
                "Google uses the existing Web Speech stream. OpenAI sends the finished " +
                    "recording to the Audio Transcriptions API and uses gpt-transcribe; " +
                    "it does not transcribe in real time. Gemini Transcribe Live " +
                    "sends audio WHILE you speak, so there is no wait after Stop. It needs " +
                    "a steady connection and uses about 2.5 MB per minute. It uses the same " +
                    "Gemini key as AI cleanup.",
            )
        )
        box.addView(googleRecording)
        box.addView(geminiRecording)
        box.addView(openAiRecording)
        showProviderOptions(cfg.transcriptionProvider)

        box.addView(switch(this, "Mute sound while recording", cfg.utisajZvuk) {
            cfg.utisajZvuk = it
        })
        box.addView(switch(this, "Pause music and video while recording", cfg.pauzirajPlejer) {
            cfg.pauzirajPlejer = it
        })
        box.addView(
            body(this, "After recording, sound returns and music resumes where it stopped.")
        )

        return card
    }

    private fun ispravkaTeksta(): ViewGroup {
        val (card, box) = card(this, "AI text cleanup")
        box.addView(
            body(
                this,
                "Choose the model that cleans up the transcript. This is separate " +
                    "from the service that transcribes speech.",
            )
        )

        box.addView(body(this, "Text cleanup model"))
        box.addView(
            choice(
                this,
                listOf(
                    "gemini" to "Gemini",
                    "groq" to "Groq GPT-OSS 120B",
                ),
                cfg.textModel,
            ) { cfg.textModel = it },
        )
        box.addView(
            body(
                this,
                "This applies to commas, paragraphs, bullets, cleanup " +
                    "and repetitions. It does not change the transcription model.",
            )
        )
        box.addView(switch(this, "Clean up text (periods and capitals)", cfg.polishTidy) {
            cfg.textStyle = if (it) "written" else "spoken"
        })

        box.addView(switch(this, "Add commas only", cfg.polishCommas) {
            cfg.polishCommas = it
        })

        box.addView(switch(this, "Summarize as bullets", cfg.polishBullets) {
            cfg.polishBullets = it
        })

        box.addView(switch(this, "Split into paragraphs", cfg.polishParagraphs) {
            cfg.polishParagraphs = it
        })

        box.addView(switch(this, "Remove repetitions", cfg.polishDedupe) {
            cfg.polishDedupe = it
        })

        polishLine = body(this, "")
        box.addView(polishLine)
        return card
    }

    private fun apiKeys(): ViewGroup {
        val (card, box) = card(this, "API keys")
        box.addView(
            body(
                this,
                "Each service has its own field. Keys are stored locally " +
                    "in the app and used only when the matching option is on.",
            )
        )
        val (gemini, _) = field(this, "Gemini API key", cfg.polishApiKey) {
            cfg.polishApiKey = it
        }
        box.addView(gemini)
        box.addView(body(this, "Gemini text cleanup."))

        val (groq, _) = field(this, "Groq API key", cfg.groqApiKey) {
            cfg.groqApiKey = it
        }
        box.addView(groq)
        box.addView(body(this, "Groq GPT-OSS text cleanup."))
        val (openAi, _) = field(this, "OpenAI API key", cfg.openAiApiKey) {
            cfg.openAiApiKey = it
        }
        box.addView(openAi)
        box.addView(body(this, "OpenAI GPT Transcribe; used only when OpenAI is selected."))
        box.addView(button(this, "Check all API keys") {
            Toast.makeText(this, "Checking keys.", Toast.LENGTH_SHORT).show()
            Thread {
                val check = Config(this)
                val results = listOf(
                    "Gemini" to runCatching { Polish.testKey(check) },
                    "Groq" to runCatching { Groq.testKey(check) },
                    "OpenAI" to runCatching { OpenAiTranscription.testKey(check) },
                ).joinToString("\n") { (name, result) ->
                    result.fold(
                        onSuccess = { "✓ $it" },
                        onFailure = { "✗ $name: ${it.message ?: "check failed"}" },
                    )
                }
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("API key check")
                        .setMessage(results + "\n\nThe check sends no audio and uses no transcription minutes.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }.start()
        })
        return card
    }

    /** Koji izbor odgovara podesavanjima; „bez" pobedjuje „zareze". */
    private fun interpunkcija() = when {
        cfg.stripPunctuation -> "bez"
        cfg.samoZarezi -> "zarezi"
        else -> "sva"
    }

    private fun tekst(): ViewGroup {
        // Ovo radi nas kod, bez modela i bez kljuca — zato je odvojeno od AI
        // kartice i radi i kad je AI iskljucen.
        val (card, box) = card(this, "Text")

        // `isChecked` iz koda okida istog slusaoca kao i prst, pa bi bez ove
        // zastavice sinhronizacija prepisivala podesavanja koja upravo cita.
        var sinhronizujem = false
        lateinit var swPravilno: com.google.android.material.materialswitch.MaterialSwitch
        lateinit var swMala: com.google.android.material.materialswitch.MaterialSwitch
        lateinit var izborInterpunkcije: com.google.android.material.button.MaterialButtonToggleGroup
        lateinit var swKvacice: com.google.android.material.materialswitch.MaterialSwitch
        lateinit var swSkracenice: com.google.android.material.materialswitch.MaterialSwitch

        // Kvacica na „Pravilno" se IZVODI iz prekidaca ispod, ne pamti se zasebno:
        // inace bi rucno gasenje jednog od njih ostavilo nad-prekidac da laze.
        fun osvezi() {
            sinhronizujem = true
            swPravilno.isChecked = cfg.pravilno
            swMala.isChecked = cfg.lowercase
            val izabrano = INTERPUNKCIJA.indexOfFirst { it.first == interpunkcija() }
            izborInterpunkcije.check(izborInterpunkcije.getChildAt(izabrano).id)
            swKvacice.isChecked = cfg.asciiDiacritics
            swSkracenice.isChecked = cfg.abbreviations
            sinhronizujem = false
        }

        // Nad-prekidac iznad cetiri. Nije peto podesavanje nego precica: cetiri
        // klika za prelazak izmedju „kako sam izgovorio" i „pravopisno" su
        // cetiri prilike da se jedan zaboravi, pa tekst izadje na pola puta.
        swPravilno = switch(this, "Standard spelling (turns off everything below)", cfg.pravilno) {
            if (!sinhronizujem) {
                cfg.pravilno = it
                osvezi()
            }
        }
        box.addView(swPravilno)
        box.addView(
            body(
                this,
                "Same as the button next to the timer while recording. Turning it off restores " +
                    "what was on before, not the defaults.",
            )
        )

        swMala = switch(this, "Lowercase", cfg.lowercase) {
            if (!sinhronizujem) { cfg.lowercase = it; osvezi() }
        }
        box.addView(swMala)
        box.addView(body(this, "Punctuation"))
        izborInterpunkcije = choice(this, INTERPUNKCIJA, interpunkcija()) { izbor ->
            if (!sinhronizujem) {
                cfg.stripPunctuation = izbor == "bez"
                cfg.samoZarezi = izbor == "zarezi"
                osvezi()
            }
        }
        box.addView(izborInterpunkcije)
        box.addView(
            body(
                this,
                "Commas and ?: periods become commas; only commas and question marks stay. " +
                    "None: numbers like 3,5 and 10:30 stay intact.",
            )
        )
        swKvacice = switch(this, "Remove diacritics", cfg.asciiDiacritics) {
            if (!sinhronizujem) { cfg.asciiDiacritics = it; osvezi() }
        }
        box.addView(swKvacice)
        swSkracenice = switch(this, "Abbreviate common phrases", cfg.abbreviations) {
            if (!sinhronizujem) { cfg.abbreviations = it; osvezi() }
        }
        box.addView(swSkracenice)
        box.addView(
            body(
                this,
                "Numbers written as words stay as transcribed. " +
                    "Common phrases are built in and read-only on the phone.",
            )
        )
        box.addView(body(this, "Built-in common phrases:"))
        val pravila = body(this, cfg.abbreviationRules).apply {
            setTextIsSelectable(true)
            setTypeface(android.graphics.Typeface.MONOSPACE)
        }
        box.addView(pravila)
        return card
    }

    private fun potrosnja(): ViewGroup {
        val (card, box) = card(this, "Data usage")
        trafficLine = body(this, "")
        box.addView(trafficLine)
        box.addView(
            body(this, "If compression fails, audio is sent uncompressed. Needs Android 10 or newer.")
        )
        box.addView(button(this, "Reset counter") {
            cfg.resetTraffic()
            })
        return card
    }

    private fun proba(): ViewGroup {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val (layout, edit) = field(this, "", lines = 4)
        layout.isHintEnabled = false
        edit.contentDescription = "Dictation text"
        box.addView(layout)
        dictationStart = button(this, "Record") {
            edit.requestFocus()
            dictationCommand(if (DictationService.isRecording) DictationService.ACTION_STOP else DictationService.ACTION_START)
        }
        box.addView(dictationStart)
        return box
    }

    // ------------------------------------------------------------ podaci

    private fun showTraffic() {
        val sent = cfg.bytesSent
        val received = cfg.bytesReceived
        val count = cfg.dictationCount
        trafficLine.text = if (count == 0 && cfg.recordedSeconds == 0L) {
            "No dictation sent yet."
        } else {
            val prosek = if (count > 0) human((sent + received) / count) else "—"
            // Zagrade nisu ukras: bez njih `.format` hvata samo POSLEDNJI niz u
            // sabiranju, pa je prvi red ostajao sa sirovim „%d" na ekranu, a
            // drugi je punio pogrešnim vrednostima.
            ("%s dictations\ntotal recorded: %s   (uploaded: %s)\n" +
                "↑ %s sent   ↓ %s received\naverage %s per dictation").format(
                    count, trajanje(cfg.recordedSeconds), trajanje(cfg.secondsSpoken),
                    human(sent), human(received),
                    prosek,
                )
        }
    }

    /** Sekunde u „2 h 15 min 30 s"; nule se ne ispisuju, kao i na Mac-u. */
    private fun trajanje(seconds: Long): String {
        val ukupno = maxOf(0L, seconds)
        val sati = ukupno / 3600
        val minuti = (ukupno % 3600) / 60
        val sekunde = ukupno % 60
        val delovi = mutableListOf<String>()
        if (sati > 0) delovi += "$sati h"
        if (minuti > 0) delovi += "$minuti min"
        if (sekunde > 0 || delovi.isEmpty()) delovi += "$sekunde s"
        return delovi.joinToString(" ")
    }

    private fun human(bytes: Long): String = when {
        bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun versionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        showPermissions()
    }

    private fun askForPermissions() {
        val missing = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) missing += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) missing += Manifest.permission.POST_NOTIFICATIONS
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    private fun openAny(vararg actions: String) {
        for (action in actions) {
            runCatching { startActivity(Intent(action)); return }
        }
        Toast.makeText(this, "Can't open that screen. Find it in system settings.", Toast.LENGTH_LONG)
            .show()
    }
}
