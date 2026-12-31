package studio.room211.diktat

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Soniox `stt-rt-v6` uživo, preko WebSocket-a. Prevod `dictate/sonioxstt.py`;
 * ako se logika menja, menja se na oba mesta.
 *
 * Zvuk ide kao Ogg/Opus ([OggOpus]) kad je `compressAudio` uključen. Ako koder
 * zakaže ili server odbije format, otvara se nova veza sa PCM-om i ponovo šalje
 * zvuk od poslednje potvrđene reči, pa se tekst ne gubi.
 *
 * Prva poruka je JSON podešavanje (sa ključem), pa binarni komadi zvuka, a
 * prazna poruka označava kraj zvuka. Server vraća `tokens` i na kraju
 * `finished: true`. Ključ korisnik upisuje u aplikaciji.
 */
object SonioxStt {
    class SonioxException(message: String, val retryable: Boolean = true) : Exception(message) {
        /** Tekst koji je stigao pre prekida; greska ga nikad ne odbacuje. */
        var delimicno: String = ""
    }

    const val WS_ENDPOINT = "wss://stt-rt.soniox.com/transcribe-websocket"
    const val MODEL = "stt-rt-v6"
    /** Koliko se posle kraja zvuka ceka od POSLEDNJE poruke servera (kao Mac, 1.120). */
    internal var krajRokMs = 15_000L
    /** Soniox dozvoljava 500-3000 ms, podrazumevano 2000. */
    const val MAX_ENDPOINT_DELAY_MS = 500

    fun enabled(cfg: Config): Boolean = cfg.transcriptionProvider == "soniox"

    /** Prazan prepis kompresovanog zvuka u kome jasno ima govora: proba se PCM. */
    private const val GOVOR_VRH = 0.10
    private const val GOVOR_SEKUNDI = 1

    /** Postaje false kad kompresija zakaze a PCM uspe; vazi dok proces radi. */
    @Volatile internal var kompresijaRadi = true

    /** U testu se menjaju server i koder. */
    internal var endpoint = WS_ENDPOINT
    internal var noviKoder: (Int) -> OggOpus.Koder = OggOpus::sistemski

    /** Interni znak: nastavi istim diktatom preko PCM-a. */
    private class KompresijaPala(message: String) : Exception(message)

    fun setup(key: String, rate: Int, kompresija: Boolean = false): JSONObject = JSONObject()
        .put("api_key", key)
        .put("model", MODEL)
        .apply {
            // Ogg nosi broj uzoraka i kanala u svom zaglavlju.
            if (kompresija) put("audio_format", "ogg")
            else put("audio_format", "pcm_s16le").put("sample_rate", rate).put("num_channels", 1)
        }
        .put("language_hints", JSONArray().put("sr"))
        // Na pauzi server odmah proglasi sve konacnim (token <end>); isto kao Mac (1.95).
        .put("enable_endpoint_detection", true)
        .put("max_endpoint_delay_ms", MAX_ENDPOINT_DELAY_MS)

    /** Tekst tokena bez kontrolnih (<end>, <fin>). */
    fun tekst(tokeni: List<JSONObject>): String =
        tokeni.map { it.optString("text") }.filterNot { it.startsWith("<") }.joinToString("")

    /** Izvor PCM-a koji čuva zvuk bez potvrđenog prepisa. */
    internal class Pamti(private val komadi: () -> ByteArray?, rate: Int) {
        private val bajtaMs = rate * 2 / 1000
        private val delovi = ArrayDeque<ByteArray>()
        private var pocetak = 0L          // bajt od kog počinje prvi sačuvan komad

        fun sledeci(): ByteArray? = komadi()?.also {
            if (it.isNotEmpty()) synchronized(delovi) { delovi.addLast(it) }
        }

        /** Zvuk pre `ms` ima konačan prepis; brišu se samo celi komadi. */
        fun potvrdjeno(ms: Long) = synchronized(delovi) {
            while (delovi.isNotEmpty() && pocetak + delovi.first().size <= ms * bajtaMs) {
                pocetak += delovi.removeFirst().size
            }
        }

        fun ostatak(ms: Long = 0): ByteArray = synchronized(delovi) {
            val out = java.io.ByteArrayOutputStream()
            delovi.forEach { out.write(it) }
            val sve = out.toByteArray()
            sve.copyOfRange((ms * bajtaMs - pocetak).coerceIn(0L, sve.size.toLong()).toInt(), sve.size)
        }

        /** Nepotvrđen zvuk u komadima od 100 ms, pa ono što mikrofon još daje. */
        fun nastavi(ms: Long): () -> ByteArray? {
            val zvuk = ostatak(ms)
            val korak = bajtaMs * 100
            var i = 0
            return {
                if (i < zvuk.size) zvuk.copyOfRange(i, minOf(zvuk.size, i + korak)).also { i += korak }
                else komadi()
            }
        }
    }

