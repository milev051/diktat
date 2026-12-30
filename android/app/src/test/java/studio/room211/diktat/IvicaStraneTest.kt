package studio.room211.diktat

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.SeekBar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSettings

/** 1.126: jedna ili dve trake, stalno mesto, zadržavanje i panel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-night-xhdpi", application = android.app.Application::class)
class IvicaStraneTest {
    private val context = RuntimeEnvironment.getApplication()
    private val pref = context.getSharedPreferences("ivica", 0)
    private lateinit var activity: Activity

    @Suppress("UNCHECKED_CAST")
    private val trake get() = Ivica::class.java.getDeclaredField("trake").apply { isAccessible = true }
        .get(Ivica) as Map<Boolean, Ivica.Traka>
    private fun lp(levo: Boolean) = trake.getValue(levo).layoutParams as WindowManager.LayoutParams

    @Before
    fun pre() {
        pref.edit().clear().commit()
        ShadowSettings.setCanDrawOverlays(true)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        Ivica.pripremi(activity)
    }

    @After
    fun posle() {
        PanelIstorije.zatvori()
        ShadowAlertDialog.getLatestAlertDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        pref.edit().clear().commit()
        Ivica.osvezi()
        ShadowSettings.setCanDrawOverlays(false)
        context.getSharedPreferences("diktat", 0).edit().clear().commit()
    }

    private fun ukljuci(vararg v: Pair<String, Any>) {
        pref.edit().apply {
            putBoolean("ukljuceno", true)
            for ((k, x) in v) when (x) { is Int -> putInt(k, x); is Boolean -> putBoolean(k, x); else -> putString(k, x as String) }
        }.commit()
        Ivica.osvezi()
    }

    private fun dodir(levo: Boolean, akcija: Int, x: Float, y: Float = 800f) =
        MotionEvent.obtain(0L, 0L, akcija, x, y, 0).let { trake.getValue(levo).dispatchTouchEvent(it); it.recycle() }

    private fun povuci(levo: Boolean) {
        val (a, b) = if (levo) 5f to 200f else 800f to 600f
        dodir(levo, MotionEvent.ACTION_DOWN, a)
        dodir(levo, MotionEvent.ACTION_MOVE, (a + b) / 2)
        dodir(levo, MotionEvent.ACTION_MOVE, b)
    }
    private fun pusti(levo: Boolean) = dodir(levo, MotionEvent.ACTION_UP, if (levo) 200f else 600f)
    private fun cekaj(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    // ---------------------------------------------------------- podesavanja

    @Test
    fun staraPodesavanjaOstajuISamoNaSvojojStrani() {
        for (levo in listOf(true, false)) {
            pref.edit().clear().commit(); Ivica.osvezi()
            ukljuci("levo" to levo, "visina" to 20, "duzina" to 150, "sirina" to 30)
            assertEquals(setOf(levo), trake.keys)
            assertEquals(if (levo) "left" else "right", Ivica.strana)
            // Bez servisa koji prosledjuje dodir traka je 12 dp, a izbor ostaje (1.127).
            assertEquals(300 to 24, lp(levo).height to lp(levo).width)
            assertEquals(listOf(20, 150, 30), listOf("visina", "duzina", "sirina").map { Ivica.vrednost(it, levo) })
        }
        pref.edit().clear().putBoolean("ukljuceno", true).commit()
        Ivica.osvezi()
        assertEquals("bez izbora ostaje desno", setOf(false), trake.keys)
    }

    @Test
    fun obeTrakeSuOgledalskeISvakaImaSvojeIzuzece() {
        ukljuci("strana" to "both", "visina" to 30, "duzina" to 300, "sirina" to 40)
        assertEquals(setOf(true, false), trake.keys)
        assertEquals(lp(true).y to lp(true).height, lp(false).y to lp(false).height)
        assertEquals(0, lp(true).x)
        assertEquals(822, lp(false).x + lp(false).width)       // bez razmaka od ivice
        for (levo in listOf(true, false)) {
            val t = trake.getValue(levo)
            t.layout(0, 0, 80, 600)
            assertEquals(400, t.systemGestureExclusionRects.single().height())   // 200 dp po ivici
        }
        ukljuci("strana" to "left")
        assertEquals(setOf(true), trake.keys)
    }

    @Test
    fun zajednickoPaOdvojenoPaOpetZajednicko() {
        ukljuci("strana" to "both", "visina" to 30, "duzina" to 100)
        Ivica.postaviIsto(false)
        for (levo in listOf(true, false)) assertEquals(30, Ivica.vrednost("visina", levo))
        Ivica.upisi("visina", true, 10)
        Ivica.upisi("visina", false, 90)
        assertEquals(10 to 90, Ivica.vrednost("visina", true) to Ivica.vrednost("visina", false))
        // Spajanje: obe uzimaju izabranu (levu), a posebna desna ostaje sacuvana.
        Ivica.postaviIsto(true)
        assertEquals(10 to 10, Ivica.vrednost("visina", true) to Ivica.vrednost("visina", false))
        Ivica.upisi("visina", true, 15)
        Ivica.postaviIsto(false)
        assertEquals(15 to 90, Ivica.vrednost("visina", true) to Ivica.vrednost("visina", false))
        pref.edit().putString("izmena", "right").commit()
        Ivica.postaviIsto(true)
        assertEquals(90 to 90, Ivica.vrednost("visina", true) to Ivica.vrednost("visina", false))
        assertEquals(100, Ivica.vrednost("duzina", true))
    }

    @Test
    fun ekranPokazujeJedanSkupKlizacaISamoPotrebneIzbore() {
        ukljuci()
        Ivica.podesavanja(activity)
        val k = ShadowAlertDialog.getLatestAlertDialog().findViewById<View>(android.R.id.content)
            .findViewWithTag<View>("ivica-kartica")
        fun izaberi(grupa: String, i: Int) = (k.findViewWithTag<MaterialButtonToggleGroup>(grupa).getChildAt(i) as MaterialButton).performClick()
        val isto = k.findViewWithTag<CompoundButton>("isto")
        val redIsto = isto.parent.parent as View
        val izmena = k.findViewWithTag<View>("red-izmena")
        val napomena = k.findViewWithTag<View>("napomena-obe")
        val visina = k.findViewWithTag<SeekBar>("visina")
        assertEquals(List(3) { View.GONE }, listOf(redIsto, izmena, napomena).map { it.visibility })
        izaberi("strana", 2)
        assertTrue(isto.isChecked)
        assertEquals(listOf(View.VISIBLE, View.GONE, View.VISIBLE), listOf(redIsto, izmena, napomena).map { it.visibility })
        assertEquals(2, trake.size)
        isto.performClick()
        assertEquals(View.VISIBLE, izmena.visibility)
        Ivica.upisi("visina", false, 80)
        izaberi("izmena", 1)
        assertEquals("klizac pokazuje izabranu stranu", 80, visina.progress)
        izaberi("izmena", 0)
        assertEquals(49, visina.progress)
    }

    // ---------------------------------------------------------- mesto i oblik

    @Test
    fun tastaturaNeMenjaMesto() {
        val ekran = Rect(0, 0, 822, 1560)
        fun insets(tastatura: Int) = WindowInsets.Builder()
            .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(0, 48, 0, 0))
            .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 30))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, tastatura))
            .setVisible(WindowInsets.Type.ime(), tastatura > 0).build()
        val bez = Ivica.bezbedanProstor(ekran, insets(0))
        val sa = Ivica.bezbedanProstor(ekran, insets(700))
        assertEquals(Rect(0, 48, 822, 1530), bez)
        assertEquals(bez, sa)
        ukljuci("visina" to 90, "duzina" to 300)
        for (levo in listOf(true, false))
            assertEquals(Ivica.mesto(activity, bez, levo), Ivica.mesto(activity, sa, levo))
    }

    private fun slika(v: View, w: Int, h: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    @Test
    fun ivicaUzEkranJeRavnaOdPrvogDoPoslednjegPiksela() {
        for (levo in listOf(true, false)) {
            val b = slika(Ivica.Traka(activity, levo), 44, 400)
            val uz = if (levo) 0 else 43
            val unutra = if (levo) 9 else 34
            for (y in listOf(0, 1, 200, 398, 399)) assertEquals("levo=$levo y=$y", 165, Color.alpha(b.getPixel(uz, y)))
            // Ka sredini najvise 2 dp (4 px): vec 4 px od ugla je puna boja.
            assertEquals(165, Color.alpha(b.getPixel(if (levo) 5 else 38, 0)))
            assertEquals(165, Color.alpha(b.getPixel(unutra, 4)))
            assertEquals("van rucice nema boje", 0, Color.alpha(b.getPixel(if (levo) 12 else 31, 200)))
            val m = slika(Ivica.MikrofonGesta(activity, levo).apply { spreman = true }, 142, 104)
            val ivica = if (levo) 0 else 141
            for (y in listOf(0, 103)) assertEquals(255, Color.alpha(m.getPixel(ivica, y)))
            for (y in listOf(0, 103)) assertEquals("strana ka sredini je zaobljena", 0, Color.alpha(m.getPixel(141 - ivica, y)))
        }
    }

    // ---------------------------------------------------------- potez i zadrzavanje

    @Test
    fun kratakPotezJeStartAZadrzavanjePanel() {
        ukljuci("strana" to "both")
        val app = shadowOf(context)
        for (levo in listOf(true, false)) {
            povuci(levo); cekaj(430); pusti(levo)
            assertEquals(DictationService.ACTION_START, app.nextStartedService.action)
            cekaj(600)
            assertFalse(PanelIstorije.otvoren)

            povuci(levo); cekaj(460)
            assertTrue(PanelIstorije.otvoren)
            pusti(levo)
            assertNull("zadrzavanje ne pokrece diktat", app.nextStartedService)
            val panel = PanelIstorije::class.java.getDeclaredField("pogled").apply { isAccessible = true }.get(PanelIstorije) as View
            val m = panel.layoutParams as WindowManager.LayoutParams
            assertEquals(if (levo) 16 else 822 - 16 - m.width, m.x)
            assertEquals("bez fokusa, pa tastatura ostaje", WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                m.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            // Sledeci dodir na traku samo zatvara panel.
            povuci(levo); cekaj(500); pusti(levo)
            assertFalse(PanelIstorije.otvoren)
            assertNull(app.nextStartedService)
        }
    }

    @Test
    fun dugPotezKojiSePomeraNijeZadrzavanje() {
        ukljuci()
        povuci(false)
        for (x in listOf(560f, 520f, 480f, 440f)) { cekaj(300); dodir(false, MotionEvent.ACTION_MOVE, x) }
        assertFalse(PanelIstorije.otvoren)
        dodir(false, MotionEvent.ACTION_UP, 440f)
        assertNotNull(shadowOf(context).nextStartedService)
    }

    @Test
    fun zadrzavanjeTokomSnimanjaGaNeZaustavlja() {
        ukljuci()
        val servis = Robolectric.buildService(DictationService::class.java).create()
        try {
            povuci(false); cekaj(460); pusti(false)
            assertTrue(PanelIstorije.otvoren)
            assertNull(shadowOf(context).nextStartedService)
        } finally { servis.destroy() }
    }

    /** Prava traka i servis: zastavica je na prozoru pre gesta, a druga traka se ne dira. */
    @Test
    fun obicanDodirIdeIspodKrozServis() {
        val servis = Robolectric.buildService(InsertService::class.java).create()
        val polje = InsertService::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val mogucnosti = InsertService.mogucnosti
        val upisi = Potrosnja.upisi
        val redovi = java.util.Collections.synchronizedList(mutableListOf<String>())
        val propusta = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try {
            polje.set(null, servis.get())
            InsertService.mogucnosti = { android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES }
            Potrosnja.upisi = { redovi += it }
            ukljuci("strana" to "both", "sirina" to 30)
            assertEquals(60, lp(true).width)
            val sistem = shadowOf(servis.get())
            for ((i, levo) in listOf(true, false).withIndex()) {
                val x = if (levo) 5f else 800f
                val sada = android.os.SystemClock.uptimeMillis()
                for (akcija in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP))
                    MotionEvent.obtain(sada, sada, akcija, x, 800f, 0).let { trake.getValue(levo).dispatchTouchEvent(it); it.recycle() }
                assertTrue(lp(levo).flags and propusta != 0)
                assertTrue(lp(!levo).flags and propusta == 0)
                assertEquals(i, sistem.gesturesDispatched.size)
                cekaj(100)
                assertEquals(i + 1, sistem.gesturesDispatched.size)
                assertTrue("propusta dok gest traje", lp(levo).flags and propusta != 0)
                val gest = sistem.gesturesDispatched[i]
                gest.callback().onCompleted(gest.description())
                assertTrue(lp(levo).flags and propusta == 0)
            }
            assertNull("dodir nije komanda", shadowOf(context).nextStartedService)
            val rok = System.nanoTime() + 2_000_000_000
            while (redovi.size < 2 && System.nanoTime() < rok) Thread.sleep(5)
            assertEquals(2, redovi.count { it.startsWith("dodir ishod=potvrdjeno predato=1 ") })
        } finally {
            Potrosnja.upisi = upisi
            InsertService.mogucnosti = mogucnosti
            polje.set(null, null)
            servis.destroy()
        }
    }

    @Test
    fun istovremeniPotezSaObeStraneJeJednaKomanda() {
        ukljuci("strana" to "both")
        val app = shadowOf(context)
        dodir(true, MotionEvent.ACTION_DOWN, 5f)
        dodir(false, MotionEvent.ACTION_DOWN, 800f)
        for ((levo, x) in listOf(true to 200f, false to 600f)) {
            dodir(levo, MotionEvent.ACTION_MOVE, if (levo) 100f else 700f)
            dodir(levo, MotionEvent.ACTION_MOVE, x)
        }
        pusti(true); pusti(false)
        assertEquals(DictationService.ACTION_START, app.nextStartedService.action)
        assertNull(app.nextStartedService)
        povuci(false); pusti(false)                 // posle toga druga strana opet radi
        assertNotNull(app.nextStartedService)
    }

    @Test
    fun panelSeNeOtvaraNaZakljucanomISklanjaSeSaTrakom() {
        ukljuci()
        val brava = shadowOf(context.getSystemService(android.app.KeyguardManager::class.java))
        povuci(false)
        brava.setKeyguardLocked(true)
        cekaj(460)
        assertFalse(PanelIstorije.otvoren)
        pusti(false)
        brava.setKeyguardLocked(false)
        povuci(false); cekaj(460); pusti(false)
        assertTrue(PanelIstorije.otvoren)
        brava.setKeyguardLocked(true)
        Ivica.osvezi()                               // kao kad se ekran ugasi ili okrene
        assertFalse(PanelIstorije.otvoren)
        brava.setKeyguardLocked(false)
    }
}
