package studio.room211.diktat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Snimanje pokrenuto bocnim tasterom.
 *
 * Prozorcic sa tajmerom je FLAG_NOT_FOCUSABLE — polje u koje tekst treba da
 * udje mora da zadrzi fokus, inace nema gde da se upise. Isti problem kao HUD
 * u macOS verziji.
 *
 * Bocni taster salje samo "pokreni", nema dogadjaj za pustanje, pa radi kao
 * prekidac: prvi pritisak pocinje, drugi zavrsava. Samo staje na maxSeconds.
 */
class DictationService : Service() {

    companion object {
        private const val SACUVANO = "Saved in history"
        private const val SACUVANO_MS = 1_500L
        /** Rezerva u memoriji: najvise 10 min zvuka (16 kHz, 16 bit). */
        /** Koliko veza sme da zavrsava posle Stop-a pre nego sto se prekine. */
        internal var krajRokMs = 30_000L
        private const val REZERVA_MAX_BAJTOVA = 16_000 * 2 * 600
        // Isti prag tisine kao rezerva.PRAG_TISINE na Macu.
        private const val PRAG_GLASA = 0.03
        const val ACTION_TOGGLE = "studio.room211.diktat.TOGGLE"
        const val ACTION_START = "studio.room211.diktat.START"
        const val ACTION_STOP = "studio.room211.diktat.STOP"
        /** Gasi sve bez pitanja: snimanje, obradu, traku i servis (1.100). */
        const val ACTION_RESET = "studio.room211.diktat.RESET"
        private const val CHANNEL = "diktat"
        private const val NOTIFICATION_ID = 1
        // OpenAI prima ceo uobičajeni diktat jednim pozivom. Tek veoma dug
        // snimak se deli na petominutne komade da WAV i radna memorija ostanu
        // bezbedno ispod granice od 25 MB.
        private const val OPENAI_CHUNK_SECONDS = 5 * 60.0

        @Volatile internal var pratiSlanje = false

        /** Upis za jedan diktat, sa istom obradom kao prikaz i istorija. */
        internal fun <T> upisZa(cfg: Config, uzivo: Boolean): UpisUzivo<T> {
            // Ostali servisi daju vec obradjen tekst; druga obrada bi ga menjala.
            if (!uzivo) return UpisUzivo(cfg.stopWhenSent)
            val skracenice = if (cfg.abbreviations) Abbreviations.parse(cfg.abbreviationRules).map { it.first } else emptyList()
            val fraze = (skracenice.filterNot { it.startsWith("~") } + TextPolish.KOMANDE)
                .map { f -> f.lowercase().split(Regex("\\s+")).map { it.filter(Char::isLetterOrDigit) } }
                .filter { it.size > 1 }
            return UpisUzivo(cfg.stopWhenSent, fraze) { TextPolish.glasovneKomande(GeminiStt.postProcess(it, cfg)) }
        }
        @Volatile internal var proveriSlanje: (() -> Unit)? = null
        /** Ceo prikazan prepis u ovom trenutku, za granicu kad se izabere drugo polje. */
        @Volatile internal var prepisSada: (() -> String)? = null

        @Volatile
        var isActive = false
            private set

        @Volatile
        var isRecording = false
            private set
    }

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    // Tajmer se pamti kao JEDAN objekat da bi mogao da se skine pojedinacno.
    // `::tick` bi svaki put napravio novi Runnable, pa `removeCallbacks` ne bi
    // imao sta da uhvati — otud je ranije stajalo removeCallbacksAndMessages.
    private val tickRunnable = Runnable { tick() }
    // Osigurac: ako obrada nikad ne javi da je gotova (nit umre, poziv visi
    // preko svog roka), pilula bi zauvek stajala i servis se ne bi ugasio.
    // Granica je iznad najdužeg transkripcionog poziva (OpenAI čeka do 180 s).
    private val watchdogRunnable = Runnable {
        if (!isRecording) {
            pending.set(0)
            toast("Processing timed out. Stopped.")
            finishSession()
        }
    }
    private var recorder: Recorder? = null
    private val zakljucavanje by lazy { Zakljucavanje.za(this) }
    private lateinit var pilula: Pilula
    private var startedAt = 0L
    private var busy = false
    private var nextTicket = 0
    private var expected = 0
    // Uz tekst i sesiju cuva se i "da li je ovo poslednji segment": zastavica
    // mora da vazi za segment koji IZLAZI iz reda, ne za onaj koji stigne.
    private val buffered = HashMap<Int, Triple<String, Int, Boolean>>()
    private val pending = java.util.concurrent.atomic.AtomicInteger(0)
    // Sve sto ceka kraj diktata drzi se PO SESIJI: nov diktat sme da pocne dok
    // se prethodni obradjuje, pa bi u zajednickoj kanti dva diktata zavrsila u
    // jednom pozivu i upisala se spojena.
    private var sessionSeq = 0
    private var session = 0
    /** Zvuk poslat u tekucoj sesiji; na kraju jedan red u dnevniku (1.118). */
    private var brojac = Potrosnja.Brojac(null, "-")
    private val formalParts = sortedMapOf<Int, MutableList<String>>()
    private val pendingBy = HashMap<Int, Int>()
    // OpenAI se ne poziva dok snimanje traje. U neprekidnom rezimu gotovi
    // segmenti idu na disk, pa telefon ne gomila sat vremena PCM-a u RAM-u;
    // svi se salju tek kad korisnik pritisne Stop.
    private val openAiParts = HashMap<Int, MutableList<java.io.File>>()
    @Volatile private var polishing = false
    // Kasnjenje prepisa za okvir: kad je poslednji glas cut i kad je stigao tekst.
    private val kasnjenje = Kasnjenje()
    // Po sesiji (1.119): posle Stop-a ista veza zavrsava u pozadini, a nov
    // diktat sme odmah da krene. Radna nit uzima svoje na pocetku.
    @Volatile private var prepis = LivePrenos()
    @Volatile private var liveVeza = LiveVeza()
    @Volatile private var sesijaZavrsena = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var otkazana = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var prijemZaustavljen = false
    private var poslednjeCuvanje = 0L
    private var ivicaPut: String? = null
    private var ivicaSnimac: Recorder? = null
    private var promovisan = false
    private val salvageRunnable = Runnable { prisilnoZavrsi() }

    private class Direktno(cfg: Config, uzivo: Boolean) {
        val stopNaSlanje = cfg.stopWhenSent
        val istorija = java.util.UUID.randomUUID().toString()
        val upis = upisZa<android.view.accessibility.AccessibilityNodeInfo>(cfg, uzivo)
        val radi = java.util.concurrent.atomic.AtomicBoolean(false)
        /** Uz servise uzivo sirov potvrdjen prepis, inace vec obradjen. */
        @Volatile var stabilno = ""
        /** Sirov prikaz uzivo, sa nepotvrdjenim repom. */
        @Volatile var sirovo = ""
        @Volatile var zaustavljeno = false
        /** Zavrsen slanjem poruke: ostatak tece u pozadini, bez prikaza. */
        @Volatile var poslato = false
        /** Ekran je dodirnut od pocetka diktata, pa polje vise nije samo zateceno. */
        @Volatile var dodirnuto = false
        @Volatile var odbijeno: String? = null
        @Volatile var ponovo = false
        fun prikazano() = if (sirovo.length >= stabilno.length) sirovo else stabilno
    }

    internal var otvoriPolje: (Long) -> InsertService.PoljeUzivo? = { InsertService.poljeUzivo(it) }

