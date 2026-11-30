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
 * Prva poruka je JSON podešavanje (sa ključem), pa binarni PCM komadi, a
 * prazna poruka označava kraj zvuka. Server vraća `tokens` i na kraju
 * `finished: true`. Ključ korisnik upisuje u aplikaciji.
 */
object SonioxStt {
    class SonioxException(message: String, val retryable: Boolean = true) : Exception(message)

    const val WS_ENDPOINT = "wss://stt-rt.soniox.com/transcribe-websocket"
    const val MODEL = "stt-rt-v6"
    private const val KRAJ_ROK_MS = 15_000L
    /** Soniox dozvoljava 500-3000 ms, podrazumevano 2000. */
    const val MAX_ENDPOINT_DELAY_MS = 500

    fun enabled(cfg: Config): Boolean = cfg.transcriptionProvider == "soniox"

    fun setup(key: String, rate: Int): JSONObject = JSONObject()
        .put("api_key", key)
        .put("model", MODEL)
        .put("audio_format", "pcm_s16le")
        .put("sample_rate", rate)
        .put("num_channels", 1)
        .put("language_hints", JSONArray().put("sr"))
        // Na pauzi server odmah proglasi sve konacnim (token <end>); isto kao Mac (1.95).
        .put("enable_endpoint_detection", true)
        .put("max_endpoint_delay_ms", MAX_ENDPOINT_DELAY_MS)

    /** Tekst tokena bez kontrolnih (<end>, <fin>). */
    fun tekst(tokeni: List<JSONObject>): String =
        tokeni.map { it.optString("text") }.filterNot { it.startsWith("<") }.joinToString("")

    /**
     * Soniox uzivo sa pauzom (1.104), isto kao `sonioxstt.recognize_live_stream`
     * na Macu: pauza zatvara vezu, jer Soniox naplacuje celo trajanje otvorene
     * sesije i kad nema zvuka. Prvi zvuk posle pauze otvara novu vezu, a tekst
     * se nastavlja na prethodni. `komadi` vraca prazan niz dok nema zvuka.
     */
    fun recognizeStream(
        cfg: Config,
        onUpdate: ((String) -> Unit)? = null,
        veza: AtomicReference<WSock?>? = null,
        pauzirano: (() -> Boolean)? = null,
        komadi: () -> ByteArray?,
    ): String {
        if (pauzirano == null) return jednaVeza(cfg, onUpdate, veza, komadi)
        return podeliPoPauzama(pauzirano, komadi, onUpdate) { prikaz, deo ->
            jednaVeza(cfg, prikaz, veza, deo)
        }
    }

    internal fun spoji(delovi: List<String>, tekst: String = ""): String =
        (delovi + tekst.trim()).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * Deli tok na veze po pauzama. [veza] dobija komade jedne veze i vraca
     * njen tekst; prikaz joj se daje vec spojen sa ranijim delovima.
     */
    internal fun podeliPoPauzama(
        pauzirano: () -> Boolean,
        komadi: () -> ByteArray?,
        onUpdate: ((String) -> Unit)?,
        veza: (((String) -> Unit)?, () -> ByteArray?) -> String,
    ): String {
        val delovi = mutableListOf<String>()
        var kraj = false
        while (!kraj) {
            var prvi: ByteArray? = null
            while (true) {
                val k = komadi() ?: break
                if (k.isNotEmpty() && !pauzirano()) { prvi = k; break }
            }
            val pocetni = prvi ?: break
            var dat = false
            var gotovo = false
            val deo: () -> ByteArray? = deo@{
                if (!dat) { dat = true; return@deo pocetni }
                if (gotovo) return@deo null
                if (pauzirano()) { gotovo = true; return@deo null }
                val k = komadi()
                if (k == null) { kraj = true; gotovo = true }
                k
            }
            val prikaz = onUpdate?.let { u -> { t: String -> u(spoji(delovi, t)) } }
            val tekst = veza(prikaz, deo)
            if (tekst.isNotBlank()) delovi += tekst.trim()
        }
        return spoji(delovi)
    }

    private fun jednaVeza(
        cfg: Config,
        onUpdate: ((String) -> Unit)?,
        veza: AtomicReference<WSock?>?,
        komadi: () -> ByteArray?,
    ): String {
        val key = cfg.sonioxApiKey.trim()
        if (key.isEmpty()) throw SonioxException("Soniox API ključ nije podešen", retryable = false)
        val konacni = mutableListOf<JSONObject>()
        var privremeni = listOf<JSONObject>()
        val poslato = AtomicBoolean(false)
        val kraj = AtomicBoolean(false)
        val greska = AtomicReference<Exception?>(null)

        WSock(WS_ENDPOINT, 20_000).use { ws ->
            veza?.set(ws)
            try {
                ws.connect()
                ws.sendText(setup(key, cfg.sampleRate).toString())
                ws.setTimeout(500)
                val citac = thread(name = "soniox-citac") {
                    var rok = 0L
                    try {
                        while (true) {
                            if (poslato.get() && rok == 0L) rok = System.currentTimeMillis() + KRAJ_ROK_MS
                            if (rok != 0L && System.currentTimeMillis() > rok) break
                            val poruka = try {
                                ws.recvText()
                            } catch (_: WSock.WSTimeout) {
                                continue
                            } ?: break
                            val o = JSONObject(poruka)
                            if (o.has("error_code") || o.has("error_message")) {
                                val kod = o.optInt("error_code")
                                throw SonioxException(
                                    "Soniox $kod: ${o.optString("error_message").take(200)}",
                                    retryable = kod !in setOf(400, 401, 402, 403),
                                )
                            }
                            val niz = o.optJSONArray("tokens")
                            if (niz != null && niz.length() > 0) {
                                val tokeni = (0 until niz.length()).map { niz.getJSONObject(it) }
                                synchronized(konacni) {
                                    konacni += tokeni.filter { it.optBoolean("is_final") }
                                    privremeni = tokeni.filterNot { it.optBoolean("is_final") }
                                }
                                val prikaz = synchronized(konacni) { tekst(konacni) + tekst(privremeni) }
                                if (onUpdate != null) runCatching { onUpdate(prikaz.trim()) }
                            }
                            if (o.optBoolean("finished")) { kraj.set(true); break }
                        }
                    } catch (e: Exception) {
                        greska.set(e)
                    }
                }
                try {
                    while (greska.get() == null) {
                        val komad = komadi() ?: break
                        if (komad.isNotEmpty()) ws.sendBinary(komad)
                    }
                    if (greska.get() == null) ws.sendText("")
                } finally {
                    poslato.set(true)
                }
                citac.join(KRAJ_ROK_MS + 2_000)
            } catch (e: WSock.WSException) {
                throw SonioxException("Soniox: ${e.message}", e.retryable)
            } finally {
                veza?.set(null)
            }
        }
        greska.get()?.let {
            if (it is SonioxException) throw it
            throw SonioxException("Soniox: ${it.message}")
        }
        return synchronized(konacni) {
            (tekst(konacni) + if (kraj.get()) "" else tekst(privremeni)).trim()
        }
    }

    /** Ceo snimak odjednom (sistemski servis za prepoznavanje, tastatura). */
    fun recognize(pcm: ByteArray, cfg: Config): String {
        var i = 0
        val korak = 3200
        return recognizeStream(cfg) {
            if (i >= pcm.size) null else pcm.copyOfRange(i, minOf(pcm.size, i + korak)).also { i += korak }
        }
    }
}
