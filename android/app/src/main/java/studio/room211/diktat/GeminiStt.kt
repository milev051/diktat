package studio.room211.diktat

import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * `gemini-transcribe-live-1` kao izvor transkripcije, preko Live API-ja
 * (Gemini 3.5 Transcribe Live uklonjen u 1.107).
 *
 * Prevod `dictate/geministt.py` — ako se logika menja, menja se na oba mesta.
 *
 * Zasto bas Live varijanta: besplatne kvote (AI Studio, 28.08.2026) su za
 * obicni transcribe 3 u minuti / 25 dnevno, a za Live bez granice. 25
 * dnevno ne znaci nista za svakodnevni rad, pa obicna varijanta nije ni
 * ugradjena.
 *
 * **Zvuk se strimuje DOK snimanje traje.** Izmereno na 64.7s zvuka: slanje
 * posle Stop-a ostavlja 15.6s cekanja, slanje u toku 0.0s. Cena je ista, jer
 * se naplacuje zvuk a zvuk je isti. Mana: komadi sa mikrofona se citaju samo
 * jednom, pa drugi pokusaj nema sta da posalje — neuspeo Live diktat propada,
 * zvuk se nigde ne cuva.
 *
 * Kljuc je isti `polishApiKey` iz AI Studio — ne pravi se drugi za istu uslugu.
 */
object GeminiStt {

    class GeminiSttException(
        message: String,
        val retryable: Boolean = false,
        /** Tekst koji je stigao pre greske; greska ga nikad ne odbacuje. */
        var delimicno: String = "",
    ) : Exception(message) {
        /** Samo potvrdjene celine, za obnovu veze. */
        var potvrdjeno: String = delimicno
        /** Zvuk poslat posle poslednje potvrdjene celine; ide ponovo novoj vezi. */
        var nepotvrdjenZvuk: ByteArray = ByteArray(0)
    }

    /**
     * Server ume da zatvori Live vezu usred diktata (12.12.2026, Mac: „This
     * model is currently experiencing high demand" posle 9 s), a posle ~10 min
     * salje `goAway`. Tada se otvara nova veza; brojac se vraca na nulu cim
     * veza vrati tekst. Isto kao `LIVE_MAX_OBNOVA` u `dictate/geministt.py`.
     */
    const val LIVE_MAX_OBNOVA = 3
    var obnovaPauzaMs = 500L
    const val LIVE_PONOVI_SEKUNDI = 120
    /** Zvuk od poslednje promene teksta minus ovoliko ide ponovo novoj vezi. */
    const val LIVE_PREKLOP_MS = 1_500L
    /** Zastoj bez zatvaranja veze: bez poruke ovoliko, uz bar LIVE_ZASTOJ_GLAS_MS govora. */
    var zastojMs = 10_000L
    var zastojGlasMs = 5_000L
    private const val PRAG_GLASA = 0.03
    /** Ispod ovog vrha je tisina, isto kao `PRAG_TISINE` u `dictate/rezerva.py`. */
    const val PRAG_TISINE = 0.03

    private fun spoji(vararg delovi: String): String =
        delovi.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    private fun norm(rec: String) = rec.lowercase().filter { it.isLetterOrDigit() || it == '_' }

    /** `pre` + `novo` bez reci koje se ponavljaju na spoju (isto kao `nastavak.spoji`). */
    fun spojiBezPonavljanja(pre: String, novo: String): String {
        val a = pre.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var b = novo.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (a.isEmpty()) return b.joinToString(" ")
        if (b.isEmpty()) return a.joinToString(" ")
        val na = a.takeLast(12).map(::norm)
        val nb = b.take(12).map(::norm)
        for (k in minOf(na.size, nb.size) downTo 1) {
            if (na.takeLast(k) == nb.take(k) && na.takeLast(k).any { it.isNotEmpty() }) {
                b = b.drop(k)
                break
            }
        }
        return (a + b).joinToString(" ")
    }

