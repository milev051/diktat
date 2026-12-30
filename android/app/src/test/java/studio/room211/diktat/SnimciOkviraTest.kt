package studio.room211.diktat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import java.io.File
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Okvir preko bele, crne i šarene pozadine, samo uz DIKTAT_EKRANI. API 30: podloga kao sa uključenom Pristupačnošću. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Okruzenje(sdk = [30], qualifiers = "w411dp-h891dp-xhdpi", application = android.app.Application::class)
class SnimciOkviraTest {
    private val ctx = RuntimeEnvironment.getApplication()

    @Test
    fun okvirPrekoPozadina() {
        val dir = System.getenv("DIKTAT_EKRANI")
        assumeNotNull(dir)
        val slika = Bitmap.createBitmap(822, 1080, Bitmap.Config.ARGB_8888)
        val platno = Canvas(slika)
        val cetka = Paint(Paint.ANTI_ALIAS_FLAG)
        val poruke = listOf("", "This is a sample dictation that wraps to a second line in the frame.")
        for ((red, pozadina) in listOf(0xffffffff.toInt(), 0xff000000.toInt(), 0).withIndex()) {
            val gore = red * 360f
            for (i in 0 until 12) {
                cetka.color = if (pozadina != 0) pozadina else android.graphics.Color.HSVToColor(floatArrayOf(i * 30f, 0.9f, 1f))
                platno.drawRect(i * 68.5f, gore, (i + 1) * 68.5f, gore + 360, cetka)
            }
            cetka.color = if (red == 0) 0xff000000.toInt() else 0xffffffff.toInt()
            cetka.textSize = 30f
            for (k in 1..8) platno.drawText("Text of the app behind the frame, line $k", 40f, gore + k * 42, cetka)
            for ((n, poruka) in poruke.withIndex()) {
                val pilula = Pilula(ctx, Config(ctx), { 600 }) {}
                pilula.prikazi()
                val v = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }.get(pilula) as FrameLayout
                fun rasporedi() = repeat(4) {
                    ShadowLooper.runUiThreadTasks()
                    val p = v.layoutParams as WindowManager.LayoutParams
                    v.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(p.height, View.MeasureSpec.EXACTLY))
                    v.layout(0, 0, p.width, p.height)
                }
                rasporedi()
                if (poruka.isNotEmpty()) pilula.pregled(poruka)
                rasporedi()
                platno.save()
                platno.translate(20f, gore + 30 + n * 130)
                v.draw(platno)
                platno.restore()
                pilula.sakrij()
            }
        }
        File(dir, "okvir.png").outputStream().use { slika.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
