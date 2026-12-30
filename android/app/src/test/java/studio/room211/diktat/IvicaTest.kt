package studio.room211.diktat

import android.app.Activity
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-night-xhdpi", application = android.app.Application::class)
class IvicaTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun kratkiPoteziIOtkljucavanjePragaNaObeStrane() {
        for (levo in listOf(false, true)) {
            val potez = PotezIvice(levo, 54f)
            val smer = if (levo) 1 else -1
            potez.pomak(-smer * 90f)
            potez.pomak(smer * 53f)
            assertFalse(potez.spreman)
            potez.pomak(smer * 54f)
            assertTrue(potez.spreman)
            potez.pomak(0f)
            assertTrue(potez.spreman)
        }
        assertEquals(200, Ivica.duzina(650))
        assertEquals(40, Ivica.duzina(1))
    }

    @Test
    fun gestZakljucanogTelefonaNeStartujeServis() {
        val app = shadowOf(context)
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        IvicaStart.gest(context)
        assertNull(app.nextStartedService)
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        IvicaStart.gest(context)
        assertEquals(DictationService.ACTION_START, app.nextStartedService.action)
        val service = Robolectric.buildService(DictationService::class.java).create()
        try {
            IvicaStart.gest(context)
            assertEquals(DictationService.ACTION_TOGGLE, app.nextStartedService.action)
        } finally {
            service.destroy()
        }
    }

    @Test
    fun samoDirektnoOdbijanjeImaRezervnuAktivnost() {
        val app = shadowOf(context)
        IvicaStart.odbijen(context, IvicaStart.DIREKTNO, SecurityException())
        val rezervna = app.nextStartedActivity
        assertEquals(IvicaActivity::class.java.name, rezervna.component?.className)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val token = rezervna.getIntExtra("pokusaj", -1)
        IvicaStart.vidljiva(activity, token)
        assertEquals(IvicaStart.AKTIVNOST, app.nextStartedService.getStringExtra(IvicaStart.PUT))
        IvicaStart.vidljiva(activity, token)
        assertNull(app.nextStartedService)
        IvicaStart.odbijen(context, IvicaStart.AKTIVNOST, SecurityException())
        assertNull(app.nextStartedActivity)
    }

    @Test
    fun rucicaMozeBitiSkrivenaBezUkidanjaZone() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        Ivica.pripremi(activity)
        val pref = context.getSharedPreferences("ivica", 0)
        val traka = Ivica.Traka(activity)
        val prikaz = Ivica.MikrofonGesta(activity).apply { spreman = true }
        try {
            pref.edit().putBoolean("rucica", true).commit()
            val vidljiva = bitmap(traka, 44, 168)
            assertTrue(Color.alpha(vidljiva.getPixel(41, 84)) > 0)
            assertEquals(168, traka.systemGestureExclusionRects.single().height())
            pref.edit().putBoolean("rucica", false).commit()
            val nevidljiva = bitmap(traka, 44, 168)
            assertEquals(0, Color.alpha(nevidljiva.getPixel(41, 84)))
            assertEquals(168, traka.systemGestureExclusionRects.single().height())
            val mikrofon = bitmap(prikaz, 142, 104)
            assertTrue(Color.alpha(mikrofon.getPixel(71, 52)) > 0)
            System.getenv("DIKTAT_SNIMCI")?.let { putanja ->
                val cilj = File(putanja)
                prikazIvice(vidljiva, null, "diktat-android-vidljiva", cilj)
                prikazIvice(nevidljiva, null, "diktat-android-nevidljiva", cilj)
                prikazIvice(vidljiva, mikrofon, "diktat-android-povlacenje", cilj)

            }
        } finally {
            pref.edit().clear().commit()
            Ivica.osvezi()
        }
    }

    @Test
    fun glavniPrekidacIDefaultiUSacuvanimPodesavanjima() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pref = context.getSharedPreferences("ivica", 0)
        pref.edit().clear().commit()
        Ivica.podesavanja(activity)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val kartica = dialog.findViewById<View>(android.R.id.content)
            .findViewWithTag<View>("ivica-kartica")
        fun prekidac(tag: String) = kartica.findViewWithTag<android.widget.Switch>(tag)
        val glavni = prekidac("ukljuceno")
        val rucica = prekidac("rucica")
        val vibracija = prekidac("vibracija")
        val levo = kartica.findViewWithTag<View>("Levo")
        val desno = kartica.findViewWithTag<View>("Desno")
        fun snimi(naziv: String) {
            val putanja = System.getenv("DIKTAT_PODESAVANJA_SNIMCI") ?: return
            kartica.measure(View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.AT_MOST))
            sacuvaj(bitmap(kartica, 680, kartica.measuredHeight), File(putanja, naziv))
        }
        try {
            assertFalse(glavni.isChecked)
            assertTrue(desno.isSelected)
            assertFalse(rucica.isEnabled)
            assertTrue(rucica.isChecked)
            assertTrue(vibracija.isChecked)
            snimi("diktat-1.124-ivica-iskljuceno.png")
            glavni.performClick()
            assertTrue(pref.getBoolean("ukljuceno", false))
            assertTrue(desno.isSelected)
            assertTrue(rucica.isEnabled && rucica.isChecked && vibracija.isChecked)
            snimi("diktat-1.124-ivica-ukljuceno.png")
            levo.performClick()
            rucica.performClick()
            vibracija.performClick()
            glavni.performClick()
            glavni.performClick()
            assertTrue(levo.isSelected)
            assertTrue(pref.getBoolean("levo", false))
            assertFalse(rucica.isChecked)
            assertFalse(vibracija.isChecked)
        } finally {
            dialog.dismiss()
            org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
            pref.edit().clear().commit()
            Ivica.osvezi()
        }
    }

    private fun bitmap(view: View, sirina: Int, visina: Int): Bitmap {
        view.measure(View.MeasureSpec.makeMeasureSpec(sirina, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(visina, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, sirina, visina)
        return Bitmap.createBitmap(sirina, visina, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun prikazIvice(traka: Bitmap, mikrofon: Bitmap?, naziv: String, dir: File) {
        val slika = Bitmap.createBitmap(822, 1200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(slika)
        canvas.drawColor(0xff1d1d1d.toInt())
        val cetka = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        cetka.color = Color.WHITE
        cetka.textSize = 33f
        canvas.drawText("Poruke", 40f, 85f, cetka)
        cetka.textSize = 24f
        canvas.drawText("Probni prikaz trake preko druge aplikacije", 40f, 1125f, cetka)
        canvas.drawBitmap(traka, 778f, 493f, null)
        mikrofon?.let { canvas.drawBitmap(it, 822f - it.width, 525f, null) }
        sacuvaj(slika, File(dir, "$naziv.png"))
    }

    private fun sacuvaj(slika: Bitmap, fajl: File) {
        fajl.outputStream().use { slika.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
