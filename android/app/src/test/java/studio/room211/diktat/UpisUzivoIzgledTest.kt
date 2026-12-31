package studio.room211.diktat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [34], qualifiers = "w411dp-h891dp-night-xhdpi", application = android.app.Application::class)
class UpisUzivoIzgledTest {
    private val app = RuntimeEnvironment.getApplication()
    private val context = ContextThemeWrapper(app, R.style.Theme_Diktat)
    private val config = Config(context)
    private val izlaz = File("build/outputs/upis-uzivo-proba")

    private fun snimak(ime: String, view: View) {
        val sirina = if ((view.layoutParams?.width ?: 0) > 0) view.layoutParams.width else 822
        view.measure(View.MeasureSpec.makeMeasureSpec(sirina, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val slika = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(slika))
        izlaz.mkdirs()
        File(izlaz, "$ime.png").outputStream().use { slika.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun prekidaciIStanjaOkvira() {
        val (kartica, telo) = Ui.card(context, "Recording")
        telo.addView(Ui.body(context, "Transcription service"))
        snimak("podesavanja-pre", kartica)
        val postavke = Ui.upisUzivo(context, config)
        telo.addView(postavke)
        val aktivno = postavke.getChildAt(0) as MaterialSwitch
        val slanje = postavke.getChildAt(2) as MaterialSwitch
        assertFalse(aktivno.isChecked)
        assertTrue(slanje.isChecked)
        assertEquals(View.GONE, slanje.visibility)
        snimak("podesavanja-iskljuceno", kartica)
        aktivno.isChecked = true
        assertEquals(View.VISIBLE, slanje.visibility)
        snimak("podesavanja-ukljuceno", kartica)

        val pilula = Pilula(app, config, { 600 }) {}
        pilula.prikazi()
        val okvir = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }
            .get(pilula) as FrameLayout
        val prepis = okvir.getChildAt(0) as TextView
        val primer = "The meeting starts at noon. Bring the draft."
        pilula.pregled(primer)
        ShadowLooper.runUiThreadTasks()
        snimak("okvir-pre", okvir)
        pilula.pregled("", uPolju = true)
        assertEquals("Recording…", prepis.text.toString())
        ShadowLooper.runUiThreadTasks()
        val (poruka, sadrzaj) = Ui.card(context, "Example message")
        sadrzaj.addView(Ui.body(context, primer))
        val scena = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val slika = Bitmap.createBitmap(okvir.layoutParams.width, okvir.layoutParams.height, Bitmap.Config.ARGB_8888)
            okvir.draw(Canvas(slika))
            addView(android.widget.ImageView(context).apply { setImageBitmap(slika) })
            addView(poruka)
        }
        snimak("upis-u-polje", scena)
        pilula.pregled(primer + " I will send the notes.")
        ShadowLooper.runUiThreadTasks()
        assertTrue(prepis.text.toString().contains("send the notes"))
        snimak("okvir-posle-izlaska", okvir)
        pilula.sakrij()
    }

    @Test fun uDrugojAplikacijiOstajeSamoMalaOznaka() {
        val pilula = Pilula(app, config, { 600 }) {}
        pilula.prikazi()
        val okvir = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }
            .get(pilula) as FrameLayout
        val prepis = okvir.getChildAt(0) as TextView
        fun scena(ime: String) {
            ShadowLooper.runUiThreadTasks()
            val p = okvir.layoutParams as android.view.WindowManager.LayoutParams
            okvir.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY))
            okvir.layout(0, 0, p.width, p.height)
            val slika = Bitmap.createBitmap(822, 260, Bitmap.Config.ARGB_8888)
            Canvas(slika).apply { drawColor(0xFF3A3F4B.toInt()); translate(p.x.toFloat(), p.y.toFloat()); okvir.draw(this) }
            izlaz.mkdirs()
            File(izlaz, "$ime.png").outputStream().use { slika.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        pilula.pregled("The meeting starts at noon. Bring the draft and send the notes to everyone.")
        scena("druga-aplikacija-pre")
        val puna = okvir.layoutParams.width
        pilula.oznaka()
        scena("druga-aplikacija-posle")
        assertEquals("Recording…", prepis.text.toString())
        assertEquals(1, prepis.layout.lineCount)
        assertTrue(okvir.layoutParams.width < puna / 2)
        pilula.poruka("Saved in history")
        ShadowLooper.runUiThreadTasks()
        assertEquals(puna, okvir.layoutParams.width)
        pilula.sakrij()
    }

    @Test fun prikazPauzeSoniox() {
        val (kartica, telo) = Ui.card(context, "Recording")
        telo.addView(Ui.body(context, "Soniox"))
        snimak("soniox-pre-podesavanja", kartica)
        val opcija = Ui.pauzaSoniox(context, config)
        telo.addView(opcija)
        val prekidac = opcija.getChildAt(0) as MaterialSwitch
        assertFalse(prekidac.isChecked)
        snimak("soniox-posle-podesavanja", kartica)

        val pilula = Pilula(app, config, { 600 }) {}
        pilula.prikazi()
        val okvir = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }
            .get(pilula) as FrameLayout
        pilula.pregled("The meeting starts at noon.")
        ShadowLooper.runUiThreadTasks()
        snimak("soniox-pre-okvir", okvir)
        pilula.pregled("Paused, listening on this phone")
        ShadowLooper.runUiThreadTasks()
        assertEquals("Paused, listening on this phone", (okvir.getChildAt(0) as TextView).text.toString())
        snimak("soniox-posle-okvir", okvir)
        pilula.sakrij()
    }

    @Test fun kasniPrepisDopunjujeIstuStavku() {
        config.historySesije("first", "The draft")
        config.historySesije("second", "The draft")
        config.historySesije("first", "The draft is ready")
        config.historySesije("first", "The draft")
        assertEquals(listOf("The draft", "The draft is ready"), config.history())
    }
}