    internal var prednjaAplikacija: () -> String? = { InsertService.aplikacija() }

    internal var izabranoPolje: (android.view.accessibility.AccessibilityNodeInfo) ->
        IzborPolja.Izabrano<android.view.accessibility.AccessibilityNodeInfo>? = { InsertService.izabrano(it) }

    private val nitUpisa = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var direktni: Direktno? = null
    private val direktneSesije = mutableMapOf<Int, Direktno>()
    private var poslato = false
    /** Diktat zavrsen slanjem dovrsava se u pozadini i ne sprecava nov. */
    private var uPozadini = false
    private var zakljucano = false
    @Volatile private var lokalnaPauza = false
    private var istekTisine = false

    private fun proveriPolje(d: Direktno) {
        if (d.zaustavljeno) return
        if (!d.radi.compareAndSet(false, true)) {
            d.ponovo = true          // klik ili fokus usred provere ne sme da se izgubi
            return
        }
        d.ponovo = false
        val generacija = InsertService.generacija()
        val stabilno = d.stabilno
        nitUpisa.execute {
            // Aplikacija se cita pre polja: ako se bas tad promeni, polje vec nosi drugi paket.
            val aplikacija = prednjaAplikacija()
            val polje = otvoriPolje(generacija)
            val izabrano = polje?.let { izabranoPolje(it.identitet) }
            val ranije = d.upis.razlog
            val izbora = d.upis.izbora
            val stanje = try {
                d.upis.obradi(polje?.identitet, stabilno, polje?.sadrzaj, polje?.prazno == true,
                    android.os.SystemClock.elapsedRealtime(), klik = polje?.klik == true,
                    selekcija = polje?.selekcija == true, aplikacija = aplikacija,
                    paket = polje?.identitet?.packageName?.toString(), izbor = izabrano?.id ?: 0,
                    doDodira = izabrano?.doDodira.orEmpty(), bezDodira = !d.dodirnuto) { tekst ->
                    polje?.upisi?.invoke(tekst) { !d.zaustavljeno && isRecording && direktni === d } == true
                }
            } finally {
                d.radi.set(false)
            }
            zapisiZastoj(d, ranije, izbora)
            zapisiOdbijeno(d, polje?.identitet, izabrano != null)
            // Slanje se potvrdjuje cim prodje rok, ne tek na sledecem otkucaju.
            if (polje != null) d.upis.doPotvrde(android.os.SystemClock.elapsedRealtime())?.let { ms ->
                handler.postDelayed({ proveriPolje(d) }, ms + 5)
            }
            if (d.ponovo) handler.post { proveriPolje(d) }
            handler.post {
                if (direktni !== d || d.zaustavljeno || !isRecording) return@post
                if (stanje == UpisUzivo.Stanje.POSLATO && generacija == InsertService.generacija()) {
                    poslato = true
                    d.poslato = true
                    uPozadini = true
                    pilula.sakrij()
                    Potrosnja.upisi("upis stop=poslato")
                    stopRecording()
                    return@post
                }
                if (lokalnaPauza) return@post
                if (stanje == UpisUzivo.Stanje.VAN) {
                    pilula.oznaka()
                    return@post
                }
                val ceo = TextPolish.glasovneKomande(prepis.vidjeno())
                val rep = if (stanje == UpisUzivo.Stanje.POLJE) d.upis.rep(d.sirovo.ifBlank { ceo }) else null
                pilula.pregled(rep ?: ceo, uPolju = rep != null)
            }
        }
    }

    /** Zasto je upis stao i kad je nastavljen; bez teksta i bez imena aplikacije. */
    private fun zapisiZastoj(d: Direktno, ranije: String?, izbora: Int) {
        val sada = d.upis.razlog
        if (d.upis.izbora != izbora) {
            d.odbijeno = null
            Potrosnja.upisi("upis cilj=dodir broj=${d.upis.izbora}")
        }
        if (sada != ranije) Potrosnja.upisi(if (sada == null) "upis nastavak=$ranije" else "upis zastoj=$sada")
    }

    private fun zapisiOdbijeno(d: Direktno, polje: android.view.accessibility.AccessibilityNodeInfo?, izabrano: Boolean) {
        val razlog = InsertService.odbijeno() ?: return
        if (izabrano || d.upis.jeCilj(polje) || (polje == null && razlog != "zabranjeno") || razlog == d.odbijeno) return
        d.odbijeno = razlog
        Potrosnja.upisi("upis odbijeno=$razlog")
    }

