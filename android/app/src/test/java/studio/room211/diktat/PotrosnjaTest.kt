package studio.room211.diktat

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import java.io.InputStream
import java.net.ServerSocket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Red `zvuk` (1.118): brojevi se porede sa onim sto je server stvarno primio. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class PotrosnjaTest {
    private val cfg = Config(RuntimeEnvironment.getApplication()).apply {
        sonioxApiKey = "x"; polishApiKey = "x"
    }
    private val govor = ByteArray(3200) { if (it % 2 == 1) (if (it % 4 == 1) 0x20 else -0x20) else 0 }
    private val redovi = CopyOnWriteArrayList<String>()
    private var server: Server? = null
    private val uFajl = Potrosnja.upisi

    /** `greske[i]` je kod greske koju veza `i` vrati na drugi zvuk (0 = bez greske). */
    private class Server(private vararg val greske: Int) {
        val uho = ServerSocket(0)
        val url = "ws://127.0.0.1:${uho.localPort}/"
        @Volatile var primljeno = 0L
        val zvuk = CopyOnWriteArrayList<Long>()
        val nit = thread(isDaemon = true) {
            for (g in greske) {
                val s = runCatching { uho.accept() }.getOrNull() ?: break
                zvuk += 0L
                runCatching { s.use { posluzi(it.getInputStream(), it.getOutputStream(), g) } }
            }
            uho.close()
        }

        private fun InputStream.tacno(n: Int) = ByteArray(n).also {
            var i = 0
            while (i < n) { val k = read(it, i, n - i); check(k > 0); i += k }
            primljeno += n
        }

        private fun dodaj(n: Int) { zvuk[zvuk.size - 1] = zvuk.last() + n }

        private fun posluzi(ul: InputStream, iz: java.io.OutputStream, greska: Int) {
            val glava = StringBuilder()
            while (!glava.endsWith("\r\n\r\n")) glava.append(ul.tacno(1)[0].toInt().toChar())
            val kljuc = Regex("Sec-WebSocket-Key: (.*)\r\n").find(glava)!!.groupValues[1]
            iz.write("HTTP/1.1 101 OK\r\nSec-WebSocket-Accept: ${WSock.accept(kljuc)}\r\n\r\n".toByteArray())
            fun posalji(t: String) {
                val d = t.toByteArray()
                iz.write(byteArrayOf(0x81.toByte(), 126, (d.size shr 8).toByte(), d.size.toByte()) + d)
                iz.flush()
            }
            var binarnih = 0
            while (true) {
                val h = ul.tacno(2)
                var n = h[1].toInt() and 0x7F
                if (n == 126) ul.tacno(2).let { n = ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }
                val maska = ul.tacno(4)
                val d = WSock.mask(ul.tacno(n), maska)
                when (h[0].toInt() and 0x0F) {
                    WSock.OP_CLOSE -> return
                    WSock.OP_BINARY -> {
                        dodaj(d.size)
                        if (++binarnih == 2 && greska != 0) {
                            posalji("""{"error_code":$greska,"error_message":"x"}""")
                            return
                        }
                    }
                    else -> if (d.isEmpty()) {
                        posalji("""{"tokens":[{"text":"gotovo","start_ms":0,"end_ms":100,"is_final":true}],"finished":true}""")
                    } else {
                        val poruka = JSONObject(String(d))
                        val ulaz = poruka.optJSONObject("realtimeInput")
                        val audio = ulaz?.optJSONObject("audio")
                        if (audio != null) dodaj(Base64.getDecoder().decode(audio.getString("data")).size)
                        else if (ulaz != null) {
                            posalji("""{"serverContent":{"inputTranscription":{"text":"gotovo"}}}""")
                            iz.write(byteArrayOf(0x88.toByte(), 2, 3, 0xE8.toByte())); iz.flush()
                        } else if (poruka.has("setup")) posalji("""{"setupComplete":{}}""")
                    }
                }
            }
        }
    }

    @Before
    fun pre() {
        Potrosnja.upisi = { redovi += it }
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = {
            object : OggOpus.Koder {
                override fun koduj(pcm: ByteArray) =
                    List(maxOf(5, (pcm.size + 639) / 640)) { ByteArray(40) { 1 } }
                override fun zatvori() {}
            }
        }
    }

    @After
    fun posle() {
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = OggOpus::sistemski
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
        GeminiStt.endpoint = GeminiStt.WS_ENDPOINT
        Potrosnja.upisi = uFajl
        server?.uho?.close()
    }

    /** Diktat od jedne sekunde; vraca polja jedinog upisanog reda. */
    private fun sesija(s: Server, servis: String): Map<String, String> {
        server = s
        SonioxStt.endpoint = s.url
        GeminiStt.endpoint = s.url
        var n = 0
        runCatching {
            Potrosnja.izmeri(7, servis, "diktat", 32_000, 16_000) {
                val izvor = { if (n++ < 10) { Thread.sleep(5); govor } else null }
                if (servis == "soniox") SonioxStt.recognizeStream(cfg, onUpdate = {}, komadi = izvor)
                else GeminiStt.recognizeStream(cfg, onUpdate = {}, komadi = izvor)
            }
        }
        s.nit.join(3_000)
        assertEquals(1, redovi.size)
        assertTrue(redovi[0].startsWith("zvuk sesija=7 vrsta=diktat "))
        return redovi[0].split(" ").drop(1).associate { it.substringBefore("=") to it.substringAfter("=") }
    }

    @Test
    fun gemini() {
        val s = Server(0)
        val r = sesija(s, "gemini_live")
        assertEquals(listOf("ok", "1.0s", "pcm", "32000", "1", "0"),
            listOf("ishod", "trajanje", "format", "pcm", "veza", "pad").map { r[it] })
        assertEquals(s.zvuk[0], r["kodirano"]!!.toLong())
        assertTrue(r["poslato"]!!.toLong() > r["kodirano"]!!.toLong() * 4 / 3)
        assertEquals(s.primljeno, r["poslato"]!!.toLong())
    }

    @Test
    fun sonioxOpus() {
        val s = Server(0)
        val r = sesija(s, "soniox")
        assertEquals(listOf("ok", "ogg-opus", "1", "0"),
            listOf("ishod", "format", "veza", "pad").map { r[it] })
        assertEquals(s.zvuk[0], r["kodirano"]!!.toLong())
        assertEquals(s.primljeno, r["poslato"]!!.toLong())
    }

    @Test
    fun sonioxPadNaPcmSabiraObeVeze() {
        val s = Server(400, 0)
        val r = sesija(s, "soniox")
        assertEquals(listOf("ok", "ogg-opus+pcm", "2", "1"),
            listOf("ishod", "format", "veza", "pad").map { r[it] })
        assertEquals(32_000L, s.zvuk[1])
        assertTrue(r["kodirano"]!!.toLong() >= s.zvuk.sum())
    }

    @Test
    fun greskaIDaljeImaRed() {
        val r = sesija(Server(401), "soniox")
        assertEquals("greska", r["ishod"])
        assertTrue(r["poslato"]!!.toLong() > 0)
    }

    @Test
    fun redCekaDeloveIUpisujeSeJednom() {
        val b = Potrosnja.Brojac(3, "google")
        b.zadrzi()
        b.zavrsi(); b.zavrsi()
        assertTrue(redovi.isEmpty())
        Potrosnja.uz(b) { Potrosnja.http("flac", 10, 12) }
        b.pusti()
        assertEquals(1, redovi.size)
        assertTrue(redovi[0].contains("format=flac pcm=0 kodirano=10 poslato=12 veza=1"))
    }

    @Test
    fun otkazanoNadjacavaGresku() {
        val b = Potrosnja.Brojac(3, "soniox")
        b.otkazano(); b.greska(); b.zavrsi()
        assertTrue(redovi[0].contains("ishod=otkazano"))
    }

    @Test
    fun upisUFajlAplikacijeISecenje() {
        val fajl = Potrosnja.fajl()!!
        fajl.writeText("x".repeat(256 * 1024 + 1))
        Potrosnja.upisi = uFajl
        repeat(2) { Potrosnja.Brojac(it, "soniox").zavrsi() }
        val upisano = fajl.readLines()
        assertEquals(2, upisano.size)
        assertTrue(Regex("""\d{4}-\d\d-\d\d [\d:,]+ zvuk sesija=1 vrsta=diktat servis=soniox .*""")
            .matches(upisano[1]))
        assertTrue(java.io.File(fajl.path + ".1").delete())
        fajl.delete()
    }

    @Test
    fun pokvarenUpisNeObaraDiktat() {
        Potrosnja.upisi = { error("disk") }
        Potrosnja.Brojac(1, "soniox").zavrsi()
        assertNull(Potrosnja.tekuci())
    }
}