    /**
     * Koliko konačnih tokena ostaje i od koje ms zvuk ide ponovo. Poslednja reč
     * se šalje cela iznova ako server nije zatvorio segment (`<end>`), jer reč
     * ume da stigne u više tokena.
     */
    internal fun granica(konacni: List<JSONObject>): Pair<Int, Long> {
        if (konacni.isEmpty()) return 0 to 0L
        if (konacni.last().optString("text").startsWith("<")) {
            // Kontrolni token nosi vreme 0, pa se gledaju samo prave reči.
            return konacni.size to konacni.maxOf { it.optLong("end_ms") }
        }
        val i = konacni.indexOfLast { it.optString("text").startsWith(" ") }
        if (i < 0 || !konacni[i].has("start_ms")) return 0 to 0L
        return i to maxOf(0L, konacni[i].optLong("start_ms") - 100)
    }

    private fun otvoriTok(cfg: Config): OggOpus.Tok? {
        if (!kompresijaRadi || !cfg.compressAudio) return null
        return runCatching { OggOpus.Tok(noviKoder(cfg.sampleRate), cfg.sampleRate) }
            .onFailure { Potrosnja.pad() }.getOrNull()
    }

    /**
     * Soniox uzivo; `komadi` vraca prazan niz dok nema zvuka, null na kraju.
     * Vraca tekst samo posle `finished`. Sve drugo je prekid (1.122): greska, sa
     * onim sto je dotad stiglo u `delimicno`.
     */
    fun recognizeStream(
        cfg: Config,
        onUpdate: ((String) -> Unit)? = null,
        veza: LiveVeza? = null,
        onStable: ((String) -> Unit)? = null,
        komadi: () -> ByteArray?,
    ): String {
        val key = cfg.sonioxApiKey.trim()
        if (key.isEmpty()) throw SonioxException("Soniox API key is missing", retryable = false)
        val rate = cfg.sampleRate
        val konacni = mutableListOf<JSONObject>()
        val tok = otvoriTok(cfg)
            ?: return jednaVeza(key, rate, onUpdate, veza, konacni, null, null, onStable, komadi)
        val izvor = Pamti(komadi, rate)
        try {
            val tekst = jednaVeza(key, rate, onUpdate, veza, konacni, tok, izvor::potvrdjeno, onStable, izvor::sledeci)
            if (tekst.isNotEmpty()) return tekst
            val zvuk = izvor.ostatak()
            if (zvuk.size < GOVOR_SEKUNDI * rate * 2 || GeminiStt.vrh(zvuk) < GOVOR_VRH) return tekst
        } catch (_: KompresijaPala) {
            // Nastavlja se ispod, istim zvukom.
        } finally {
            tok.zatvori()
        }

        Potrosnja.pad()
        val (ostaje, od) = granica(konacni)
        val pre = tekst(konacni.take(ostaje)).trim()
        fun spoji(novo: String) = "$pre ${novo.trim()}".trim()
        val prikaz: ((String) -> Unit)? = onUpdate?.let { cb -> { t -> cb(spoji(t)) } }
        // Upis tokom govora se nastavlja i posle obnove (1.132).
        val stabilno: ((String) -> Unit)? = onStable?.let { cb -> { t -> cb("$pre $t".trimStart()) } }
        val ceo = try {
            spoji(jednaVeza(key, rate, prikaz, veza, mutableListOf(), null, null, stabilno, izvor.nastavi(od)))
        } catch (e: SonioxException) {
            e.delimicno = spoji(e.delimicno)
            throw e
        }
        // Tek kad PCM uspe zna se da je kriva kompresija, a ne kljuc ili mreza.
        if (ceo.isNotEmpty()) kompresijaRadi = false
        return ceo
    }

