package studio.room211.diktat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** 1.115: prava kartica se rasporedi i nacrta, bez telefona. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class PilulaIzgledTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private var kasni = false
    private val pilula = Pilula(ctx, Config(ctx), { 600 }) {}.also {
        it.proveraKasnjenja = { kasni }
    }
    private val pill get() = polje<FrameLayout>("pill")
    private val tekst get() = polje<TextView>("preview")
    private val params get() = pill.layoutParams as WindowManager.LayoutParams

    @Suppress("UNCHECKED_CAST")
    private fun <T> polje(ime: String) =
        Pilula::class.java.getDeclaredField(ime).apply { isAccessible = true }.get(pilula) as T

    private fun rasporedi() {
        repeat(4) {
            ShadowLooper.runUiThreadTasks()
            pill.measure(
                View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY))
            pill.layout(0, 0, params.width, params.height)
        }
    }

    private fun prikazi(t: String) {
        pilula.prikazi()
        rasporedi()
        pilula.pregled(t)
        rasporedi()
    }

    private fun slika() = Bitmap.createBitmap(params.width, params.height, Bitmap.Config.ARGB_8888)
        .also { pill.draw(Canvas(it)) }

    private fun reci(n: Int) = (1..n).joinToString(" ") { "gjpyq$it" }

    @Test
    fun rasteRedPoRedIPoslednjiRedJeCeo() {
        prikazi("gore")
        val visine = mutableListOf(params.height)
        for (n in 1..80) {
            pilula.pregled(reci(n))
            rasporedi()
            visine += params.height
            val l = tekst.layout
            val dole = l.getLineBottom(l.lineCount - 1) - tekst.scrollY
            val vidljivo = tekst.height - tekst.totalPaddingTop - tekst.totalPaddingBottom
            assertTrue("poslednji red isecen na $n", dole <= vidljivo)
            assertTrue("prvi red isecen na $n",
                (0 until l.lineCount).any { l.getLineTop(it) == tekst.scrollY })
        }
        assertEquals(visine.sorted(), visine)
        assertEquals(5, visine.toSet().size)
        assertEquals(setOf(tekst.lineHeight), visine.toSet().zipWithNext { a, b -> b - a }.toSet())
    }

    @Test
    fun natpisIJedanRedSuIsteVisineIBezSecenja() {
        pilula.prikazi()
        rasporedi()
        val natpis = params.height
        assertEquals("Listening…", tekst.text.toString())
        pilula.pregled("gjpyq")
        rasporedi()
        assertEquals(natpis, params.height)
        assertEquals(0, tekst.scrollY)
    }

    @Test
    fun povrsinaJe85PostoAUgloviSuProvidni() {
        prikazi("gore")
        val b = slika()
        for ((x, y) in listOf(0 to 0, b.width - 1 to 0, 0 to b.height - 1, b.width - 1 to b.height - 1))
            assertEquals(0, Color.alpha(b.getPixel(x, y)))
        // Bez servisa Pristupacnosti sistem sam svede prozor na 80 %, pa se ne sabira.
        assertEquals(Izgled.POVRSINA, b.getPixel(b.width - 60, b.height / 2))
        assertEquals(Izgled.IVICA, b.getPixel(b.width / 2, 1))
        // Izmedju ugla i ivice nema svetlog ni tamnog pojasa: samo te dve boje.
        for (x in 0 until b.width / 2) {
            val p = b.getPixel(x, 30)
            if (Color.alpha(p) == 255 && x < 40) assertTrue(Color.red(p) in 0x17..0x3A)
        }
    }

    @Test
    fun kasnjenjeMenjaBojuANeTekstNiVelicinu() {
        prikazi(reci(20))
        val visina = params.height
        val redovi = tekst.layout.lineCount
        kasni = true
        ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
        rasporedi()
        val b = slika()
        assertEquals(Izgled.ZUTO, b.getPixel(b.width / 2, 2))
        assertEquals(Izgled.ZUTA_POVRSINA, b.getPixel(b.width - 20, b.height / 2))
        assertEquals(visina, params.height)
        assertEquals(redovi, tekst.layout.lineCount)
    }

    @Test
    fun karticaJeOdvojenaOdIvicaIOgranicenaUPolozenomEkranu() {
        val gusto = 3
        assertEquals(OkvirTekst.Mesto(30, 72 + 30, 1233 - 60), OkvirTekst.mesto(1233, 72, 0, 0, 10 * gusto, 640 * gusto))
        // Polozen ekran sa izrezom levo: sredina prostora desno od izreza.
        val m = OkvirTekst.mesto(2673, 72, 132, 0, 30, 1920)
        assertEquals(1920, m.sirina)
        assertEquals((m.x - 132).toDouble(), (2673 - (m.x + m.sirina)).toDouble(), 1.0)
    }

    @Test
    fun squircleJeSuperelipsaUnutarOkvira() {
        val t = Squircle.tacke(0f, 0f, 200f, 100f, 24f)
        for (i in t.indices step 2) {
            assertTrue(t[i] in -0.01f..200.01f && t[i + 1] in -0.01f..100.01f)
        }
        // Sredina gornjeg desnog ugla: 24·(1 − 0,5^¼) od obe ivice.
        val k = 8 * 2
        assertEquals(200 - 3.82f, t[k], 0.02f)
        assertEquals(3.82f, t[k + 1], 0.02f)
        // Ugao se smanjuje kad je okvir nizak.
        assertEquals(95f, Squircle.tacke(0f, 0f, 100f, 10f, 24f)[0], 0.01f)
    }

    @Test
    @Okruzenje(sdk = [30], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
    fun podlogaJeProvidnaATekstIIvicaNisu() {
        prikazi("gore")
        val b = slika()
        assertEquals(217, Color.alpha(b.getPixel(b.width - 60, b.height / 2)))
        assertEquals(Izgled.IVICA, b.getPixel(b.width / 2, 1))
        assertEquals(255, Color.alpha(tekst.currentTextColor))
        assertEquals(1f, params.alpha)
    }

    @Test
    fun providnostSeNeSabiraSaSistemskom() {
        val obican = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val servis = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        assertTrue(Pilula.sistemProvidi(obican, 31))
        assertEquals(listOf(false, false), listOf(Pilula.sistemProvidi(obican, 30), Pilula.sistemProvidi(servis, 34)))
    }

    /** Bela je najgora pozadina za svetao tekst; ostale su za proveru. */
    @Test
    fun kontrastPrekoSvakePozadine() {
        for (iza in listOf(Color.WHITE, Color.BLACK, Color.YELLOW, Color.CYAN, Color.MAGENTA))
            for (podloga in listOf(Izgled.POVRSINA, Izgled.ZUTA_POVRSINA))
                for (t in listOf(Izgled.TEKST, Izgled.PRIGUSENO)) {
                    val mesano = androidx.core.graphics.ColorUtils.compositeColors(Izgled.providna(podloga), iza)
                    assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(t, mesano) >= 4.5)
                }
    }
}
