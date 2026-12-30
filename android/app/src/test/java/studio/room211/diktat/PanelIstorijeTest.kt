package studio.room211.diktat

import android.content.ClipboardManager
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ListView
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Okruzenje

/** 1.126: panel sa poslednjim diktatima; primeri su izmišljeni. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-xhdpi", application = android.app.Application::class)
class PanelIstorijeTest {
    private val context = RuntimeEnvironment.getApplication()
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val ekran = Rect(0, 48, 822, 1530)
    private val pogled get() = PanelIstorije::class.java.getDeclaredField("pogled")
        .apply { isAccessible = true }.get(PanelIstorije) as View?

    @Before fun pre() = Ivica.pripremi(context)
    @After fun posle() {
        PanelIstorije.zatvori()
        context.getSharedPreferences("diktat", 0).edit().clear().commit()
    }

    private fun otvori(sredina: Int = 700): View {
        PanelIstorije.otvori(context, context.getSystemService(WindowManager::class.java),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, false, sredina, ekran)
        val v = pogled!!
        val p = v.layoutParams as WindowManager.LayoutParams
        v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, p.width, p.height)
        return v
    }
    private fun cekaj(uslov: () -> Boolean) {
        val rok = System.currentTimeMillis() + 4_000
        while (!uslov() && System.currentTimeMillis() < rok) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue(uslov())
    }

    @Test
    fun najnovijiPrviIStaneNaEkran() {
        for (i in 1..30) Config(context).addHistory("Sample dictation number $i. " + "More words here. ".repeat(12))
        for (sredina in listOf(0, 700, 1560)) {
            val v = otvori(sredina)
            val p = v.layoutParams as WindowManager.LayoutParams
            assertTrue(p.y >= ekran.top && p.y + p.height <= ekran.bottom && p.x >= 0 && p.x + p.width <= 822)
            val spisak = v.findViewWithTag<ListView>("panel-spisak")
            assertEquals(30, spisak.adapter.count)
            val prvi = spisak.getChildAt(0).findViewWithTag<TextView>("tekst")
            assertTrue(prvi.text.startsWith("Sample dictation number 30."))
            assertTrue(prvi.lineCount <= 3 || prvi.maxLines == 3)
            assertTrue("spisak moze da se skroluje", spisak.childCount < 30)
            assertEquals(View.VISIBLE, v.findViewWithTag<View>("panel-podesavanja").visibility)
        }
    }

    @Test
    fun prazanPanelImaPorukuIPodesavanja() {
        val v = otvori()
        val nadjeno = ArrayList<View>()
        v.findViewsWithText(nadjeno, "No dictations yet", View.FIND_VIEWS_WITH_TEXT)
        assertEquals(1, nadjeno.size)
        v.findViewWithTag<View>("panel-podesavanja").performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
        assertFalse(PanelIstorije.otvoren)
    }

    @Test
    fun bezUpisaPanelOstajeAClipboardJeSamoZaCopy() {
        Config(context).addHistory("Sample dictation.")
        val v = otvori()
        val red = v.findViewWithTag<ListView>("panel-spisak").getChildAt(0)
        red.performClick()
        val poruka = v.findViewWithTag<TextView>("panel-poruka")
        cekaj { poruka.visibility == View.VISIBLE }
        assertEquals("Turn on Diktat in Accessibility", poruka.text.toString())
        assertTrue(PanelIstorije.otvoren)
        assertNull(clipboard.primaryClip)
        red.findViewWithTag<View>("kopiraj").performClick()
        assertEquals("Sample dictation.", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun saServisomBezPoljaKazeNoTextField() {
        Config(context).addHistory("Sample dictation.")
        val servis = Robolectric.buildService(InsertService::class.java).create().get()
        val polje = InsertService::class.java.getDeclaredField("instance").apply { isAccessible = true }
        polje.set(null, servis)
        try {
            val v = otvori()
            v.findViewWithTag<ListView>("panel-spisak").getChildAt(0).performClick()
            val poruka = v.findViewWithTag<TextView>("panel-poruka")
            cekaj { poruka.visibility == View.VISIBLE }
            assertEquals("No text field", poruka.text.toString())
            assertTrue(PanelIstorije.otvoren)
        } finally { polje.set(null, null) }
    }

    @Test
    fun dodirVanPanelaGaZatvara() {
        val v = otvori()
        v.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0))
        assertFalse(PanelIstorije.otvoren)
    }

    @Test
    fun vremeDanasIRanije() {
        val c = java.util.Calendar.getInstance().apply { set(2026, 11, 30, 17, 5, 0) }
        assertEquals("17:05", PanelIstorije.vreme(c.timeInMillis, c.timeInMillis + 60_000))
        assertEquals("30 Dec, 17:05", PanelIstorije.vreme(c.timeInMillis, c.timeInMillis + 86_400_000))
        assertEquals("", PanelIstorije.vreme(0))
    }
}