    /** Jedna WebSocket veza; `tok` je Opus koder ili null za PCM. */
    private fun jednaVeza(
        key: String,
        rate: Int,
        onUpdate: ((String) -> Unit)?,
        veza: LiveVeza?,
        konacni: MutableList<JSONObject>,
        tok: OggOpus.Tok?,
        onPotvrdjeno: ((Long) -> Unit)?,
        onStable: ((String) -> Unit)?,
        komadi: () -> ByteArray?,
    ): String {
        val oblik = if (tok == null) "pcm" else "ogg-opus"
        var privremeni = listOf<JSONObject>()
        val poslato = AtomicBoolean(false)
        val greska = AtomicReference<Exception?>(null)
        fun prekid(e: SonioxException) = e.apply {
            delimicno = synchronized(konacni) { tekst(konacni) + tekst(privremeni) }.trim()
        }

        var povezanOd: Long? = null
        WSock(endpoint, 20_000).use { ws ->
            veza?.postavi(ws)
            try {
                ws.connect()
                povezanOd = System.nanoTime()
                ws.sendText(setup(key, rate, tok != null).toString())
                ws.setTimeout(500)
                val citac = thread(name = "soniox-citac") {
                    var rok = 0L
                    try {
                        while (true) {
                            if (poslato.get() && rok == 0L) rok = System.currentTimeMillis() + krajRokMs
                            if (rok != 0L && System.currentTimeMillis() > rok) {
                                throw SonioxException("Soniox did not finish the transcript (no response for ${krajRokMs / 1000} s)")
                            }
                            val poruka = try {
                                ws.recvText()
                            } catch (_: WSock.WSTimeout) {
                                continue
                            } ?: throw SonioxException(
                                "Soniox closed the connection before the transcript ended (${ws.closeCode ?: "no code"})")
                            rok = 0L        // server jos radi
                            val o = JSONObject(poruka)
                            if (o.has("error_code") || o.has("error_message")) {
                                val kod = o.optInt("error_code")
                                if (tok != null && kod in setOf(400, 415, 422)) {
                                    throw KompresijaPala("server $kod")
                                }
                                throw SonioxException(
                                    "Soniox $kod: ${o.optString("error_message").take(200)}",
                                    retryable = kod !in setOf(400, 401, 402, 403),
                                )
                            }
                            val niz = o.optJSONArray("tokens")
                            if (niz != null && niz.length() > 0) {
                                val tokeni = (0 until niz.length()).map { niz.getJSONObject(it) }
                                synchronized(konacni) {
                                    val novi = tokeni.filter { it.optBoolean("is_final") }
                                    konacni += novi
                                    if (novi.isNotEmpty()) onPotvrdjeno?.invoke(granica(konacni).second)
                                    privremeni = tokeni.filterNot { it.optBoolean("is_final") }
                                }
                                val prikaz = synchronized(konacni) { tekst(konacni) + tekst(privremeni) }
                                if (onStable != null && tokeni.any { it.optBoolean("is_final") }) {
                                    // Razmak na kraju: segment je zatvoren, pa je i poslednja rec cela.
                                    val stabilno = synchronized(konacni) {
                                        tekst(konacni).trim() + if (konacni.last().optString("text").startsWith("<")) " " else ""
                                    }
                                    runCatching { onStable(stabilno) }
                                }
                                if (onUpdate != null) runCatching { onUpdate(prikaz.trim()) }
                            }
                            if (o.optBoolean("finished")) break
                        }
                    } catch (e: Exception) {
                        greska.set(e)
                    }
                }
                try {
                    while (greska.get() == null) {
                        val komad = komadi() ?: break
                        val zvuk = if (tok != null && komad.isNotEmpty()) tok.dodaj(komad) else komad
                        if (zvuk.isNotEmpty()) {
                            ws.sendBinary(zvuk)
                            Potrosnja.zvuk(oblik, zvuk.size)
                        }
                    }
                    if (greska.get() == null) {
                        if (tok != null) {
                            val rep = tok.kraj()
                            ws.sendBinary(rep)
                            Potrosnja.zvuk(oblik, rep.size)
                        }
                        ws.sendText("")
                    }
                } catch (e: WSock.WSException) {
                    // Razlog zatvaranja je mozda vec stigao; daj citacu da ga vidi.
                    poslato.set(true)
                    citac.join(1_000)
                    throw e
                } catch (e: OggOpus.Greska) {
                    // Citac ne sme da menja `konacni` posle nastavka preko PCM-a.
                    poslato.set(true)
                    citac.join(1_000)
                    throw e
                } finally {
                    poslato.set(true)
                }
                citac.join()    // zavrsi se sam, najkasnije krajRokMs posle poslednje poruke
            } catch (e: OggOpus.Greska) {
                throw KompresijaPala(e.message ?: "koder")
            } catch (e: WSock.WSException) {
                (greska.get() as? KompresijaPala)?.let { throw it }
                throw prekid(SonioxException("Soniox: ${e.message}", e.retryable))
            } finally {
                povezanOd?.let { Potrosnja.tekuci()?.trajanjeVeze((System.nanoTime() - it) / 1_000_000) }
                veza?.skloni(ws)
            }
        }
        greska.get()?.let {
            if (it is KompresijaPala) throw it
            throw prekid(it as? SonioxException ?: SonioxException("Soniox: ${it.message}"))
        }
        return synchronized(konacni) { tekst(konacni) }.trim()
    }

    /** Ceo snimak odjednom (sistemski servis za prepoznavanje, tastatura). */
    fun recognize(pcm: ByteArray, cfg: Config, veza: LiveVeza? = null): String {
        var i = 0
        val korak = 3200
        return recognizeStream(cfg, veza = veza) {
            if (i >= pcm.size) null else pcm.copyOfRange(i, minOf(pcm.size, i + korak)).also { i += korak }
        }
    }
}