    private fun stopDirektno(d: Direktno, ceo: String) {
        val generacija = InsertService.generacija()
        val sirovo = d.sirovo.ifBlank { ceo }
        val sme = !poslato && !zakljucano && !istekTisine && !Zakljucavanje.zakljucan(this)
        upisiUToku.incrementAndGet()
        nitUpisa.execute {
            val aplikacija = if (sme) prednjaAplikacija() else null
            val polje = if (sme && ceo.isNotBlank()) otvoriPolje(generacija) else null
            val izabrano = polje?.let { izabranoPolje(it.identitet) }
            val ranije = d.upis.razlog
            val izbora = d.upis.izbora
            val stanje = d.upis.obradi(polje?.identitet, sirovo, polje?.sadrzaj, polje?.prazno == true,
                android.os.SystemClock.elapsedRealtime(), klik = polje?.klik == true, kraj = true,
                aplikacija = aplikacija, paket = polje?.identitet?.packageName?.toString(),
                izbor = izabrano?.id ?: 0, doDodira = izabrano?.doDodira.orEmpty(), bezDodira = !d.dodirnuto) { tekst ->
                polje?.upisi?.invoke(tekst) { direktni === d } == true
            }
            zapisiZastoj(d, ranije, izbora)
            handler.post {
                if (direktni === d) {
                    cfg.nedovrseniPrepis = ""
                    if (!d.poslato && stanje.nijeUPolju && ceo.isNotBlank()) pilula.poruka(SACUVANO)
                }
                val odlozi = !d.poslato && stanje.nijeUPolju && ceo.isNotBlank()
                val kraj = Runnable { upisiUToku.decrementAndGet(); finishSession() }
                if (odlozi) handler.postDelayed(kraj, SACUVANO_MS) else kraj.run()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isActive = true
        cfg = Config(this)
        pilula = Pilula(this, cfg, ::limitSeconds) { zaustaviIliPrekini() }
        // Isto pravilo kao na Macu (Kasnjenje.kt): zuto samo kad izgovoren
        // zvuk ceka prepis, ne kad korisnik cuti. Google salje tek posle
        // pauze i ne puni Kasnjenje, pa okvir ne pozuti.
        // Osigurac (1.100): traka bez snimanja i bez obrade posle 3 s sama nestaje.
        pilula.jeAktivno = { isRecording || zavrsavaSe() }
        pilula.naDodir = {
            direktni?.takeIf { isRecording && !it.zaustavljeno }?.let {
                it.dodirnuto = true
                InsertService.dodir(it.prikazano())
            }
        }
        pilula.posleSirocenja = { if (!isRecording) ugasiSve() }
        pilula.proveraKasnjenja = { !lokalnaPauza &&
            kasnjenje.kasni(android.os.SystemClock.elapsedRealtime())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val put = intent?.getStringExtra(IvicaStart.PUT)
        try {
            if (!promovisan) {
                startForeground(NOTIFICATION_ID, buildNotification())
                promovisan = true
            }
        } catch (e: RuntimeException) {
            if (put == null) throw e
            stopSelf()
            IvicaStart.odbijen(this, put, e)
            return START_NOT_STICKY
        }
        // 1.100: dok se prethodni diktat jos zavrsava (Soniox/Gemini cekaju
        // kraj, upis trazi polje, „Saved in history”), drugi pritisak je ranije
        // pokretao NOVO snimanje preko starog. Traka je ostajala sa starim
        // tekstom, a svaki sledeci pritisak je opet palio i gasio, pa se
        // diktat „nije gasio”. Sada drugi pritisak zavrsava odmah.
        val radnja = Pokretanje.radnja(intent?.action, isRecording,
            zavrsavaSe() && !uPozadini, Pokretanje.sme(this))
        if (intent?.getBooleanExtra(Pokretanje.ASISTENT, false) == true) runCatching {
            Potrosnja.pripremi(this)
            Potrosnja.upisi("asistent radnja=$radnja snima=$isRecording zavrsava=${zavrsavaSe()}")
        }
        when (radnja) {
            Pokretanje.Radnja.POKRENI -> startRecording(put)
            Pokretanje.Radnja.ZAUSTAVI -> stopRecording()
            Pokretanje.Radnja.ZAVRSI_ODMAH -> zavrsiOdmah()
            Pokretanje.Radnja.UGASI -> ugasiSve()
            // Telefon je zakljucan izmedju pritiska i ovog trenutka (1.113).
            // `onCreate` je vec pozvao startForeground, pa je gasenje bezbedno.
            Pokretanje.Radnja.ODBIJ -> stopSelf()
            Pokretanje.Radnja.NISTA -> {}
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------

    private fun startRecording(put: String?) {
        ivicaPut = put
        cfg = Config(this)
        if (cfg.transcriptionProvider == "openai" && cfg.openAiApiKey.isBlank()) {
            toast("OpenAI API key is missing. Add it in the app.")
            stopSelf()
            return
        }
        if (SonioxStt.enabled(cfg) && cfg.sonioxApiKey.isBlank()) {
            toast("Soniox API key is missing. Add it in the app.")
            stopSelf()
            return
        }
        if (GeminiStt.enabled(cfg) && cfg.polishApiKey.isBlank()) {
            toast("Gemini API key is missing. Add it in the app.")
            stopSelf()
            return
        }
        // Od 1.99 diktat krece uvek, i bez polja za unos: na kraju tekst ide u
        // polje ako ga ima, a uvek i u istoriju (bez polja poruka „Saved in history”).
        prepis = LivePrenos()
        sesijaZavrsena = java.util.concurrent.atomic.AtomicBoolean(false)
        otkazana = java.util.concurrent.atomic.AtomicBoolean(false)
        prijemZaustavljen = false
        liveVeza = LiveVeza()
        poslednjeCuvanje = 0L
        cfg.nedovrseniPrepis = ""
        handler.removeCallbacks(salvageRunnable)
        if (pending.get() == 0) {
            buffered.clear()
            expected = nextTicket
        }
        try {
            val novi = Recorder(cfg.sampleRate, Tisina.za(this, cfg))
            recorder = novi
            val odbijeno = put?.let { izvor ->
                { kod: Int -> handler.post {
                    if (recorder === novi && isRecording) {
                        isRecording = false
                        prijemZaustavljen = true
                        Ivica.osvezi()
                        IvicaStart.zapis(this, "citanje_odbijeno", kod.toString())
                        stopSelf()
                        IvicaStart.odbijen(this, izvor, IllegalStateException())
                    }
                }; Unit }
            }
            novi.start(odbijeno)
            ivicaSnimac = if (put != null) novi else null
        } catch (exc: RuntimeException) {
            recorder?.pustiMikrofon()
            recorder = null
            stopSelf()
            if (put != null) IvicaStart.odbijen(this, put, exc)
            else toast("Microphone: ${exc.message}")
            return
        }
        isRecording = true
        Ivica.osvezi()
        if (put != null) IvicaStart.zapis(this, "mikrofon_pokrenut", put)
        session = ++sessionSeq
        poslato = false
        uPozadini = false
        zakljucano = false
        lokalnaPauza = false
        istekTisine = false
        direktni = if (cfg.typeWhileSpeaking) Direktno(cfg, uzivo()) else null
        direktni?.let { direktneSesije[session] = it }
        InsertService.noviDiktat()
        prepisSada = direktni?.let { d -> d::prikazano }
        pratiSlanje = direktni?.stopNaSlanje == true
        proveriSlanje = direktni?.let { d -> { proveriPolje(d) } }
        val b = Potrosnja.Brojac(session, Potrosnja.servis(cfg), rate = cfg.sampleRate)
        brojac = b
        startedAt = System.currentTimeMillis()
        kasnjenje.reset()
        pilula.prikazi()
        zakljucavanje.prati { zaustaviZbogZakljucavanja() }
        tick()
        if (cfg.longRecording) {
            val petlja = if (uzivo()) ::geminiLiveLoop else ::segmentLoop
            thread {
                try {
                    Potrosnja.uz(b) { petlja(b) }
                } finally {
                    b.zavrsi()
                }
            }
        }
    }

    private fun zaustaviIliPrekini() {
        if (isRecording) {
            stopRecording()
            return
        }
        if (uzivo() && (busy || prepis.vidjeno().isNotEmpty())) prisilnoZavrsi()
    }

    /**
     * Zakljucavanje ili ugasen ekran = Stop, i tokom obnove veze
     * (1.111). Nista se samo ne nastavlja posle otkljucavanja.
     */
    private fun zaustaviZbogZakljucavanja() {
        if (!isRecording) return
        Zakljucavanje.budanZaPrepis(this)
        zakljucano = true
        stopRecording()
    }

    /** Servisi koji šalju zvuk dok snimanje traje (Gemini Live, Soniox). */
    private fun uzivo() = GeminiStt.enabled(cfg) || SonioxStt.enabled(cfg)

    private fun stopRecording() {
        if (!isRecording) return
        // Zastavica pre skidanja tajmera: `tick` koji je vec u toku ne sme
        // ponovo da zakaze brojanje.
        direktni?.zaustavljeno = true
        pratiSlanje = false
        proveriSlanje = null
        prepisSada = null
        prijemZaustavljen = true
        isRecording = false
        Ivica.osvezi()
        zakljucavanje.pusti()
        // Skida se SAMO tajmer. Ranije je ovde stajalo removeCallbacksAndMessages(null),
        // sto je brisalo i `deliver` poruke koje su radne niti vec postavile u red:
        // prepoznat segment bi nestao, `expected` bi zauvek stao, `pending` nikad
        // ne bi pao na nulu — pa bi pilula ostala narandzasta sa poslednjom cifrom
        // i servis se ne bi ugasio dok ga korisnik rucno ne prekine.
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(watchdogRunnable, 240_000)
        busy = true
        pilula.osvezi(elapsed(), busy = true, polishing = polishing)
        zapamtiOdmah()

        if (cfg.longRecording && uzivo()) {
            // 1.101: Stop je kraj. U polje odmah ide tekst koji je u tom trenutku
            // na traci. Ista veza u pozadini posalje jos nekoliko poslednjih
            // komada i zavrsi (1.119); sto stigne posle Stop-a ide samo u
            // istoriju, kao na Macu. Do 1.118 se veza ovde sekla, a petlja je to
            // citala kao pad mreze i slala ceo zvuk jos jednom.
            zavrsiSaPrikazom(javi = false)
            return
        }
        direktni?.let { d ->
            val clean = TextPolish.glasovneKomande(prepis.vidjeno())
            cfg.historySesije(d.istorija, clean)
            stopDirektno(d, clean)
        }
        if (cfg.longRecording) {
            // Petlja sama pokupi ostatak iz reda i posalje rep; ovde se samo
            // trazi kraj, da se poslednji komadi ne izgube.
            if (poslato) runCatching { recorder?.pustiMikrofon() } else recorder?.requestStop()
            return
        }

        val pcm = recorder?.stop() ?: ByteArray(0)
        recorder = null
        cfg.addRecordedSeconds(pcm.size / 2.0 / cfg.sampleRate)
        // Kroz `ship` zbog tiketa: raniji diktat u istom servisu je vec pomerio
        // `expected`, pa bi tvrdo zakucana nula zauvek cekala svoj red — pilula
        // bi ostala sa poslednjom cifrom dok se servis rucno ne prekine.
        brojac.snimljeno(pcm.size)
        ship(pcm, last = true, b = brojac)
        brojac.zavrsi()
    }

    /**
     * Neprekidni režim: Google seče na pauzama i šalje delove tokom snimanja.
     * OpenAI ignoriše pauze i čuva veće komade koje šalje tek posle Stop-a.
     * Segment se pušta iz memorije čim ode na mrežu ili u privremeni fajl.
     */
    private fun segmentLoop(b: Potrosnja.Brojac) {
        val rec = recorder ?: return
        // Posle Send-a nov diktat sme da krene pre nego sto se rep posalje (1.133).
        val mojaSesija = session
        val openAi = cfg.transcriptionProvider == "openai"
        val detector = PauseDetector(pauseSeconds = cfg.pauseSeconds)
        val cutAfter = cfg.segmentAfterSeconds.toDouble()
        val hardCut = if (openAi) OPENAI_CHUNK_SECONDS else cfg.maxRequestSeconds.toDouble()
        var frames = java.io.ByteArrayOutputStream()
        var seconds = 0.0
        var bytesInSegment = 0
        var totalBytes = 0L

        while (true) {
            val chunk = rec.nextChunk() ?: break
            if (chunk.isEmpty()) continue
            frames.write(chunk)
            totalBytes += chunk.size
            b.snimljeno(chunk.size)
            bytesInSegment += chunk.size
            val step = chunk.size / 2.0 / cfg.sampleRate
            seconds += step
            // Google-ov endpoint traži kratke delove, pa koristi pauze. OpenAI
            // dobija ceo uobičajeni diktat u jednom zahtevu: ranije je svaka
            // pauza pravila novi API poziv i posle Stop-a nepotrebno množila
            // vreme čekanja.
            val paused = !openAi && detector.feed(peakLevel(chunk), step)
            // Google ima tvrdu granicu od oko 30 s; OpenAI se deli tek na pet
            // minuta zbog veličine fajla i potrošnje memorije.
            if (bytesInSegment > 0 &&
                ((!openAi && paused && seconds >= cutAfter) || seconds >= hardCut)
            ) {
                ship(frames.toByteArray(), last = false, b = b, mojaSesija = mojaSesija)
                frames = java.io.ByteArrayOutputStream()
                bytesInSegment = 0
                seconds = 0.0
                detector.reset()
            }
        }

        val rest = rec.stop()
        if (recorder === rec) recorder = null
        frames.write(rest)
        totalBytes += rest.size
        b.snimljeno(rest.size)
        cfg.addRecordedSeconds(totalBytes / 2.0 / cfg.sampleRate)
        ship(frames.toByteArray(), last = true, b = b, mojaSesija = mojaSesija)
    }

    /**
     * Gemini Live: zvuk ide na mrezu DOK snimanje traje.
     *
     * Izmereno na 64.7s zvuka: slanje posle Stop-a ostavlja 15.6s cekanja,
     * slanje u toku 0.0s — server stize u realnom vremenu, pa je prepis gotov
     * u trenutku kad pustis taster. Ceo diktat je jedna sesija i jedan tiket:
     * model tako vidi celinu umesto krhotina odsecenih na pauzama.
     *
     * Komadi sa mikrofona se citaju samo jednom, pa drugi pokusaj nema sta da
     * posalje: neuspeo Live diktat propada. Kopija se namerno nigde ne pise —
     * zvuk ne sme da ostane na uredjaju posle diktata.
     */
    private fun geminiLiveLoop(b: Potrosnja.Brojac) {
        val rec = recorder ?: return
        val prep = prepis
        val zavrsena = sesijaZavrsena
        val otkaz = otkazana
        val mojaVeza = liveVeza
        val myTicket = nextTicket++
        val mojaSesija = session
        val direktno = direktni
        pending.incrementAndGet()
        synchronized(formalParts) { pendingBy[mojaSesija] = (pendingBy[mojaSesija] ?: 0) + 1 }

        var totalBytes = 0L
        var pala = false
        var tekst = ""
        var problem: String? = null
        // Rezerva (12.12.2026): zvuk sesije SAMO u memoriji dok sesija traje,
        // da se deo bez prepisa posle pada veze prepise drugim putem. Na disk
        // se ne pise, kao i do sada.
        val ceoZvuk = java.io.ByteArrayOutputStream()
        var izvorZaRezervu: (() -> ByteArray?)? = null
        try {
            var zavrseno = false
            val onUpdate: (String) -> Unit = { raw ->
                // Posle Stop-a (1.101) zakasneli odgovor ne sme ni na traku.
                if (!zavrsena.get()) {
                    val text = GeminiStt.postProcess(raw, cfg).trim()
                    kasnjenje.reset()
                    zapamtiPrikaz(text, prep)
                    if (raw.isNotBlank()) direktno?.sirovo = raw
                    // Ceo tekst: okvir sam odbacuje cele stare redove (1.98).
                    if (cfg.geminiLivePreview && direktno == null) handler.post {
                        if (session == mojaSesija && !zavrsena.get() && !lokalnaPauza) pilula.pregled(text)
                    }
                }
            }
            val izvor: () -> ByteArray? = {
                val chunk = rec.nextChunk()
                when {
                    chunk != null -> {
                        totalBytes += chunk.size
                        b.snimljeno(chunk.size)
                        if (ceoZvuk.size() < REZERVA_MAX_BAJTOVA) ceoZvuk.write(chunk)
                        if (peakLevel(chunk) >= PRAG_GLASA) kasnjenje.glasKomad(
                            android.os.SystemClock.elapsedRealtime(),
                            chunk.size * 1000L / 2 / cfg.sampleRate,
                        )
                        chunk
                    }
                    !zavrseno -> {
                        // Mikrofon je stao; ostatak iz reda mora jos da prodje.
                        zavrseno = true
                        val rest = rec.stop()
                        if (recorder === rec) recorder = null
                        if (rest.isNotEmpty()) {
                            totalBytes += rest.size
                            b.snimljeno(rest.size)
                            if (ceoZvuk.size() < REZERVA_MAX_BAJTOVA) ceoZvuk.write(rest)
                            rest
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }
            izvorZaRezervu = izvor
            fun stabilno(text: String) {
                if (direktno != null && !direktno.zaustavljeno) direktno.stabilno = text.trimStart()
            }
            val sirov = if (SonioxStt.enabled(cfg)) {
                if (!cfg.pauseSonioxWhenSilent) {
                    SonioxStt.recognizeStream(cfg, onUpdate = onUpdate, veza = mojaVeza,
                        onStable = if (direktno != null) ::stabilno else null, komadi = izvor)
                } else {
                    val pauziranje = PauzaSoniox(cfg.sampleRate, android.os.SystemClock::elapsedRealtime,
                        naPauzu = { pauza ->
                            if (pauza) b.pauza()
                            if (!zavrsena.get() && session == mojaSesija) {
                                lokalnaPauza = pauza
                                handler.post {
                                    if (!zavrsena.get() && session == mojaSesija && lokalnaPauza == pauza) {
                                        if (pauza) pilula.pregled("Paused, listening on this phone")
                                        else if (direktno != null) pilula.oznaka()
                                        else pilula.pregled(prep.vidjeno())
                                    }
                                }
                            }
                        }, naIstek = {
                            val krajPauze = java.util.concurrent.CountDownLatch(1)
                            handler.post {
                                try {
                                    if (session == mojaSesija && !zavrsena.get()) {
                                        istekTisine = true
                                        stopRecording()
                                        toast("Stopped after 10 minutes of silence. The transcript is saved in history.")
                                    }
                                }
                                finally { krajPauze.countDown() }
                            }
                            krajPauze.await(2, java.util.concurrent.TimeUnit.SECONDS)
                        }, naPrvuRec = b::prvaRec)
                    pauziranje.prepisi(izvor, onUpdate, ::stabilno) { audio, prikaz, potvrda ->
                        SonioxStt.recognizeStream(cfg, onUpdate = prikaz, veza = mojaVeza,
                            onStable = potvrda, komadi = audio)
                    }
                }
            } else {
                var finalni = ""
                GeminiStt.recognizeStream(cfg, onUpdate = onUpdate, veza = mojaVeza,
                    onFinal = if (direktno == null) null else { deo ->
                        finalni = "$finalni $deo".trim()
                        stabilno("$finalni ")   // Gemini potvrdjuje cele reci
                    }, komadi = izvor)
            }
            tekst = GeminiStt.postProcess(sirov, cfg)
            if (tekst.isBlank()) problem = "No speech recognized"
        } catch (e: GeminiStt.GeminiSttException) {
            // Obnova veze nije uspela: tekst koji je vec stigao ide u polje,
            // a greska se javlja uz njega (12.12.2026).
            b.greska()
            pala = true
            tekst = GeminiStt.postProcess(e.delimicno, cfg)
            problem = (e.message ?: "Gemini Transcribe Live failed") +
                if (tekst.isNotBlank()) " · recognized text was inserted" else ""
            snimajDoStopa(izvorZaRezervu, zavrsena)
        } catch (e: Exception) {
            b.greska()
            pala = true
            tekst = GeminiStt.postProcess(Prepoznaj.delimicno(e), cfg)
            problem = e.message ?: "Gemini Transcribe Live failed"
            snimajDoStopa(izvorZaRezervu, zavrsena)
        } finally {
            if (recorder === rec) {
                runCatching { rec.stop() }
                recorder = null
            }
        }

        // Otkaz: tekst sa trake je vec sacuvan (`ugasiSve`), dalje se ne radi nista.
        if (otkaz.get()) return
        val poslednji = zavrsena.compareAndSet(false, true)
        // Rezervni prepis samo kad je veza STVARNO pala. Dopuna se racuna od
        // teksta koji je korisnik dobio, ne od onog koji je stigao posle Stop-a.
        if (pala) rezervniPrepis(
            ceoZvuk.toByteArray(), if (poslednji) tekst else prep.vidjeno(), mojaSesija, direktno)
        if (!poslednji) {
            // Stop je vec upisao tekst sa trake; ostatak ide samo u istoriju.
            cfg.addRecordedSeconds(totalBytes / 2.0 / cfg.sampleRate)
            handler.post {
                zakasneliPrepis(prep.vidjeno(), tekst, direktno)
                direktneSesije.remove(mojaSesija)
            }
            return
        }
        handler.post { handler.removeCallbacks(salvageRunnable) }

        val missing = prep.ostatak(tekst)
        if (missing.isNotBlank()) {
            tekst = missing
            if (problem == "No speech recognized") problem = null
        }

        cfg.addRecordedSeconds(totalBytes / 2.0 / cfg.sampleRate)
        val poruka = problem
        handler.post {
            deliver(tekst, poruka, myTicket, last = true, sesija = mojaSesija)
        }
    }

    /** Veza je pala za stalno: mikrofon ne staje, zvuk ide u rezervu do Stop-a. */
    private fun snimajDoStopa(izvor: (() -> ByteArray?)?, zavrsena: java.util.concurrent.atomic.AtomicBoolean) {
        if (izvor == null) return
        // Do kraja reda, ne do Stop-a: poslednji komadi su mozda jos u njemu.
        while (izvor() != null) { /* zvuk cuva izvor */ }
        // Stop prvo pusti mikrofon pa uzme tekst sa trake; pusti ga da zavrsi.
        val rok = System.currentTimeMillis() + 1_000
        while (!zavrsena.get() && !isRecording && System.currentTimeMillis() < rok) Thread.sleep(10)
    }

    /** Kraj prepisa koji je stigao posle Stop-a: samo istorija, bez polja. */
    private fun zakasneliPrepis(prikazan: String, tekst: String, d: Direktno?) {
        val ceo = LivePrenos.najbolji(prikazan, tekst)
        if (ceo.isBlank() || ceo == prikazan) return
        val clean = TextPolish.glasovneKomande(ceo)
        if (d != null) cfg.historySesije(d.istorija, clean)
        else cfg.dopuniHistory(TextPolish.glasovneKomande(prikazan), clean)
        if (prikazan.isBlank() && d?.poslato != true) toast("Text arrived after Stop. It is saved in history.")
    }

    /**
     * Ceo zvuk sesije se prepisuje drugim putem (Soniox za Gemini, Gemini za
     * Soniox); deo koji fali iza prikazanog teksta ide u istoriju (posle Stop-a se u polje ne kuca nista, pravilo 1.101).
     */
    private fun rezervniPrepis(pcm: ByteArray, vec: String, sesija: Int, d: Direktno?) {
        if (pcm.size < GeminiStt.MIN_AUDIO_BYTES) return
        if (vec.isBlank() && GeminiStt.vrh(pcm) < GeminiStt.PRAG_TISINE) return
        thread(name = "diktat-rezervni-prepis") {
            fun mereno(servis: String, posao: () -> String): () -> String =
                { Potrosnja.izmeri(sesija, servis, "rezerva", pcm.size, cfg.sampleRate, posao) }
            val gemini = mereno("gemini_live") { Prepoznaj.snimak("gemini_live", pcm, cfg) }
            val putevi: List<() -> String> = if (SonioxStt.enabled(cfg)) {
                listOf(gemini)
            } else {
                listOf(mereno("soniox") { Prepoznaj.snimak("soniox", pcm, cfg) }, gemini)
            }
            var ceo = ""
            var deo = ""            // prekinut prepis: nije ceo, ali se ne baca (1.122)
            for (put in putevi) {
                ceo = runCatching { put() }.getOrElse {
                    deo = LivePrenos.najbolji(deo, Prepoznaj.delimicno(it))
                    ""
                }
                if (ceo.isNotBlank()) break
            }
            deo = GeminiStt.postProcess(deo, cfg).trim()
            ceo = GeminiStt.postProcess(ceo, cfg).trim()
            val dopuna = GeminiStt.ostatak(vec, ceo)
            handler.post {
                if (ceo.isBlank()) {
                    val vise = LivePrenos.najbolji(vec, deo)
                    if (vise != vec.trim()) {
                        if (d != null) cfg.historySesije(d.istorija, TextPolish.glasovneKomande(vise))
                        else cfg.dopuniHistory(TextPolish.glasovneKomande(vec), vise)
                    }
                    toast("Backup transcription failed. Speech after the connection dropped was not transcribed.")
                } else if (dopuna.isNotBlank()) {
                    val sve = GeminiStt.spojiBezPonavljanja(vec, dopuna)
                    if (d != null) cfg.historySesije(d.istorija, TextPolish.glasovneKomande(sve))
                    else cfg.addHistory(sve)
                    if (d?.poslato != true) toast("The missing text is saved in history.")
                }
            }
        }
    }

    private fun zapamtiPrikaz(tekst: String, prep: LivePrenos) {
        if (tekst.isBlank()) return
        prep.vidi(tekst)
        val sada = System.currentTimeMillis()
        if (sada - poslednjeCuvanje >= 500) {
            poslednjeCuvanje = sada
            cfg.nedovrseniPrepis = tekst
        }
    }

    private fun zapamtiOdmah() {
        val tekst = prepis.vidjeno()
        if (tekst.isBlank()) return
        poslednjeCuvanje = System.currentTimeMillis()
        cfg.nedovrseniPrepis = tekst
    }

    /**
     * Tok nije završio posle Stop-a, ili je korisnik ponovo pritisnuo Završi.
     * U polje ide tekst koji je već bio na prikazu, pa se veza seče.
     */
    private fun prisilnoZavrsi() = zavrsiSaPrikazom(javi = true)

    /**
     * Kraj sa tekstom koji je na traci: istorija i upis, a zakasneli
     * odgovor servisa vise ne moze da upise nista (`sesijaZavrsena`). Bez teksta
     * na traci ne upisuje se nista. Veza se sece samo kad je stala (`javi`), ili
     * ako ne zavrsi u roku.
     */
    private fun zavrsiSaPrikazom(javi: Boolean) {
        if (!sesijaZavrsena.compareAndSet(false, true)) return
        handler.removeCallbacks(salvageRunnable)
        handler.removeCallbacks(tickRunnable)
        prijemZaustavljen = true
        isRecording = false
        zakljucavanje.pusti()
        val veza = liveVeza
        if (javi) veza.prekini() else handler.postDelayed({ veza.prekini() }, krajRokMs)
        runCatching { recorder?.pustiMikrofon() }
        recorder = null
        val d = direktni
        d?.zaustavljeno = true
        pratiSlanje = false
        proveriSlanje = null
        prepisSada = null
        val tekst = prepis.ostatak("")
        if (tekst.isNotBlank()) {
            val clean = TextPolish.glasovneKomande(tekst)
            cfg.nedovrseniPrepis = clean
            if (d != null) cfg.historySesije(d.istorija, clean) else cfg.addHistory(clean)
            val upis = if (cfg.trailingSpace) TextPolish.zavrsiRazmakom(clean) else clean
            if (d == null && !istekTisine) upisiUPolje(upis) { upisano ->
                if (javi) toast(if (upisano) "Connection stalled. The visible text was inserted."
                                else "Connection stalled. The visible text is saved in history.")
            }
        }
        if (istekTisine) cfg.nedovrseniPrepis = ""
        if (d != null) stopDirektno(d, TextPolish.glasovneKomande(tekst))
        pending.set(0)
        busy = false
        finishSession()
    }

    private fun ship(pcm: ByteArray, last: Boolean, b: Potrosnja.Brojac, mojaSesija: Int = session) {
        if (cfg.transcriptionProvider == "openai") {
            shipOpenAiPart(pcm, last, b, mojaSesija)
            return
        }
        if (pcm.isEmpty()) {
            if (!last) return
            // U neprekidnom režimu korisnik često pritisne Stop tokom tišine,
            // pa je završni rep prazan iako je raniji segment već poslat.
            // I prazan rep mora da bude tiket: bez njega prethodni segment
            // nema oznaku „poslednji“, pa se tekst može ispisati, ali pilula
            // ostane narandžasta i servis nikad ne završi.
            val myTicket = nextTicket++
            pending.incrementAndGet()
            synchronized(formalParts) {
                pendingBy[mojaSesija] = (pendingBy[mojaSesija] ?: 0) + 1
            }
            handler.post {
                deliver("", null, myTicket, last = true, sesija = mojaSesija)
            }
            return
        }
        val myTicket = nextTicket++
        pending.incrementAndGet()
        synchronized(formalParts) { pendingBy[mojaSesija] = (pendingBy[mojaSesija] ?: 0) + 1 }
        naNiti(b) {
            recognizeAndDeliver(pcm, last = last, ticket = myTicket, sesija = mojaSesija)
        }
    }

    /**
     * Sacuva jedan zavrseni segment, ali ga ne salje dok korisnik ne pritisne
     * Stop. Za obican rezim lista ima jedan fajl; za neprekidni rezim svaki
     * rez na pauzi ostaje zaseban upload posle kraja snimanja.
     */
    private fun shipOpenAiPart(pcm: ByteArray, last: Boolean, b: Potrosnja.Brojac, mojaSesija: Int) {
        if (pcm.isNotEmpty()) {
            val file = java.io.File(cacheDir, "openai-${mojaSesija}-${System.nanoTime()}.pcm")
            runCatching {
                file.writeBytes(pcm)
                synchronized(openAiParts) {
                    openAiParts.getOrPut(mojaSesija) { mutableListOf() }.add(file)
                }
            }.onFailure {
                file.delete()
                handler.post { toast("Can't save the OpenAI recording") }
            }
        }
        if (!last) return

        val files = synchronized(openAiParts) {
            openAiParts.remove(mojaSesija)?.toList() ?: emptyList()
        }
        if (files.isEmpty()) {
            handler.post {
                toast("The recording is empty or too short")
                finishSession()
            }
            return
        }
        val myTicket = nextTicket++
        pending.incrementAndGet()
        synchronized(formalParts) { pendingBy[mojaSesija] = 1 }
        naNiti(b) {
            recognizeOpenAiAndDeliver(files, ticket = myTicket, sesija = mojaSesija)
        }
    }

    /** Deo diktata na svojoj niti; red u dnevniku ceka i njega. */
    private fun naNiti(b: Potrosnja.Brojac, posao: () -> Unit) {
        b.zadrzi()
        thread {
            try {
                Potrosnja.uz(b, posao)
            } finally {
                b.pusti()
            }
        }
    }

    private fun recognizeOpenAiAndDeliver(
        files: List<java.io.File>,
        ticket: Int,
        sesija: Int,
    ) {
        val pieces = mutableListOf<String>()
        var problem: String? = null
        try {
            for (file in files) {
                val pcm = runCatching { file.readBytes() }.getOrElse {
                    throw OpenAiTranscription.OpenAiException("Can't read the recording.")
                }
                try {
                    val piece = OpenAiTranscription.postProcess(
                        OpenAiTranscription.recognize(pcm, cfg), cfg,
                    ).trim()
                    if (piece.isNotBlank()) pieces += piece
                } catch (exc: Exception) {
                    // Ako je prethodni segment uspeo, njega ne bacamo: korisnik
                    // dobija delimican tekst i jasan problem. Ako nije uspeo
                    // nijedan, deliver prikazuje samo grešku.
                    problem = exc.message ?: "OpenAI transcription failed"
                    Potrosnja.tekuci()?.greska()
                    break
                }
            }
        } catch (exc: Exception) {
            problem = exc.message ?: "OpenAI transcription failed"
        }
        files.forEach { it.delete() }
        val joined = pieces.joinToString(" ").trim()
        val text = if (joined.isNotBlank() && cfg.trailingSpace) "$joined " else joined
        handler.post { deliver(text, problem, ticket, last = true, sesija = sesija) }
    }

    private fun recognizeAndDeliver(
        pcm: ByteArray,
        last: Boolean,
        ticket: Int = 0,
        sesija: Int = session,
    ) {
        var text = ""
        var problem: String? = null
        try {
            val sirov = when {
                cfg.transcriptionProvider == "openai" -> OpenAiTranscription.recognize(pcm, cfg)
                GeminiStt.enabled(cfg) -> GeminiStt.recognize(pcm, cfg)
                SonioxStt.enabled(cfg) -> SonioxStt.recognize(pcm, cfg)
                else -> WebStt.recognize(pcm, cfg)
            }
            // Kad model sredjuje tekst, dobija ga nedirnutog: skracenice i
            // skidanje kvacica mu otezavaju citanje. Kad NE sredjuje (samo
            // skracuje ili dodaje emotikon), nasa pravila moraju da odrade svoje.
            // Kad model sredjuje tekst, dobija ga nedirnutog; pravila se tada
            // primenjuju na kraju, nad ispravljenim tekstom.
            text = if (cfg.transcriptionProvider == "openai") {
                OpenAiTranscription.postProcess(sirov, cfg)
            } else if (uzivo()) {
                GeminiStt.postProcess(sirov, cfg)
            } else if (formal() && cfg.polishTidy) sirov.trim()
            else TextPolish.apply(sirov, cfg)
        } catch (exc: Exception) {
            problem = exc.message ?: "Recognition failed"
            Potrosnja.tekuci()?.greska()
        }
        handler.post { deliver(text, problem, ticket, last, sesija) }
    }

    /**
     * Ubacuje strogo po redosledu snimanja. Prepoznavanja teku paralelno i mogu
     * da se zavrse van reda — kratak drugi segment lako stigne pre dugog prvog.
     */
    private fun deliver(
        text: String,
        problem: String?,
        ticket: Int,
        last: Boolean,
        sesija: Int,
    ) {
        buffered[ticket] = Triple(text, sesija, last)
        if (problem != null) toast(problem)

        // Sesija ciji je POSLEDNJI segment upravo izasao iz reda. Rep je kratak
        // pa se cesto prepozna pre duzeg segmenta ispred sebe; ako bi se kraj
        // obradjivao po dolasku, obrada ne bi ni krenula — pilula bi ostala sa
        // poslednjom cifrom, a tekst se nikad ne bi upisao.
        var zavrsena: Int? = null

        while (buffered.containsKey(expected)) {
            val (ready, cija, jeKraj) = buffered.remove(expected)!!
            expected++
            pending.decrementAndGet()
            synchronized(formalParts) {
                pendingBy[cija] = maxOf(0, (pendingBy[cija] ?: 0) - 1)
            }
            if (ready.isNotBlank()) {
                val d = direktneSesije[cija]
                if (d != null) {
                    val clean = TextPolish.glasovneKomande(ready).trim()
                    d.stabilno = if (uzivo()) clean else listOf(d.stabilno, clean).filter { it.isNotBlank() }.joinToString(" ")
                    if (!d.zaustavljeno && !uzivo()) zapamtiPrikaz(d.stabilno, prepis)
                    if (jeKraj || d.zaustavljeno) cfg.historySesije(d.istorija, d.stabilno)
                    if (!uzivo() && deferred()) synchronized(formalParts) {
                        formalParts.getOrPut(cija) { mutableListOf() }.add(ready.trim())
                    }
                } else if (deferred()) {
                    synchronized(formalParts) {
                        formalParts.getOrPut(cija) { mutableListOf() }.add(ready.trim())
                    }
                } else {
                    insertNow(ready)
                }
            }
            if (jeKraj) zavrsena = cija
        }
        // Osigurac po uzoru na macOS verziju: sesija kojoj je sve isporuceno a
        // vise ne snima mora da krene u obradu i onda kad zastavica "poslednji"
        // iz nekog razloga izostane. Bez toga jedan izgubljen kraj znaci pilulu
        // koja stoji zauvek.
        val zaobradu = synchronized(formalParts) {
            formalParts.keys.filter {
                it != (if (isRecording) session else -1) && (pendingBy[it] ?: 0) == 0
            }
        }

        zavrsena?.let { kraj ->
            // Zastavicu gasi SAMO sesija koja se zavrsava. Ranije ju je gasila
            // svaka: kad se prethodni diktat dovrsi dok nov vec snima, tudji
            // kraj bi oborio `isRecording` — tajmer bi stao, `finishSession`
            // bi prosao i ugasio servis usred snimanja.
            if (kraj == session) isRecording = false
            // Gleda se SESIJA, ne "da li mikrofon radi": nov diktat sme da pocne
            // dok se prethodni obradjuje, pa bi cekanje na miran mikrofon spojilo
            // dva diktata u jedan poziv.
            val d = direktneSesije.remove(kraj)
            if (deferred() && (pendingBy[kraj] ?: 0) == 0) startPolish(kraj, d)
            else handler.post { finishSession() }
        }
        if (zavrsena == null && deferred()) {
            for (sesijaZaObradu in zaobradu) startPolish(sesijaZaObradu, direktneSesije.remove(sesijaZaObradu))
        }
    }

    // Ukljucena obrada bez ijednog alata nema sta da posalje, pa se tekst upisuje
    // odmah kao i inace — bez toga bi diktat visio na praznom pozivu.
    // Nema glavnog prekidaca: izabran alat sam po sebi znaci da se AI koristi.
    private fun formal() = Polish.available(cfg) && Polish.toolCount(cfg) > 0

    /** Ceka li se kraj diktata zbog tekstualne obrade. */
    private fun deferred() = formal()

    /** Ceo diktat ide modelu jednim pozivom, pa tek onda u polje. */
    private fun startPolish(sesija: Int, direktno: Direktno? = null) {
        val tekst = synchronized(formalParts) {
            val moji = formalParts.remove(sesija) ?: mutableListOf()
            pendingBy.remove(sesija)
            moji.filter { it.isNotBlank() }.joinToString(" ").trim()
        }
        if (tekst.isBlank()) {
            handler.post { finishSession() }
            return
        }
        polishing = true
        // Korisnik mora da zna da je otislo modelu i da se ceka odgovor.
        handler.post { pilula.osvezi(elapsed(), busy = true, polishing = polishing) }
        thread {
            val polazni = tekst
            val doteran = runCatching {
                val izlaz = Polish.polish(polazni, cfg)
                if (izlaz !== polazni) cfg.countPolish()
                // Kad sredjivanje nije trazeno, model ga svejedno uradi cim
                // prepisuje recenice — skracivanje ih vraca pravopisno uredne.
                // Uputstvo to ne resava pouzdano, pa presudjuju nasa pravila.
                // Uz sredjivanje ostaju bar skracenice: tekst je modelu isao
                // nedirnut, pa bi inace potpuno izostale.
                if (cfg.polishTidy) TextPolish.afterModel(izlaz, cfg)
                else TextPolish.applyBlocks(izlaz, cfg)
            }.getOrElse { exc ->
                // Nedoteran tekst je bolji nego nikakav — model je dodatak.
                handler.post { toast(exc.message ?: "Text cleanup failed") }
                polazni
            }
            polishing = false
            // Uz tacke ide nov red, a uz podelu na pasuse dva nova reda:
            // sledeci diktat se tako ne lepi za poslednji pasus.
            val konacan = when {
                cfg.polishBullets -> doteran.trimEnd() + "\n"
                cfg.polishParagraphs -> doteran.trimEnd() + "\n\n"
                else -> "$doteran "
            }
            if (direktno == null) insertNow(konacan)
            else cfg.historySesije(direktno.istorija, TextPolish.glasovneKomande(konacan), doterano = true)
            handler.post { finishSession() }
        }
    }

    private fun insertNow(sirov: String) {
        val komande = TextPolish.glasovneKomande(sirov)
        if (komande.isBlank()) return
        cfg.addHistory(komande)
        // Soniox i Gemini prolaze kroz LivePrenos, koji tekst trimuje, pa je
        // razmak na kraju ponekad nestajao (1.97). Ovde se vraca za sve servise.
        val text = if (cfg.trailingSpace) TextPolish.zavrsiRazmakom(komande) else komande
        upisiUPolje(text)
    }

    /** Upisi koji jos traju: servis se ne gasi dok ne zavrse (i dok traje poruka). */
    private val upisiUToku = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * Tekst ide u polje sa fokusom. Ako polja nema (diktat pokrenut sa pocetnog
     * ekrana, 1.99) ili upis ne prodje, tekst je u istoriji, a okvir to kratko
     * kaze. Pozivalac ga upise u istoriju PRE poziva; clipboard se ne dira (1.126). Poruka preko ekrana posle uspesnog upisa
     * se ne prikazuje: pojavljivala se posle svakog diktata i samo smetala.
     */
    private fun upisiUPolje(text: String, posle: (Boolean) -> Unit = {}) {
        upisiUToku.incrementAndGet()
        val zavrsi = { upisano: Boolean ->
            handler.post {
                cfg.nedovrseniPrepis = ""
                posle(upisano)
                if (upisano) {
                    upisiUToku.decrementAndGet()
                    finishSession()
                } else {
                    pilula.poruka(SACUVANO)
                    handler.postDelayed({
                        upisiUToku.decrementAndGet()
                        finishSession()
                    }, SACUVANO_MS)
                }
            }
        }
        if (!InsertService.isRunning) {
            zavrsi(false)
            return
        }
        // Upis ceka da se fokus vrati u polje, pa ne sme na glavnu nit.
        thread { zavrsi(InsertService.insert(text) == InsertService.Ishod.UPISANO) }
    }

    /** Snimanje je stalo, ali obrada ili upis jos traju. */
    private fun zavrsavaSe() = busy || pending.get() > 0 || upisiUToku.get() > 0

    /** Drugi Stop dok se diktat zavrsava: prikazan tekst ide odmah, bez cekanja. */
    private fun zavrsiOdmah() {
        // Posle Send-a nema sta da se prekine: korisnik je gotov, a rep ide u istoriju.
        if (uPozadini) return
        if (uzivo() && !sesijaZavrsena.get() && prepis.vidjeno().isNotBlank()) {
            prisilnoZavrsi()
            return
        }
        // Upis koji vec radi zavrsava sam (tekst je vec u istoriji).
        if (upisiUToku.get() > 0) return
        ugasiSve()
    }

    /**
     * Sve staje odmah: mikrofon, veza, obrada, traka i servis. Tekst koji je bio
     * na prikazu, a jos nije predat, ide u istoriju da se ne izgubi.
     * Koriste ga dugme u aplikaciji, ACTION_RESET i osigurac trake.
     */
    private fun ugasiSve() {
        val nepredat = if (sesijaZavrsena.compareAndSet(false, true)) {
            prepis.vidjeno().ifBlank { "" }
        } else ""
        prijemZaustavljen = true
        val snimalo = isRecording
        isRecording = false
        zakljucavanje.pusti()
        brojac.otkazano()
        // Petlja dugog diktata zavrsava red sama; kratak diktat nema petlju.
        if (snimalo && !cfg.longRecording) brojac.zavrsi()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(salvageRunnable)
        handler.removeCallbacks(watchdogRunnable)
        direktni?.zaustavljeno = true
        pratiSlanje = false
        proveriSlanje = null
        prepisSada = null
        otkazana.set(true)
        liveVeza.prekini()
        runCatching { recorder?.stop() }
        recorder = null
        if (nepredat.isNotBlank()) {
            val clean = TextPolish.glasovneKomande(nepredat)
            val d = direktni
            if (d != null) cfg.historySesije(d.istorija, clean) else cfg.addHistory(clean)
        }
        cfg.nedovrseniPrepis = ""
        pending.set(0)
        upisiUToku.set(0)
        busy = false
        pilula.sakrij()
        stopSelf()
    }

    private fun finishSession() {
        if (isRecording || pending.get() > 0 || upisiUToku.get() > 0) return
        handler.removeCallbacks(watchdogRunnable)
        busy = false
        pilula.sakrij()
        stopSelf()
    }

    // ------------------------------------------------------- tajmer

    private fun elapsed() = ((System.currentTimeMillis() - startedAt) / 1000).toInt()

    /**
     * Koliko sme da traje JEDAN pritisak.
     *
     * Racunica je bila prepisana na dva mesta, u tajmeru i u piluli, pa je
     * pilula mogla da pokazuje jednu granicu dok se snimanje seklo na drugoj.
     * Sada je na jednom mestu.
     */
    private fun limitSeconds(): Int = Prepoznaj.granica(cfg)

    private fun tick() {
        if (!isRecording || prijemZaustavljen) return
        val sec = elapsed()
        val limit = limitSeconds()
        if (sec >= limit) {
            // Bez granice bi slucajno pokrenut diktat mogao da snima satima.
            // Nastavak trazi nov pritisak.
            toast("${limit}s limit reached. Recording stopped.")
            stopRecording()
            return
        }
        if (!isRecording || prijemZaustavljen) return
        pilula.odrzi()
        direktni?.let(::proveriPolje)
        pilula.osvezi(sec, busy = false, polishing = polishing)
        handler.postDelayed(tickRunnable, 250)
    }

    override fun onDestroy() {
        direktni?.zaustavljeno = true
        pratiSlanje = false
        proveriSlanje = null
        prepisSada = null
        nitUpisa.shutdown()
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(watchdogRunnable)
        handler.removeCallbacks(salvageRunnable)
        // Posle Stop-a se servis gasi, a veza jos zavrsava: nju ne diramo.
        if (!sesijaZavrsena.get()) {
            zapamtiOdmah()
            liveVeza.prekini()
        }
        zakljucavanje.pusti()
        recorder?.stop()
        pilula.sakrij()
        ivicaPut?.let {
            ivicaSnimac?.let { rec ->
                IvicaStart.zapis(this, "zvuk_$it", if (rec.imaSignal) "1" else "0")
            }
        }
        isRecording = false
        isActive = false
        Ivica.osvezi()
        super.onDestroy()
    }

    // ------------------------------------------------------- sitnice

    private fun toast(text: String) =
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Diktat", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Diktat")
            .setContentText("Recording speech")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            // Stop odakle god (1.100): radi i kad nema polja, i dok se diktat zavrsava.
            .addAction(
                Notification.Action.Builder(
                    null, "Stop",
                    android.app.PendingIntent.getService(
                        this, 1,
                        Intent(this, DictationService::class.java).setAction(ACTION_STOP),
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ).build()
            )
            .build()
    }
}
