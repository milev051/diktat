package studio.room211.diktat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Proverava pravu glavnu stranu: 1.128 i 1.129 su imale prekidace van nje. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h891dp-night-xhdpi", application = android.app.Application::class)
class GlavnaStranaTest {
    private val cfg = Config(RuntimeEnvironment.getApplication())

    private fun svi(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { svi(g.getChildAt(it)) } } ?: emptyList())

    private fun otvori(blok: (MainActivity) -> Unit) {
        cfg.updateCheckOnStart = false
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.idleMainLooper()
        try { blok(c.get()) } finally { c.pause().stop().destroy() }
    }

    private fun prekidac(a: MainActivity, naziv: String) =
        svi(a.window.decorView).filterIsInstance<MaterialSwitch>().single { it.text.toString() == naziv }

    private fun skrolovi(a: MainActivity) =
        a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ScrollView to
            svi(a.window.decorView).filterIsInstance<SpisakIstorije>().single()

    /** Potez prstom od sredine spiska, bez zamaha na kraju. */
    private fun povuci(a: MainActivity, v: View, pomak: Float) {
        val m = IntArray(2).also { v.getLocationInWindow(it) }
        val t = SystemClock.uptimeMillis()
        val y0 = m[1] + v.height / 2f
        fun dogadjaj(akcija: Int, y: Float, dt: Long) = MotionEvent.obtain(t, t + dt, akcija, 300f, y, 0).also {
            a.window.decorView.dispatchTouchEvent(it); it.recycle()
        }
        dogadjaj(MotionEvent.ACTION_DOWN, y0, 0)
        for (i in 1..10) dogadjaj(MotionEvent.ACTION_MOVE, y0 + pomak * i / 10, i * 16L)
        dogadjaj(MotionEvent.ACTION_CANCEL, y0 + pomak, 176)
    }

    private fun snimak(a: MainActivity, ime: String) {
        val dir = File("build/outputs/glavna-strana").apply { mkdirs() }
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dir, "$ime.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun prekidaciSuNaGlavnojStrani() {
        cfg.transcriptionProvider = "soniox"
        otvori { a ->
            val upis = prekidac(a, "Type into the field while speaking")
            val slanje = prekidac(a, "Stop when the message is sent")
            assertTrue(upis.isShown)
            assertFalse(slanje.isShown)
            upis.isChecked = true
            ShadowLooper.idleMainLooper()
            assertTrue(cfg.typeWhileSpeaking)
            assertTrue(slanje.isShown)
            assertTrue(prekidac(a, "Pause sending when I'm silent").isShown)
            snimak(a, "vrh")
        }
        cfg.transcriptionProvider = "google"
        otvori { a -> assertFalse(prekidac(a, "Pause sending when I'm silent").isShown) }
    }

    @Test fun petDiktataSeVidiAOstaliSeSkroluju() {
        repeat(12) { cfg.addHistory("Example dictation ${it + 1}") }
        otvori { a ->
            val spisak = svi(a.window.decorView).filterIsInstance<SpisakIstorije>().single()
            val redovi = spisak.getChildAt(0) as ViewGroup
            assertEquals(1 + 2 * 12, redovi.childCount)
            assertEquals(redovi.getChildAt(10).bottom, spisak.height)
            val strana = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ScrollView
            strana.scrollTo(0, 100_000)
            snimak(a, "istorija")
            val pre = strana.scrollY
            // Potez nagore preko spiska pomera spisak, a ne stranicu.
            povuci(a, spisak, -300f)
            assertTrue(spisak.scrollY > 0)
            assertEquals(pre, strana.scrollY)
        }
    }

    @Test fun naKrajuSpiskaPotezNastavljaStranicu() {
        repeat(12) { cfg.addHistory("Example dictation ${it + 1}") }
        otvori { a ->
            val (strana, spisak) = skrolovi(a)
            strana.scrollTo(0, 100_000)
            val dno = strana.scrollY
            strana.scrollTo(0, dno - 60)
            spisak.scrollTo(0, 100_000)
            val kraj = spisak.scrollY
            povuci(a, spisak, -300f)
            assertEquals(kraj, spisak.scrollY)
            assertTrue(strana.scrollY > dno - 60)
            // Isto i na vrhu spiska, kad se ide nazad ka podesavanjima.
            strana.scrollTo(0, dno)
            spisak.scrollTo(0, 0)
            povuci(a, spisak, 300f)
            assertEquals(0, spisak.scrollY)
            assertTrue(strana.scrollY < dno)
        }
    }

    @Test fun dodirKopiraINovDiktatJeNaVrhu() {
        repeat(12) { cfg.addHistory("Example dictation ${it + 1}") }
        cfg.updateCheckOnStart = false
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.idleMainLooper()
        val a = c.get()
        val (strana, spisak) = skrolovi(a)
        val redovi = spisak.getChildAt(0) as ViewGroup
        strana.scrollTo(0, 100_000)
        // Poslednji diktat, do kog se dolazi samo skrolom spiska.
        spisak.scrollTo(0, 100_000)
        val zadnji = redovi.getChildAt(redovi.childCount - 2)
        val m = IntArray(2).also { zadnji.getLocationInWindow(it) }
        val t = SystemClock.uptimeMillis()
        for ((akcija, dt) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 50L)) {
            MotionEvent.obtain(t, t + dt, akcija, 300f, m[1] + zadnji.height / 2f, 0).also {
                a.window.decorView.dispatchTouchEvent(it); it.recycle()
            }
            // Dodir u skrolu ceka da se vidi da nije potez.
            ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        val ostava = a.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("Example dictation 1 ", ostava.primaryClip!!.getItemAt(0).text.toString())

        c.pause().resume()
        ShadowLooper.idleMainLooper()
        assertTrue("bez novog diktata mesto ostaje", spisak.scrollY > 0)
        c.pause()
        cfg.addHistory("New dictation")
        c.resume()
        ShadowLooper.idleMainLooper()
        assertEquals(0, spisak.scrollY)
        assertEquals(1 + 2 * 13, redovi.childCount)
        assertTrue((redovi.getChildAt(1) as android.widget.TextView).text.endsWith("New dictation"))
        assertEquals(redovi.getChildAt(10).bottom, spisak.height)
        c.pause().stop().destroy()
    }

    @Test fun kratakSpisakNemaPrazanProstor() {
        repeat(2) { cfg.addHistory("Example dictation ${it + 1}") }
        otvori { a ->
            val spisak = svi(a.window.decorView).filterIsInstance<SpisakIstorije>().single()
            assertEquals(spisak.getChildAt(0).height, spisak.height)
        }
    }
}
