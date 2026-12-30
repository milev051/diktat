package studio.room211.diktat

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.text.InputType
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import studio.room211.diktat.PutUpisa.Put

/** 1.126: upis bez clipboard-a i istorija kao jedino mesto za neupisan tekst. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class UpisTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun izborPuta() {
        fun put(veza: Boolean = false, prazno: Boolean = false, zabranjeno: Boolean = false, cekaj: Boolean = false) =
            PutUpisa.izaberi(veza, prazno, zabranjeno, cekaj)
        assertEquals(Put.VEZA, put(veza = true))
        assertEquals("veza ima prednost i u praznom polju", Put.VEZA, put(veza = true, prazno = true))
        assertEquals(Put.SET_TEXT, put(prazno = true))
        assertEquals("veza jos moze da stigne", Put.NISTA, put(prazno = true, cekaj = true))
        assertEquals("polje sa tekstom se ne prepisuje", Put.NISTA, put())
        for (veza in listOf(true, false)) assertEquals(Put.NISTA, put(veza, prazno = true, zabranjeno = true))
    }

    @Test
    fun lozinkaIPinSePrepoznajuPoTipuUnosa() {
        val t = InputType.TYPE_CLASS_TEXT; val b = InputType.TYPE_CLASS_NUMBER
        for (tip in listOf(t or InputType.TYPE_TEXT_VARIATION_PASSWORD, t or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            t or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, b or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
            assertTrue(PutUpisa.lozinka(tip))
        assertTrue(PutUpisa.lozinka(t or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        for (tip in listOf(t, b, t or InputType.TYPE_TEXT_VARIATION_URI, t or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_PHONE)) assertFalse(PutUpisa.lozinka(tip))
    }

    @Test
    fun bezServisaNemaUpisaNiClipboarda() {
        assertEquals(InsertService.Ishod.NEMA_POLJA, InsertService.insert("tekst"))
        assertNull(app.getSystemService(ClipboardManager::class.java).primaryClip)
    }

    @Test
    fun servisTraziVezuSaUrednikom() {
        val xml = File("src/main/res/xml/insert_service.xml").readText()
        assertTrue("flagInputMethodEditor" in xml)
        assertEquals(0x8000, AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR)
    }

    /** Clipboard sme samo iza izricitog dodira „Copy”. */
    @Test
    fun clipboardSamoNaIzricitDodir() {
        val dozvoljeno = mapOf("MainActivity.kt" to "copyHistory", "ShareActivity.kt" to "copyToClipboard", "PanelIstorije.kt" to "kopiraj")
        val sa = File("src/main/java").walk().filter { it.extension == "kt" }
            .associate { f -> f.name to Regex("setPrimaryClip").findAll(f.readText()).count() }.filterValues { it > 0 }
        assertEquals(dozvoljeno.keys.associateWith { 1 }, sa)
        assertFalse(File("src/main/java").walk().any { it.extension == "kt" && "ACTION_PASTE" in it.readText() })
        // copyToClipboard na ekranu deljenja zove samo dugme.
        val deljenje = File("src/main/java/studio/room211/diktat/ShareActivity.kt").readText()
        assertEquals(2, Regex("copyToClipboard\\(").findAll(deljenje).count())
    }

    @Test
    fun istorijaCuvaVremeICitaStariFormat() {
        val pref = app.getSharedPreferences("diktat", 0)
        val cfg = Config(app)
        cfg.addHistory("prvi")
        pref.edit().putString("history", JSONArray(listOf("novi", "stari")).toString()).commit()
        assertEquals(listOf("novi", "stari"), cfg.history())
        assertEquals(listOf(0L, 0L), cfg.zapisi().map { it.vreme })
        cfg.addHistory("stari")
        assertEquals(listOf("stari", "novi"), cfg.history())
        assertTrue(cfg.zapisi()[0].vreme > 0 && cfg.zapisi()[1].vreme == 0L)
        cfg.dopuniHistory("novi", "novi i ceo")
        assertEquals(listOf("stari", "novi i ceo"), cfg.history())
        pref.edit().clear().commit()
    }

    @Test
    fun istovremeniUpisiUIstorijuSeNeGube() {
        val niti = (1..20).map { n -> Thread { Config(app).addHistory("diktat $n") }.apply { start() } }
        niti.forEach { it.join() }
        assertEquals((1..20).map { "diktat $it" }.toSet(), Config(app).history().toSet())
    }
}
