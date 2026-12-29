package studio.room211.diktat

import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config as Okruzenje
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 1.119: obican Stop je jedna veza, bez drugog slanja i bez rezervnog prepisa,
 * a stvaran pad i dalje cuva tekst. Ide kroz ceo `DictationService`.
 */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class StopUzivoTest {
    private enum class Veza { RADI, PADNE_U_TOKU, PADNE_NA_KRAJU, ODBIJA, CUTI }

    /**
     * Ponasa se kao pravi serveri. Soniox (izmereno 29.12.2026): posle prazne
     * poruke stize ostatak, `finished`, pa CLOSE 1000. Gemini: posle
     * `audioStreamEnd` konacan prepis za 0,4 s, pa jos dve poruke bez teksta, a
     * veza ostaje otvorena (izmereno 29.12.2026, 14 s bez CLOSE).
     */
    private class Server(private val soniox: Boolean, private vararg val veze: Veza) {
        val uho = ServerSocket(0)
        val url = "ws://127.0.0.1:${uho.localPort}/"
        val zvuk = CopyOnWriteArrayList<Long>()
        private val otvorene = CopyOnWriteArrayList<Socket>()

        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { uho.accept() }.getOrNull() ?: break
                    otvorene += s
                    val i = zvuk.size
                    zvuk += 0L
                    thread(isDaemon = true) {
                        runCatching { s.use { posluzi(it, i, veze.getOrElse(i) { Veza.RADI }) } }
                    }
                }
            }
        }

        fun ugasi() { uho.close(); otvorene.forEach { runCatching { it.close() } } }

        private fun InputStream.tacno(n: Int) = ByteArray(n).also {
            var i = 0
            while (i < n) { val k = read(it, i, n - i); check(k > 0); i += k }
        }

        private fun posluzi(s: Socket, i: Int, v: Veza) {
            val ul = s.getInputStream().buffered()
            val iz: OutputStream = s.getOutputStream()
            val glava = StringBuilder()
            while (!glava.endsWith("\r\n\r\n")) glava.append(ul.tacno(1)[0].toInt().toChar())
            val kljuc = Regex("Sec-WebSocket-Key: (.*)\r\n").find(glava)!!.groupValues[1]
            iz.write("HTTP/1.1 101 OK\r\nSec-WebSocket-Accept: ${WSock.accept(kljuc)}\r\n\r\n".toByteArray())
            if (v == Veza.ODBIJA) return
            fun posalji(t: String) {
                val d = t.toByteArray()
                iz.write(byteArrayOf(0x81.toByte(), 126, (d.size shr 8).toByte(), d.size.toByte()) + d)
                iz.flush()
            }
            fun prepis(t: String, konacan: Boolean) = posalji(
                if (soniox) """{"tokens":[{"text":"$t","start_ms":0,"end_ms":100,"is_final":$konacan}]}"""
                else """{"serverContent":{"${if (konacan) "inputTranscription" else "interimInputTranscription"}":{"text":"$t"}}}""")
            var komada = 0
            while (true) {
                val h = ul.tacno(2)
                var n = (h[1].toInt() and 0x7F).toLong()
                val vise = when (n) { 126L -> 2; 127L -> 8; else -> 0 }
                if (vise > 0) n = ul.tacno(vise).fold(0L) { z, b -> (z shl 8) or (b.toLong() and 0xFF) }
                val maska = ul.tacno(4)
                val d = WSock.mask(ul.tacno(n.toInt()), maska)
                val op = h[0].toInt() and 0x0F
                if (op == WSock.OP_CLOSE) return
                val poruka = if (op == WSock.OP_TEXT && d.isNotEmpty()) JSONObject(String(d)) else null
                val ulaz = poruka?.optJSONObject("realtimeInput")
                val audio = ulaz?.optJSONObject("audio")?.getString("data")
                if (poruka?.has("setup") == true) posalji("""{"setupComplete":{}}""")
                if (op == WSock.OP_BINARY || audio != null) {
                    zvuk[i] += (audio?.let { java.util.Base64.getDecoder().decode(it).size } ?: d.size).toLong()
                    komada++
                    if (v == Veza.CUTI) continue
                    if (komada == 5) prepis("jedan dva", false)
                    if (v == Veza.PADNE_U_TOKU && komada == 12) return
                }
                val kraj = if (soniox) op == WSock.OP_TEXT && d.isEmpty()
                    else ulaz?.optBoolean("audioStreamEnd") == true
                if (!kraj || v == Veza.CUTI) continue
                if (v == Veza.PADNE_NA_KRAJU) return
                Thread.sleep(150)
                prepis("jedan dva tri", true)
                if (soniox) {
                    posalji("""{"tokens":[],"finished":true}""")
                    iz.write(byteArrayOf(0x88.toByte(), 2, 3, 0xE8.toByte())); iz.flush()
                    return
                }
                posalji("""{"serverContent":{"generationComplete":true}}""")
                posalji("""{"serverContent":{},"voiceActivity":{}}""")
            }
        }
    }

    private class LazniMikrofon : Mikrofon {
        override val komad = 3200
        @Volatile var dao = 0
        @Volatile var pusten = false
        private val ton = ByteArray(komad) { if (it % 2 == 1) (if (it % 4 == 1) 0x20 else -0x20) else 0 }
        override fun pokreni() {}
        override fun zaustavi() {}
        override fun citaj(bafer: ByteArray): Int {
            Thread.sleep(20); ton.copyInto(bafer); dao += komad; return komad
        }
        override fun pusti() { pusten = true }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val cfg = Config(app)
    private val redovi = CopyOnWriteArrayList<String>()
    private val staroUpisi = Potrosnja.upisi
    private val stariMikrofon = DictationService.otvoriMikrofon
    private lateinit var mikrofon: LazniMikrofon
    private lateinit var servis: ServiceController<DictationService>
    private lateinit var gemini: Server
    private lateinit var soniox: Server
    private val clipboard = CopyOnWriteArrayList<String>()

    @Before
    fun pre() {
        Potrosnja.upisi = { redovi += it }
        DictationService.otvoriMikrofon = { LazniMikrofon().also { mikrofon = it } }
        GeminiStt.obnovaPauzaMs = 0
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = {
            object : OggOpus.Koder {
                override fun koduj(pcm: ByteArray) =
                    List(maxOf(1, (pcm.size + 639) / 640)) { ByteArray(40) { 1 } }
                override fun zatvori() {}
            }
        }
        cfg.sonioxApiKey = "x"; cfg.polishApiKey = "x"
        val c = app.getSystemService(ClipboardManager::class.java)
        c.addPrimaryClipChangedListener { clipboard += c.primaryClip!!.getItemAt(0).text.toString().trim() }
    }

    @After
    fun posle() {
        runCatching { komanda(DictationService.ACTION_RESET); servis.destroy() }
        gemini.ugasi(); soniox.ugasi()
        Potrosnja.upisi = staroUpisi
        DictationService.otvoriMikrofon = stariMikrofon
        GeminiStt.obnovaPauzaMs = 500
        GeminiStt.endpoint = GeminiStt.WS_ENDPOINT
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
        SonioxStt.noviKoder = OggOpus::sistemski
        SonioxStt.kompresijaRadi = true
    }

    private fun cekaj(sta: String, ms: Long = 8_000, uslov: () -> Boolean) {
        val kraj = System.currentTimeMillis() + ms
        while (!uslov()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("isteklo: $sta; redovi=$redovi clipboard=$clipboard istorija=${cfg.history()}",
                System.currentTimeMillis() < kraj)
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun komanda(radnja: String) =
        servis.get().onStartCommand(Intent(app, DictationService::class.java).setAction(radnja), 0, 1)

    private fun kreni(usluga: String, g: Server, s: Server) {
        cfg.transcriptionProvider = usluga
        gemini = g; soniox = s
        GeminiStt.endpoint = g.url; SonioxStt.endpoint = s.url
        servis = Robolectric.buildService(DictationService::class.java).create()
        komanda(DictationService.ACTION_START)
        assertTrue(DictationService.isRecording)
    }

    private val prikaz get() = Config(app).nedovrseniPrepis
    private fun red(i: Int) = redovi[i].split(" ").filter { "=" in it }
        .associate { it.substringBefore("=") to it.substringAfter("=") }

    /** Kratko sacekaj da se vidi da li posle kraja krece jos nesto. */
    private fun jos() { val t = System.currentTimeMillis() + 700; cekaj("mir") { System.currentTimeMillis() > t } }

    private fun obicanStop(usluga: String) {
        kreni(usluga, Server(false), Server(true))
        cekaj("prikaz") { prikaz == "jedan dva" && mikrofon.dao > 12 * 3200 }
        komanda(DictationService.ACTION_STOP)
        assertTrue("mikrofon mora odmah da stane", mikrofon.pusten)
        servis.destroy()                    // sistem gasi servis cim je diktat gotov
        cekaj("red u dnevniku") { redovi.isNotEmpty() }
        jos()
        val (moj, drugi) = if (usluga == "soniox") soniox to gemini else gemini to soniox
        assertEquals("jedna veza", 1, moj.zvuk.size)
        assertEquals("drugi servis se ne zove", 0, drugi.zvuk.size)
        assertEquals(1, redovi.size)
        println("MERENJE $usluga mikrofon=${mikrofon.dao} ${redovi[0]}")
        assertEquals(listOf("ok", "1", "diktat"), listOf("ishod", "veza", "vrsta").map { red(0)[it] })
        assertEquals("ceo snimljen zvuk je poslat", mikrofon.dao.toString(), red(0)["pcm"])
        if (usluga != "soniox") assertEquals(mikrofon.dao + 64_000L, moj.zvuk[0])
        // Bez polja za unos tekst sa trake ide u clipboard, i samo on.
        assertEquals(listOf("jedan dva"), clipboard.toList())
        // Rec izgovorena uz Stop nije izgubljena: istorija, jedan unos.
        assertEquals(listOf("jedan dva tri"), cfg.history())
    }

    @Test fun obicanStopGemini() = obicanStop("gemini_live")
    @Test fun obicanStopSoniox() = obicanStop("soniox")

    private fun padPreStopa(usluga: String) {
        // Gemini se obnavlja sam; kad i obnova padne, ceo zvuk ide drugim putem.
        val lose = Array(4) { if (it == 0) Veza.PADNE_U_TOKU else Veza.ODBIJA }
        if (usluga == "soniox") kreni(usluga, Server(false), Server(true, *lose))
        else kreni(usluga, Server(false, *lose), Server(true))
        val moj = if (usluga == "soniox") soniox else gemini
        cekaj("pad") { moj.zvuk.size == (if (usluga == "soniox") 1 else 4) && mikrofon.dao > 40 * 3200 }
        assertTrue("mikrofon ne staje na padu", DictationService.isRecording)
        komanda(DictationService.ACTION_STOP)
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        assertEquals("greska", red(0)["ishod"])
        assertEquals(1, redovi.count { "vrsta=rezerva" in it })
        assertEquals("ceo zvuk ide u rezervu", mikrofon.dao.toString(), red(1)["pcm"])
        assertEquals(listOf("jedan dva", "tri"), clipboard.toList())
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test fun padPreStopaGemini() = padPreStopa("gemini_live")
    @Test fun padPreStopaSoniox() = padPreStopa("soniox")

    @Test
    fun prolazanPadGeminiSeObnoviBezRezerve() {
        kreni("gemini_live", Server(false, Veza.PADNE_U_TOKU), Server(true))
        cekaj("obnova") { gemini.zvuk.size == 2 && gemini.zvuk[1] > 8 * 3200 }
        komanda(DictationService.ACTION_STOP)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        assertEquals(1, redovi.size)
        assertEquals(listOf("ok", "2"), listOf("ishod", "veza").map { red(0)[it] })
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test
    fun padNaStopGemini() {
        kreni("gemini_live", Server(false, Veza.PADNE_NA_KRAJU), Server(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        // Stvaran pad posle Stop-a: obnova je dovoljna, rezerva ne treba.
        assertEquals(listOf("2", "ok"), listOf("veza", "ishod").map { red(0)[it] })
        assertEquals(listOf("jedan dva"), clipboard.toList())
        assertEquals(listOf("jedan dva tri"), cfg.history())
    }

    @Test
    fun padNaStopSoniox() {
        kreni("soniox", Server(false), Server(true, Veza.PADNE_NA_KRAJU))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        assertEquals("greska", red(0)["ishod"])
        assertEquals(1, gemini.zvuk.size)
        assertEquals(listOf("jedan dva", "tri"), clipboard.toList())
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test
    fun vezaKojaStojiPosleStopaSePrekidaIIdeURezervu() {
        DictationService.krajRokMs = 30_000L
        kreni("soniox", Server(false), Server(true, Veza.CUTI))
        cekaj("zvuk") { mikrofon.dao > 12 * 3200 }
        komanda(DictationService.ACTION_STOP)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(31))
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        // Nista nije bilo na traci, pa je ovo jedini primerak teksta.
        assertEquals(listOf("jedan dva tri"), clipboard.toList())
    }

    private fun otkaz(usluga: String) {
        kreni(usluga, Server(false), Server(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_RESET)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        assertEquals(1, redovi.size)
        assertEquals(listOf("otkazano", "1"), listOf("ishod", "veza").map { red(0)[it] })
        assertEquals(1, gemini.zvuk.size + soniox.zvuk.size)
        assertEquals(listOf("jedan dva"), clipboard.toList())
    }

    @Test fun otkazGemini() = otkaz("gemini_live")
    @Test fun otkazSoniox() = otkaz("soniox")

    @Test
    fun novDiktatOdmahPosleStopaImaSvojuVezu() {
        kreni("soniox", Server(false), Server(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        komanda(DictationService.ACTION_START)
        assertTrue(DictationService.isRecording)
        cekaj("prvi gotov") { redovi.isNotEmpty() }
        cekaj("drugi prikaz") { prikaz == "jedan dva" }
        assertTrue("kraj prvog ne gasi drugi", DictationService.isRecording && !mikrofon.pusten)
        komanda(DictationService.ACTION_STOP)
        cekaj("drugi gotov") { redovi.size == 2 }
        jos()
        assertEquals(2, soniox.zvuk.size)
        assertEquals(0, gemini.zvuk.size)
        assertTrue(redovi.all { "ishod=ok" in it && "veza=1" in it })
        assertFalse(clipboard.any { "tri" in it })
    }
}
