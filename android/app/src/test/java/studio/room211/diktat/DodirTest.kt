package studio.room211.diktat

import android.view.WindowManager.LayoutParams
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.114: dodir na traku ili polje ne menja snimanje i ide aplikaciji ispod. */
class DodirTest {
    private fun kod(ime: String) =
        File("src/main/java/studio/room211/diktat/$ime.kt").readText()

    @Test
    fun trakaPropustaDodirIFokus() {
        for (drzi in listOf(true, false)) {
            val z = Pilula.zastavice(drzi)
            assertEquals(LayoutParams.FLAG_NOT_TOUCHABLE, z and LayoutParams.FLAG_NOT_TOUCHABLE)
            assertEquals(LayoutParams.FLAG_NOT_FOCUSABLE, z and LayoutParams.FLAG_NOT_FOCUSABLE)
        }
    }

    @Test
    fun trakaImaSamoJedanProzorIDodirSamoPrimecuje() {
        val pilula = kod("Pilula")
        assertEquals(1, Regex("windows\\.addView\\(").findAll(pilula).count())
        assertFalse(Regex("setOn(Click|LongClick)Listener|onTouchEvent").containsMatchIn(pilula))
        // 1.133: sme da sazna DA je ekran dodirnut, ali dodir nikad ne uzima.
        val osluskivac = pilula.split("setOnTouchListener").also { assertEquals(2, it.size) }[1].substringBefore("}\n")
        assertTrue("ACTION_OUTSIDE" in osluskivac && osluskivac.trimEnd().endsWith("false"))
    }

    @Test
    fun klikIzPristupacnostiJeSamoSignalZaProveruSlanja() {
        val servis = kod("InsertService")
        val dogadjaj = servis.substringAfter("override fun onAccessibilityEvent").substringBefore("internal data class")
        assertTrue("TYPE_VIEW_CLICKED" in dogadjaj && "pratiSlanje" in dogadjaj)
        assertTrue("znakSlanja" in dogadjaj && "proveriSlanje" in dogadjaj)
        assertFalse(Regex("stopRecording|ACTION_STOP|commitText").containsMatchIn(dogadjaj))
    }
}
