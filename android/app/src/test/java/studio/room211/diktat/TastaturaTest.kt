package studio.room211.diktat

import android.content.ClipboardManager
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Okruzenje
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/** 1.122: tastatura i sistemsko prepoznavanje posle prekida veze, kroz prave servise. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class TastaturaTest {
    private val app = RuntimeEnvironment.getApplication()
    private val cfg = Config(app)
    private val polje = CopyOnWriteArrayList<String>()
    private val clipboard = CopyOnWriteArrayList<String>()
    private val staroUpisi = Potrosnja.upisi
    private val stariMikrofon = Recorder.mikrofon
    private lateinit var mikrofon: TokMikrofon
    private lateinit var gemini: TokServer
    private lateinit var soniox: TokServer

    @Before
    fun pre() {
        Potrosnja.upisi = {}
        Recorder.mikrofon = { TokMikrofon().also { mikrofon = it } }
        SonioxStt.kompresijaRadi = false
        cfg.sonioxApiKey = "x"; cfg.polishApiKey = "x"; cfg.transcriptionProvider = "soniox"
        val c = app.getSystemService(ClipboardManager::class.java)
        c.addPrimaryClipChangedListener { clipboard += c.primaryClip!!.getItemAt(0).text.toString().trim() }
    }

    @After
    fun posle() {
        gemini.ugasi(); soniox.ugasi()
        Potrosnja.upisi = staroUpisi
        Recorder.mikrofon = stariMikrofon
        SonioxStt.kompresijaRadi = true
        GeminiStt.endpoint = GeminiStt.WS_ENDPOINT
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
    }

    private fun serveri(s: TokVeza, g: TokVeza) {
        soniox = TokServer(true, s); gemini = TokServer(false, g)
        SonioxStt.endpoint = soniox.url; GeminiStt.endpoint = gemini.url
    }

    private fun cekaj(sta: String, uslov: () -> Boolean) {
        val kraj = System.currentTimeMillis() + 10_000
        while (!uslov()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("isteklo: $sta", System.currentTimeMillis() < kraj)
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun natpisi(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { natpisi(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun tastatura(s: TokVeza, g: TokVeza): String {
        serveri(s, g)
        val t = Robolectric.buildService(GlasovnaTastatura::class.java).create().get()
        val panel = t.onCreateInputView()
        val veza = object : BaseInputConnection(panel, true) {
            override fun commitText(text: CharSequence, pos: Int): Boolean { polje += text.toString(); return true }
        }
        for (ime in listOf("mInputConnection", "mStartedInputConnection")) runCatching {
            InputMethodService::class.java.getDeclaredField(ime).apply { isAccessible = true }
                .set(t, veza as InputConnection)
        }
        t.onStartInputView(EditorInfo(), false)
        cekaj("snima") { mikrofon.dao > 15 * 3200 }
        panel.performClick()
        assertTrue(natpisi(panel).toString(), "Processing…" in natpisi(panel))
        panel.performClick()                       // nestrpljiv dodir ne sme da udvoji nista
        val obradjuje = GlasovnaTastatura::class.java.getDeclaredField("obradjuje").apply { isAccessible = true }
        cekaj("kraj obrade") { !obradjuje.getBoolean(t) }
        return natpisi(panel).joinToString("|")
    }

    @Test
    fun uspehUpisujeJednom() {
        tastatura(TokVeza.RADI, TokVeza.RADI)
        assertEquals(listOf("jedan dva tri "), polje.toList())
        assertEquals(1, soniox.zvuk.size); assertEquals(0, gemini.zvuk.size)
        assertEquals(emptyList<String>(), clipboard.toList())
    }

    @Test
    fun prekidIdeDrugimPutemIUpisujeCeoTekstJednom() {
        tastatura(TokVeza.DEO_PA_CLOSE, TokVeza.RADI)
        assertEquals(listOf("jedan dva tri "), polje.toList())
        assertEquals(listOf("jedan dva tri"), cfg.history())
        assertEquals(emptyList<String>(), clipboard.toList())
    }

    @Test
    fun kadObaPadnuDeoNeIdeUPoljeAliOstaje() {
        val natpis = tastatura(TokVeza.DEO_PA_PAD, TokVeza.PADNE_NA_KRAJU)
        assertEquals(emptyList<String>(), polje.toList())
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals(listOf("jedan dva"), cfg.history())
        assertTrue(natpis, "Transcription was interrupted" in natpis)
    }

    /** Sistemsko prepoznavanje: tacno jedan zavrsetak, `results` ili `error`. */
    private fun sistemsko(s: TokVeza, g: TokVeza): List<String> {
        serveri(s, g)
        val servis = Robolectric.buildService(SttService::class.java).create().get()
        val javljeno = CopyOnWriteArrayList<String>()
        val tip = Class.forName("android.speech.IRecognitionListener")
        val slusalac = Proxy.newProxyInstance(tip.classLoader, arrayOf(tip)) { _, m, a ->
            if (m.name == "onResults") javljeno += "results " +
                (a[0] as Bundle).getStringArrayList("results_recognition")!!.single().trim()
            if (m.name == "onError") javljeno += "error"
            null
        }
        val k = RecognitionService.Callback::class.java.declaredConstructors
            .first { c -> c.parameterTypes.any { it == tip } }.apply { isAccessible = true }
        val callback = k.newInstance(*k.parameterTypes.map { p ->
            when {
                p.isInstance(servis) -> servis
                p == tip -> slusalac
                else -> null
            }
        }.toTypedArray()) as RecognitionService.Callback
        fun zovi(ime: String, vararg a: Any) = SttService::class.java.declaredMethods.first { it.name == ime }
            .apply { isAccessible = true }.invoke(servis, *a)
        zovi("onStartListening", android.content.Intent(), callback)
        cekaj("snima") { mikrofon.dao > 15 * 3200 }
        zovi("onStopListening", callback)
        cekaj("kraj") { javljeno.isNotEmpty() }
        Thread.sleep(200); shadowOf(Looper.getMainLooper()).idle()
        return javljeno
    }

    @Test
    fun sistemskoPrepoznavanjePosleKrajaPrekid() =
        assertEquals(listOf("results jedan dva tri"), sistemsko(TokVeza.DEO_PA_CLOSE, TokVeza.RADI))

    @Test
    fun sistemskoPrepoznavanjeKadObaPadnu() {
        assertEquals(listOf("error"), sistemsko(TokVeza.DEO_PA_CLOSE, TokVeza.PADNE_NA_KRAJU))
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals(listOf("jedan dva"), cfg.history())
    }
}
