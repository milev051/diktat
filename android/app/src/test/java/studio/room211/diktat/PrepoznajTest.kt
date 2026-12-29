package studio.room211.diktat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import java.util.concurrent.CopyOnWriteArrayList

/** 1.122: ceo snimak (glasovna tastatura) je gotov samo kad ga servis zavrsi. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class PrepoznajTest {
    private val cfg = Config(RuntimeEnvironment.getApplication())
    private val redovi = CopyOnWriteArrayList<String>()
    private val staro = Potrosnja.upisi
    private val govor = ByteArray(20 * 3200) { if (it % 2 == 1) (if (it % 4 == 1) 0x20 else -0x20) else 0 }
    private lateinit var gemini: TokServer
    private lateinit var soniox: TokServer

    @Before
    fun pre() {
        Potrosnja.upisi = { redovi += it }
        SonioxStt.kompresijaRadi = false
        cfg.sonioxApiKey = "x"; cfg.polishApiKey = "x"
    }

    @After
    fun posle() {
        gemini.ugasi(); soniox.ugasi()
        Potrosnja.upisi = staro
        SonioxStt.kompresijaRadi = true
        GeminiStt.endpoint = GeminiStt.WS_ENDPOINT
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
    }

    private fun prepis(usluga: String, prvi: TokVeza, drugi: TokVeza = TokVeza.RADI): String {
        cfg.transcriptionProvider = usluga
        val s = usluga == "soniox"
        gemini = TokServer(false, if (s) drugi else prvi); soniox = TokServer(true, if (s) prvi else drugi)
        GeminiStt.endpoint = gemini.url; SonioxStt.endpoint = soniox.url
        return Prepoznaj.tekst(govor, cfg).trim()
    }

    private fun servisi() = redovi.map { r ->
        listOf("vrsta", "servis", "ishod").joinToString(" ") { k -> Regex("$k=(\\S+)").find(r)!!.groupValues[1] }
    }

    private fun uspeh(usluga: String) {
        assertEquals("jedan dva tri", prepis(usluga, TokVeza.RADI))
        assertEquals(listOf("tastatura $usluga ok"), servisi())
        assertTrue("veza=1 " in redovi[0])
        assertEquals(1, gemini.zvuk.size + soniox.zvuk.size)
    }

    @Test fun uspehSoniox() = uspeh("soniox")
    @Test fun uspehGemini() = uspeh("gemini_live")

    private fun prekid(usluga: String, kako: TokVeza) {
        val drugi = if (usluga == "soniox") "gemini_live" else "soniox"
        assertEquals("jedan dva tri", prepis(usluga, kako))
        assertEquals(listOf("tastatura $usluga greska", "rezerva $drugi ok"), servisi())
    }

    @Test fun sonioxUToku() = prekid("soniox", TokVeza.PADNE_U_TOKU)
    @Test fun sonioxNaKraju() = prekid("soniox", TokVeza.PADNE_NA_KRAJU)
    @Test fun sonioxPosleKrajaClose() = prekid("soniox", TokVeza.DEO_PA_CLOSE)
    @Test fun sonioxPosleKrajaPad() = prekid("soniox", TokVeza.DEO_PA_PAD)
    @Test fun geminiUToku() = prekid("gemini_live", TokVeza.PADNE_U_TOKU)
    @Test fun geminiNaKraju() = prekid("gemini_live", TokVeza.PADNE_NA_KRAJU)
    @Test fun geminiPosleKrajaClose() = prekid("gemini_live", TokVeza.DEO_PA_CLOSE)
    @Test fun geminiPosleKrajaPad() = prekid("gemini_live", TokVeza.DEO_PA_PAD)

    private fun obaPadaju(usluga: String) {
        val greska = runCatching { prepis(usluga, TokVeza.DEO_PA_CLOSE, TokVeza.PADNE_NA_KRAJU) }.exceptionOrNull()
        assertEquals("jedan dva", (greska as Prepoznaj.Nepotpuno).deo)
        assertEquals(2, redovi.size)
        assertTrue(redovi.all { "ishod=greska" in it })
    }

    @Test fun obaPadajuSoniox() = obaPadaju("soniox")
    @Test fun obaPadajuGemini() = obaPadaju("gemini_live")

    @Test
    fun bezKljucaZaDrugiPutDeoNijeCeo() {
        cfg.polishApiKey = ""
        val greska = runCatching { prepis("soniox", TokVeza.DEO_PA_PAD) }.exceptionOrNull()
        assertEquals("jedan dva", (greska as Prepoznaj.Nepotpuno).deo)
        assertEquals(0, gemini.zvuk.size)
    }

    @Test
    fun sonioxKojiCutiImaRokOdPoslednjePoruke() {
        SonioxStt.krajRokMs = 600
        try { prekid("soniox", TokVeza.CUTI) } finally { SonioxStt.krajRokMs = 15_000 }
    }

    /** Server vise ne cita: slanje stoji, a uticnica nema rok za pisanje. */
    @Test
    fun zaglavljenoSlanjeSePrekida() {
        val bilo = Prepoznaj.rokMs
        Prepoznaj.rokMs = 700
        cfg.transcriptionProvider = "soniox"
        cfg.polishApiKey = ""
        gemini = TokServer(false); soniox = TokServer(true, TokVeza.NE_CITA)
        SonioxStt.endpoint = soniox.url
        val dug = ByteArray(16_000_000) { govor[it % govor.size] }
        cfg.sampleRate.let { assertEquals(16_000, it) }
        val od = System.currentTimeMillis()
        // Rok raste sa trajanjem zvuka, pa se za test skrati osnovom.
        Prepoznaj.rokMs = 700 - dug.size * 1000L / 16_000
        try {
            val greska = runCatching { Prepoznaj.tekst(dug, cfg) }.exceptionOrNull()
            assertTrue("$greska", greska is SonioxStt.SonioxException || greska is Prepoznaj.Nepotpuno)
            assertTrue(System.currentTimeMillis() - od < 10_000)
        } finally { Prepoznaj.rokMs = bilo }
    }
}