    internal fun vrh(pcm: ByteArray): Double {
        var top = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            top = maxOf(top, kotlin.math.abs(v.toShort().toInt()))
            i += 32
        }
        return top / 32768.0
    }

    /** Izvor komada koji pamti kraj snimanja i prima vracen zvuk. */
    internal class Izvor(private val komadi: () -> ByteArray?) {
        private val vraceno = ArrayDeque<ByteArray>()
        var iscrpljen = false
            private set

        fun vrati(komad: ByteArray, napred: Boolean = false) {
            if (komad.isEmpty()) return
            if (napred) vraceno.addFirst(komad) else vraceno.addLast(komad)
        }

        val imaZvuka: Boolean get() = vraceno.isNotEmpty() || !iscrpljen

        fun sledeci(): ByteArray? {
            vraceno.removeFirstOrNull()?.let { return it }
            if (iscrpljen) return null
            return komadi() ?: run { iscrpljen = true; null }
        }
    }

    const val LIVE_MODEL = "gemini-transcribe-live-1"
    // "gemini_live_1" je naziv iz 1.106; Config ga prevodi na "gemini_live",
    // a ovde ostaje da i neprevedena vrednost dobije isti model.
    val LIVE_MODELS = mapOf(
        "gemini_live" to LIVE_MODEL,
        "gemini_live_1" to LIVE_MODEL,
    )
    const val WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    /** U testu se menja server. */
    internal var endpoint = WS_ENDPOINT

    /** Live API trazi komade od ~100ms; veci kasni, manji trosi okvire uzalud. */
    const val LIVE_CHUNK_MS = 100

    /**
     * Rep tisine bez kog se POSLEDNJA izgovorena celina nikad ne finalizuje.
     * Izmereno na snimku od 19s sa dve pauze: bez repa stignu 2 od 3 konacna
     * prepisa, sa 2s tisine sva tri.
     */
    const val LIVE_TAIL_SILENCE = 2.0

    /**
     * Posle zvuka server ne zatvara vezu: salje prazne poruke dok radi, pa
     * stane. Tisina je zato jedini znak da je gotov — `turnComplete` ne
     * postoji, provereno na zivom endpointu.
     *
     * Dve strpljivosti, jer nisu isti slucajevi:
     *   IDLE  — celina je zapoceta a nije finalizovana; prekid bi je odsekao.
     *   QUIET — poslednja celina je finalizovana i nista novo nije poceto.
     *
     * Izmereno: poslednji prepis stigne 0.5s posle Stop-a bez obzira na duzinu
     * diktata, a najveci razmak izmedju poruka u strim rezimu je 0.47s — 1.0s
     * je dakle dvostruka rezerva. Ukupno cekanje pada sa 3.5s na 1.5s.
     */
    const val LIVE_IDLE_MS = 3_000
    const val LIVE_QUIET_MS = 1_000

    const val MIN_AUDIO_BYTES = 6_400          // 0.2 s mono PCM-a na 16 kHz
    private const val CONNECT_TIMEOUT_MS = 30_000

    fun isGeminiProvider(provider: String): Boolean = provider in LIVE_MODELS

    fun enabled(cfg: Config): Boolean = isGeminiProvider(cfg.transcriptionProvider)

    fun modelFor(cfg: Config? = null): String =
        cfg?.let { LIVE_MODELS[it.transcriptionProvider] } ?: LIVE_MODEL

    fun modelForProvider(provider: String): String =
        LIVE_MODELS[provider] ?: LIVE_MODEL

    private fun key(cfg: Config): String {
        val k = cfg.polishApiKey.trim()
        if (k.isBlank()) {
            throw GeminiSttException("Gemini API key is missing.", retryable = false)
        }
        return k
    }

    /**
     * Nagovestaj jezika; prazno podesavanje pada na `sr-RS`.
     *
     * Prazan spisak bi znacio „sam prepoznaj jezik", sto je ovde losije: diktat
     * je na srpskom, a bez nagovestaja model ume da odluta na hrvatski.
     */
    fun languageCodes(cfg: Config): List<String> =
        listOf(cfg.language.trim().ifBlank { "sr-RS" })

    fun liveSetup(cfg: Config): JSONObject {
        val setup = JSONObject()
            .put("model", "models/${modelFor(cfg)}")
            .put("generationConfig", JSONObject().put(
                "responseModalities", org.json.JSONArray(listOf("TEXT"))
            ))
            .put("inputAudioTranscription", JSONObject().put(
                "languageCodes", org.json.JSONArray(languageCodes(cfg))
            ))
        return JSONObject().put("setup", setup)
    }

    private fun serverContent(poruka: JSONObject): JSONObject? =
        poruka.optJSONObject("serverContent") ?: poruka.optJSONObject("server_content")

    /** KONACAN prepis jedne izgovorene celine, ili prazno. */
    fun liveText(poruka: JSONObject): String {
        val s = serverContent(poruka) ?: return ""
        for (ime in listOf("inputTranscription", "input_transcription")) {
            val deo = s.optJSONObject(ime) ?: continue
            val t = deo.optString("text", "")
            if (t.isNotEmpty()) return t
        }
        return ""
    }

    /**
     * Medjurezultat — koristi se SAMO ako celina nikad ne dobije konacan
     * prepis. Inace bi udvojio reci.
     */
    fun liveInterim(poruka: JSONObject): String {
        val s = serverContent(poruka) ?: return ""
        for (ime in listOf("interimInputTranscription", "interim_input_transcription")) {
            val deo = s.optJSONObject(ime) ?: continue
            val t = deo.optString("text", "")
            if (t.isNotEmpty()) return t
        }
        return ""
    }

    /** Razlog iz CLOSE okvira; bez njega otkaz izgleda kao nasumican prekid. */
    fun zatvoreno(ws: WSock): String = when {
        ws.closeReason.isNotEmpty() -> "Gemini Transcribe Live: ${ws.closeReason}"
        ws.closeCode != null -> "Gemini Transcribe Live: connection closed (${ws.closeCode})"
        else -> "Gemini Transcribe Live: connection closed without a response"
    }

    /**
     * 1007 (neispravan podatak) nosi i „API key not valid" i pogresan `setup` —
     * oba su nasa greska, drugi pokusaj bi dao isto.
     */
    fun prolazno(ws: WSock): Boolean = when {
        ws.closeCode == 1007 -> false
        else -> !ws.closeReason.lowercase().contains("api key")
    }

    /**
     * Prepisi zvuk koji stize iz `komadi` — dok korisnik jos prica.
     *
     * `komadi` vraca `null` kad snimanje stane. Lista sa jednim elementom daje
     * staro ponasanje (sve odjednom), pa oba puta idu kroz isti kod.
     */
    fun recognizeStream(
        cfg: Config,
        onUpdate: ((String) -> Unit)? = null,
        onFinal: ((String) -> Unit)? = null,
        onInterim: ((String) -> Unit)? = null,
        veza: LiveVeza? = null,
        onReconnect: (() -> Unit)? = null,
        komadi: () -> ByteArray?,
    ): String {
        if (onUpdate == null && onFinal == null && onInterim == null) {
            return jednaVeza(cfg, null, null, null, veza, Izvor(komadi))
        }
        return obnavljaj(komadi, onUpdate, onReconnect) { prikaz, izvor ->
            jednaVeza(cfg, prikaz, onFinal, onInterim, veza, izvor)
        }
    }

    /**
     * Prekid veze usred diktata: potvrdjen tekst ostaje ispred, a zvuk posle
     * poslednje potvrdjene celine i jos neposlat zvuk idu u novu vezu. Ako
     * obnova ne uspe, greska nosi sav dotad prepoznat tekst (`delimicno`).
     */
    internal fun obnavljaj(
        komadi: () -> ByteArray?,
        onUpdate: ((String) -> Unit)?,
        onReconnect: (() -> Unit)? = null,
        veza: (((String) -> Unit)?, Izvor) -> String,
    ): String {
        val izvor = Izvor(komadi)
        // Sav tekst iz palih veza, i medjurezultat; nikad se ne odbacuje
        // (12.12.2026: obnova je bacala medjurezultat od 346 znakova).
        var prethodno = ""
        var obnove = 0
        while (true) {
            val pre = prethodno
            val prikaz: ((String) -> Unit)? = onUpdate?.let { cb -> { t -> cb(spojiBezPonavljanja(pre, t)) } }
            try {
                val tekst = veza(prikaz, izvor)
                return spojiBezPonavljanja(prethodno, tekst)
            } catch (e: GeminiSttException) {
                if (e.delimicno.isNotBlank()) obnove = 0
                prethodno = spojiBezPonavljanja(prethodno, e.delimicno)
                e.delimicno = prethodno
                if (!e.retryable || obnove >= LIVE_MAX_OBNOVA) throw e
                // Snimanje je gotovo, a bez prepisa je ostala samo tisina.
                if (izvor.iscrpljen && vrh(e.nepotvrdjenZvuk) < PRAG_TISINE) throw e
                if (e.nepotvrdjenZvuk.isNotEmpty()) izvor.vrati(e.nepotvrdjenZvuk, napred = true)
                if (!izvor.imaZvuka) throw e
                onReconnect?.invoke()
                obnove++
                if (obnovaPauzaMs > 0) Thread.sleep(obnovaPauzaMs)
            }
        }
    }

    private fun jednaVeza(
        cfg: Config,
        onUpdate: ((String) -> Unit)?,
        onFinal: ((String) -> Unit)?,
        onInterim: ((String) -> Unit)?,
        veza: LiveVeza?,
        izvor: Izvor,
    ): String {
        val komadi = izvor::sledeci
        val rate = cfg.sampleRate
        // 16-bit mono: dva bajta po semplu, pa je komad od 100ms rate/10*2.
        val korak = maxOf(2, (rate / 1000) * LIVE_CHUNK_MS * 2)
        val delovi = mutableListOf<String>()
        var posleZadnjeg = ""
        val enc = Base64.getEncoder()

        WSock("$endpoint?key=${key(cfg)}", CONNECT_TIMEOUT_MS).use { ws ->
            veza?.postavi(ws)
            try {
                ws.connect()
                ws.sendText(liveSetup(cfg).toString())
                val prvi = ws.recvText()
                    ?: throw GeminiSttException(zatvoreno(ws), prolazno(ws))
                val odgovor = JSONObject(prvi)
                if (!odgovor.has("setupComplete") && !odgovor.has("setup_complete")) {
                    throw GeminiSttException(
                        "Live API rejected the setup: ${prvi.take(200)}",
                        retryable = false,
                    )
                }

                fun posalji(data: ByteArray) {
                    var i = 0
                    while (i < data.size) {
                        val kraj = minOf(i + korak, data.size)
                        val audio = JSONObject()
                            .put("data", enc.encodeToString(data.copyOfRange(i, kraj)))
                            .put("mimeType", "audio/pcm;rate=$rate")
                        ws.sendText(
                            JSONObject().put(
                                "realtimeInput", JSONObject().put("audio", audio)
                            ).toString()
                        )
                        Potrosnja.zvuk("pcm", kraj - i)
                        i = kraj
                    }
                }

                if (onUpdate != null || onFinal != null || onInterim != null) {
                    return streamWithPreview(
                        ws, izvor, ::posalji, korak, rate, onUpdate, onFinal, onInterim
                    )
                }

                // Ostatak koji nije pun komad nosi se u sledeci prolaz:
                // mikrofon ne isporucuje na granici od 100ms, a slanje krnjih
                // okvira razbija prepoznavanje po sredini reci.
                var ostatak = ByteArray(0)
                while (true) {
                    val komad = komadi() ?: break
                    if (komad.isEmpty()) continue
                    ostatak += komad
                    val celi = ostatak.size - (ostatak.size % korak)
                    if (celi > 0) {
                        posalji(ostatak.copyOfRange(0, celi))
                        ostatak = ostatak.copyOfRange(celi, ostatak.size)
                    }
                }
                // Rep tisine: bez njega poslednja celina ostane na medjurezultatu.
                posalji(ostatak + ByteArray((rate * LIVE_TAIL_SILENCE).toInt() * 2))
                ws.sendText(
                    JSONObject().put(
                        "realtimeInput", JSONObject().put("audioStreamEnd", true)
                    ).toString()
                )

                // Od sada tisina znaci "gotov je", pa se ceka kratko.
                ws.setTimeout(LIVE_QUIET_MS)
                var produzeno = false
                while (true) {
                    val sirovo = try {
                        ws.recvText()
                    } catch (e: WSock.WSTimeout) {
                        // Samo tisina je kraj; prekid veze ide kao greska (1.122).
                        if (posleZadnjeg.isNotEmpty() && !produzeno) {
                            // Celina je u toku: video se medjurezultat bez svog
                            // finala. Prekid bi je odsekao, pa joj se jednom da
                            // pun rok.
                            produzeno = true
                            ws.setTimeout(LIVE_IDLE_MS)
                            continue
                        }
                        if (delovi.isNotEmpty() || posleZadnjeg.isNotEmpty()) break
                        throw e
                    }
                    if (sirovo == null) {
                        if (ws.closeCode !in listOf(null, 1000) ||
                            (delovi.isEmpty() && ws.closeReason.isNotEmpty())) {
                            // Zatvaranje sa greskom, ili bez ijednog prepisa.
                            throw GeminiSttException(zatvoreno(ws), prolazno(ws))
                        }
                        break
                    }
                    val poruka = JSONObject(sirovo)
                    if (poruka.has("error")) {
                        throw GeminiSttException(
                            "Live API: ${poruka.opt("error")?.toString()?.take(200)}",
                            retryable = true,
                        )
                    }
                    val tekst = liveText(poruka)
                    if (tekst.isNotEmpty()) {
                        delovi.add(tekst)
                        posleZadnjeg = ""
                        produzeno = false
                        ws.setTimeout(LIVE_QUIET_MS)
                        continue
                    }
                    // `generationComplete` stize posle SVAKE izgovorene celine,
                    // ne na kraju diktata — prekid na njemu bi odbacio sve posle
                    // prve pauze.
                    val medju = liveInterim(poruka)
                    if (medju.isNotEmpty()) posleZadnjeg = medju
                }
                if (posleZadnjeg.isNotEmpty()) delovi.add(posleZadnjeg)
            } catch (e: WSock.WSException) {
                throw GeminiSttException("Gemini Transcribe Live: ${e.message}", e.retryable,
                    spoji(*delovi.toTypedArray(), posleZadnjeg))
            } catch (e: GeminiSttException) {
                if (e.delimicno.isEmpty()) e.delimicno = spoji(*delovi.toTypedArray(), posleZadnjeg)
                throw e
            } finally {
                veza?.skloni(ws)
            }
        }
        return delovi.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").trim()
    }

    private fun streamWithPreview(
        ws: WSock,
        izvor: Izvor,
        posalji: (ByteArray) -> Unit,
        korak: Int,
        rate: Int,
        onUpdate: ((String) -> Unit)?,
        onFinal: ((String) -> Unit)?,
        onInterim: ((String) -> Unit)?,
    ): String {
        val delovi = mutableListOf<String>()
        var interim = ""
        val sent = AtomicBoolean(false)
        val finished = CountDownLatch(1)
        val error = AtomicReference<Exception?>(null)
        // (vreme slanja, zvuk): posle prekida ide ponovo sve od poslednje
        // promene teksta minus LIVE_PREKLOP_MS.
        val zvuk = ArrayDeque<Pair<Long, ByteArray>>()
        var zvukBajtova = 0
        var glasOdPoruke = 0L
        val granica = rate * LIVE_PONOVI_SEKUNDI * 2
        fun promenjeno() = synchronized(zvuk) {
            val od = System.currentTimeMillis() - LIVE_PREKLOP_MS
            while (zvuk.isNotEmpty() && zvuk.first().first < od) zvukBajtova -= zvuk.removeFirst().second.size
        }
        ws.setTimeout(500)

        fun prikazi() {
            val text = (delovi + interim).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (onUpdate != null) runCatching { onUpdate(text) }
        }

        thread(name = "gemini-live-preview", isDaemon = true) {
            var lastMessage = System.currentTimeMillis()
            try {
                while (true) {
                    val raw = try {
                        ws.recvText()
                    } catch (_: WSock.WSTimeout) {
                        if (!sent.get()) {
                            // Zastoj: mikrofon salje govor, a server cuti bez
                            // zatvaranja veze. Obnova ne gubi nista.
                            val glas = synchronized(zvuk) { glasOdPoruke }
                            if (glas >= zastojGlasMs && System.currentTimeMillis() - lastMessage >= zastojMs) {
                                throw GeminiSttException("Gemini Transcribe Live stalled (no response for ${zastojMs / 1000} s)", true)
                            }
                            continue
                        }
                        val waitMs = if (interim.isNotBlank()) LIVE_IDLE_MS else LIVE_QUIET_MS
                        if (System.currentTimeMillis() - lastMessage >= waitMs) {
                            if (delovi.isNotEmpty() || interim.isNotBlank()) break
                            throw GeminiSttException("Gemini Transcribe Live returned no transcript.", true)
                        }
                        continue
                    }
                    if (raw == null) {
                        // Zatvaranje pre kraja snimanja je prekid, ne kraj:
                        // ranije se ovde samo izlazilo, a zvuk je i dalje isao
                        // u zatvorenu vezu i vise nista se nije prepisivalo.
                        if (!sent.get() || ws.closeCode !in listOf(null, 1000) ||
                            (delovi.isEmpty() && interim.isBlank() && ws.closeReason.isNotEmpty())) {
                            throw GeminiSttException(zatvoreno(ws), prolazno(ws))
                        }
                        break
                    }
                    val message = JSONObject(raw)
                    if (message.has("error")) {
                        throw GeminiSttException(
                            "Live API: ${message.opt("error")?.toString()?.take(200)}", true
                        )
                    }
                    lastMessage = System.currentTimeMillis()
                    synchronized(zvuk) { glasOdPoruke = 0 }
                    val final = liveText(message)
                    if (final.isNotBlank()) {
                        promenjeno()
                        delovi.add(final)
                        interim = ""
                        if (onFinal != null) runCatching { onFinal(final) }
                        if (onInterim != null) runCatching { onInterim("") }
                        prikazi()
                    } else {
                        val temporary = liveInterim(message)
                        if (temporary.isNotBlank()) {
                            if (temporary != interim) promenjeno()
                            interim = temporary
                            if (onInterim != null) runCatching { onInterim(temporary) }
                            prikazi()
                        }
                    }
                }
            } catch (e: Exception) {
                error.set(e)
            } finally {
                finished.countDown()
            }
        }

        fun posaljiIZapamti(data: ByteArray) {
            posalji(data)
            if (data.isEmpty()) return
            synchronized(zvuk) {
                zvuk.addLast(System.currentTimeMillis() to data)
                zvukBajtova += data.size
                if (vrh(data) >= PRAG_GLASA) glasOdPoruke += data.size * 1000L / 2 / rate
                while (zvukBajtova > granica && zvuk.size > 1) zvukBajtova -= zvuk.removeFirst().second.size
            }
        }

        var remainder = ByteArray(0)
        try {
            while (true) {
                error.get()?.let { greska ->
                    izvor.vrati(remainder)
                    throw greska
                }
                val chunk = izvor.sledeci() ?: break
                if (chunk.isEmpty()) continue
                remainder += chunk
                val whole = remainder.size - (remainder.size % korak)
                if (whole > 0) {
                    try {
                        posaljiIZapamti(remainder.copyOfRange(0, whole))
                    } catch (e: WSock.WSException) {
                        izvor.vrati(remainder)
                        throw e
                    }
                    remainder = remainder.copyOfRange(whole, remainder.size)
                }
            }
            // Ostatak je govor i pamti se za obnovu; rep tisine se ne pamti.
            posaljiIZapamti(remainder)
            posalji(ByteArray((rate * LIVE_TAIL_SILENCE).toInt() * 2))
            ws.sendText(JSONObject().put(
                "realtimeInput", JSONObject().put("audioStreamEnd", true)
            ).toString())
            sent.set(true)
            if (!finished.await(
                    (LIVE_IDLE_MS + LIVE_QUIET_MS + 2_000).toLong(), TimeUnit.MILLISECONDS
                )) {
                throw GeminiSttException("Gemini Transcribe Live did not finish its response.", true)
            }
            error.get()?.let { throw it }
            if (interim.isNotBlank()) {
                delovi.add(interim)
                if (onFinal != null) runCatching { onFinal(interim) }
            }
            return delovi.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").trim()
        } catch (e: Exception) {
            // Prekid usred diktata: sve sto je vec stiglo putuje uz gresku.
            val greska = when (e) {
                is GeminiSttException -> e
                is WSock.WSException -> GeminiSttException("Gemini Transcribe Live: ${e.message}", e.retryable)
                else -> GeminiSttException("Gemini Transcribe Live: ${e.message}", true)
            }
            greska.delimicno = spoji(*delovi.toTypedArray(), interim)
            greska.potvrdjeno = spoji(*delovi.toTypedArray())
            greska.nepotvrdjenZvuk = synchronized(zvuk) {
                val out = java.io.ByteArrayOutputStream()
                zvuk.forEach { out.write(it.second) }
                out.toByteArray()
            }
            throw greska
        } finally {
            sent.set(true)
        }
    }

    /**
     * Deo prepisa celog snimka koji dolazi posle vec prikazanog teksta
     * (isto kao `nastavak.ostatak`). Ako se kraj prikaza ne nadje, vraca se
     * ceo prepis: bolje dvaput isti tekst u clipboard-u nego izgubljen deo.
     */
    fun ostatak(vec: String, ceo: String): String {
        val a = vec.trim().split(Regex("\\s+")).map(::norm).filter { it.isNotEmpty() }
        val reci = ceo.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val b = reci.map(::norm)
        if (a.isEmpty()) return reci.joinToString(" ")
        for (k in minOf(6, a.size) downTo 2) {
            val rep = a.takeLast(k)
            for (i in b.size - k downTo 0) {
                if (b.subList(i, i + k) == rep) return reci.drop(i + k).joinToString(" ")
            }
        }
        return reci.joinToString(" ")
    }

    /** Gotov snimak — zvuk se salje odjednom, posle Stop-a. */
    fun recognize(pcm: ByteArray, cfg: Config, veza: LiveVeza? = null): String {
        if (pcm.isEmpty()) return ""
        if (pcm.size < MIN_AUDIO_BYTES) {
            throw GeminiSttException("The recording is too short for Gemini Transcribe.", false)
        }
        var poslato = false
        return recognizeStream(cfg, veza = veza) { if (poslato) null else pcm.also { poslato = true } }
    }

    /**
     * Lokalna pravila. Endpoint za `sr-RS` vraca CIRILICU, i to nedosledno —
     * izmereno u istom diktatu i „тест тест" i „Test test". Aplikacija je
     * latinicna, pa se pismo poravnava pre svega ostalog.
     */
    fun postProcess(text: String, cfg: Config): String {
        var out = OpenAiTranscription.toLatin(text).trim()
        if (out.isNotEmpty()) out = TextPolish.applyBlocks(out, cfg)
        return if (out.isNotEmpty() && cfg.trailingSpace) "$out " else out
    }
}
