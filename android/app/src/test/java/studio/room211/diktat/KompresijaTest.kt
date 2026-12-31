package studio.room211.diktat

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Kompresija zvuka (1.116): Opus ka Sonioxu i povratak na PCM. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class KompresijaTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val cfg = Config(ctx).apply { sonioxApiKey = "x"; transcriptionProvider = "soniox" }
    private val govor = ByteArray(3200) { if (it % 2 == 1) (if (it % 4 == 1) 0x20 else -0x20) else 0 }

    /** Pravi mali WebSocket server; svaka veza ima svoje ponasanje. */
    private class Server(private vararg val ponasanja: Map<Int, String>) {
        class Veza { var setup = JSONObject(); val zvuk = ByteArrayOutputStream(); var kraj = false }

        val veze = mutableListOf<Veza>()
        private val uho = ServerSocket(0)
        val url = "ws://127.0.0.1:${uho.localPort}/"

        init {
            thread(isDaemon = true) {
                for (p in ponasanja) {
                    val s = runCatching { uho.accept() }.getOrNull() ?: return@thread
                    val veza = Veza().also { synchronized(veze) { veze += it } }
                    runCatching { s.use { posluzi(it.getInputStream(), it.getOutputStream(), veza, p) } }
                }
            }
        }

        private fun posluzi(ul: InputStream, iz: java.io.OutputStream, veza: Veza, p: Map<Int, String>) {
            val glava = StringBuilder()
            while (!glava.endsWith("\r\n\r\n")) glava.append(ul.read().toChar())
            val kljuc = Regex("Sec-WebSocket-Key: (.*)\r\n").find(glava)!!.groupValues[1]
            iz.write(("HTTP/1.1 101 OK\r\nSec-WebSocket-Accept: ${WSock.accept(kljuc)}\r\n\r\n").toByteArray())
            fun posalji(t: String) {
                val d = t.toByteArray()
                iz.write(byteArrayOf(0x81.toByte(), 126, (d.size shr 8).toByte(), d.size.toByte()) + d)
                iz.flush()
            }
            fun tacno(n: Int) = ByteArray(n).also { var i = 0; while (i < n) { val k = ul.read(it, i, n - i); check(k > 0); i += k } }
            var binarnih = 0
            while (true) {
                val h = tacno(2)
                var n = h[1].toInt() and 0x7F
                if (n == 126) tacno(2).let { n = ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }
                val maska = tacno(4)
                val d = WSock.mask(tacno(n), maska)
                when (h[0].toInt() and 0x0F) {
                    WSock.OP_BINARY -> { veza.zvuk.write(d); p[++binarnih]?.let(::posalji) }
                    WSock.OP_TEXT -> if (d.isEmpty()) {
                        veza.kraj = true
                        posalji(p[0] ?: """{"tokens":[],"finished":true}""")
                    } else veza.setup = JSONObject(String(d))
                    WSock.OP_CLOSE -> return
                }
            }
        }

        fun format(i: Int): String = veze[i].setup.getString("audio_format")
        fun zatvori() = uho.close()
    }

    private open class LazniKoder(private val staneNa: Int = Int.MAX_VALUE) : OggOpus.Koder {
        private var n = 0
        override fun koduj(pcm: ByteArray): List<ByteArray> {
            if (++n > staneNa) error("stao")
            return List(maxOf(5, (pcm.size + 639) / 640)) { ByteArray(40) { 1 } }
        }
        override fun zatvori() {}
    }

    private val gotovo = mapOf(0 to """{"tokens":[{"text":"gotovo","start_ms":0,"end_ms":100,"is_final":true}],"finished":true}""")
    private var server: Server? = null

    @Before
    fun pre() {
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = { LazniKoder() }
    }

    @After
    fun posle() {
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = OggOpus::sistemski
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
        server?.zatvori()
    }

    private fun radi(s: Server, komad: ByteArray = govor, prikaz: MutableList<String> = mutableListOf(),
                      potvrda: MutableList<String> = mutableListOf()): String {
        server = s
        SonioxStt.endpoint = s.url
        var n = 0
        return SonioxStt.recognizeStream(cfg, onUpdate = { prikaz += it }, onStable = { potvrda += it }) {
            if (n++ < 20) { Thread.sleep(5); komad } else null
        }
    }

    private fun puta(n: Int) = ByteArrayOutputStream().also { o -> repeat(n) { o.write(govor) } }.toByteArray()

    @Test
    fun podrazumevanoUkljucenoIIzborSePamti() {
        assertTrue(Config(ctx).compressAudio)
        cfg.compressAudio = false
        assertFalse(Config(ctx).compressAudio)
    }

    @Test
    fun saljeOggIZavrsavaTokNaStop() {
        val s = Server(gotovo)
        assertEquals("gotovo", radi(s))
        assertEquals("ogg", s.format(0))
        assertFalse(s.veze[0].setup.has("sample_rate"))
        assertEquals("OggS", String(s.veze[0].zvuk.toByteArray(), 0, 4))
        assertTrue(s.veze[0].kraj)
    }

    @Test
    fun iskljucenoSaljeIstiPcm() {
        cfg.compressAudio = false
        val s = Server(gotovo)
        radi(s)
        assertEquals("pcm_s16le", s.format(0))
        assertTrue(puta(20).contentEquals(s.veze[0].zvuk.toByteArray()))
    }

    @Test
    fun uredjajBezKoderaIdePcm() {
        SonioxStt.noviKoder = { throw OggOpus.Greska("nema") }
        val s = Server(gotovo)
        assertEquals("gotovo", radi(s))
        assertEquals("pcm_s16le", s.format(0))
    }

    @Test
    fun odbijenFormatNastavljaPcmOdPocetka() {
        val s = Server(mapOf(1 to """{"error_code":400,"error_message":"bad audio"}"""), gotovo, gotovo)
        assertEquals("gotovo", radi(s))
        assertEquals("pcm_s16le", s.format(1))
        assertTrue(puta(20).contentEquals(s.veze[1].zvuk.toByteArray()))
        radi(s)
        assertEquals("pcm_s16le", s.format(2))
    }

    @Test
    fun koderStaneUsredDiktataBezGubitka() {
        SonioxStt.noviKoder = { LazniKoder(staneNa = 17) }
        val s = Server(
            mapOf(12 to """{"tokens":[{"text":"Dobar","start_ms":0,"end_ms":300,"is_final":true},
                {"text":" dan","start_ms":300,"end_ms":700,"is_final":true},
                {"text":" svi","start_ms":800,"end_ms":1000,"is_final":true}]}"""),
            mapOf(0 to """{"tokens":[{"text":"svima","is_final":true}],"finished":true}"""),
        )
        val prikaz = mutableListOf<String>()
        val potvrda = mutableListOf<String>()
        assertEquals("Dobar dan svima", radi(s, prikaz = prikaz, potvrda = potvrda))
        // I potvrdjen tekst tece preko obnove, da upis u polje ne stane (1.132).
        assertEquals(listOf("Dobar dan svi", "Dobar dan svima"), potvrda)
        assertEquals("Dobar dan svima", prikaz.last())
        // Poslednja rec ide cela iznova: od 700 ms do kraja, bez rupe.
        assertTrue(puta(13).contentEquals(s.veze[1].zvuk.toByteArray()))
    }

    @Test
    fun prazanPrepisGovoraProbaPcmATisinaNe() {
        val s = Server(emptyMap(), gotovo)
        assertEquals("gotovo", radi(s))
        assertEquals("pcm_s16le", s.format(1))
        s.zatvori()
        SonioxStt.kompresijaRadi = true
        val t = Server(emptyMap())
        assertEquals("", radi(t, komad = ByteArray(3200)))
        assertEquals(1, t.veze.size)
    }

    @Test
    fun zatvorenSegmentNastavljaIzaNjega() {
        // Soniox `<end>` stvarno salje sa vremenom 0.
        val t = listOf("""{"text":"Jedan","start_ms":0,"end_ms":300}""",
            """{"text":"<end>","start_ms":0,"end_ms":0}""").map(::JSONObject)
        assertEquals(2 to 300L, SonioxStt.granica(t))
    }

    @Test
    fun losKljucNijeGreskaKompresije() {
        val s = Server(mapOf(1 to """{"error_code":401,"error_message":"key"}"""))
        assertTrue(runCatching { radi(s) }.exceptionOrNull() is SonioxStt.SonioxException)
        assertTrue(SonioxStt.kompresijaRadi)
    }

    @Test
    fun oggJeIstiKaoNaMacu() {
        val o = OggOpus.Ogg()
        val d = o.zaglavlje() + o.strana(listOf(ByteArray(10) { it.toByte() }, ByteArray(300) { 1 })) +
            o.strana(listOf(ByteArray(255) { 2 }))
        val sha = MessageDigest.getInstance("SHA-256").digest(d).joinToString("") { "%02x".format(it) }
        assertEquals("c37eb26032de626e94f3b83562a30c6d14f74829ebe46d4f9a0f005f981ff29c", sha)
    }

    @Test
    fun koderKojiCutiJeGreska() {
        val t = OggOpus.Tok(object : OggOpus.Koder {
            override fun koduj(pcm: ByteArray) = emptyList<ByteArray>()
            override fun zatvori() {}
        })
        assertTrue(runCatching { repeat(6) { t.dodaj(govor) } }.exceptionOrNull() is OggOpus.Greska)
    }

    @Test
    fun napomenaUzServisKojiNePodrzava() {
        assertNull(cfg.kompresijaNapomena())
        cfg.transcriptionProvider = "gemini_live"
        assertTrue(cfg.kompresijaNapomena()!!.contains("Gemini"))
        cfg.transcriptionProvider = "google"
        assertNull(cfg.kompresijaNapomena())
    }

    @Test
    @Okruzenje(sdk = [28])
    fun starijiAndroidDobijaNapomenuIPcm() {
        assertNotNull(cfg.kompresijaNapomena())
        assertTrue(runCatching { OggOpus.sistemski(16_000) }.exceptionOrNull() is OggOpus.Greska)
    }
}
