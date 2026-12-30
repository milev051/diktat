package studio.room211.diktat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import java.io.File
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

/** Snimci ekrana van telefona; rade samo kad je zadat DIKTAT_EKRANI. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnimciEkranaTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    @Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-night-xhdpi", application = android.app.Application::class)
    fun tamna() = snimi("tamna")

    @Test
    @Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-notnight-xhdpi", application = android.app.Application::class)
    fun svetla() = snimi("svetla")

    private fun snimi(tema: String) {
        val dir = System.getenv("DIKTAT_EKRANI")
        assumeNotNull(dir)
        val pref = context.getSharedPreferences("ivica", 0)
        pref.edit().putBoolean("ukljuceno", true).putInt("duzina", 320).commit()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        try {
            slika(activity.window.decorView, File(dir, "glavni-$tema.png"))
            Ivica.podesavanja(activity)
            val kartica = ShadowAlertDialog.getLatestAlertDialog()
                .findViewById<View>(android.R.id.content).findViewWithTag<View>("ivica-kartica")
            (kartica.parent as ViewGroup).removeView(kartica)
            slika(kartica, File(dir, "ivica-$tema.png"), 680)
            // Pregled trake dok su podešavanja otvorena: jači deo je zaštićen od Back.
            val traka = Ivica.Traka(activity).apply { minimumHeight = 1200 }
            slika(traka, File(dir, "traka-pregled-$tema.png"), 44)
        } finally {
            ShadowAlertDialog.getLatestAlertDialog()?.dismiss()
            org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
            pref.edit().clear().commit()
            Ivica.osvezi()
        }
    }

    private fun slika(view: View, fajl: File, sirina: Int = 822) {
        view.measure(View.MeasureSpec.makeMeasureSpec(sirina, View.MeasureSpec.EXACTLY),
            if (sirina == 822) View.MeasureSpec.makeMeasureSpec(1560, View.MeasureSpec.EXACTLY)
            else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, sirina, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(sirina, view.measuredHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        fajl.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
