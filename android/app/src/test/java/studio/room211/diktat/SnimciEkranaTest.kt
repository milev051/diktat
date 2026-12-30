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
            val traka = Ivica.Traka(activity, false).apply { minimumHeight = 1200 }
            slika(traka, File(dir, "traka-pregled-$tema.png"), 44)
        } finally {
            ShadowAlertDialog.getLatestAlertDialog()?.dismiss()
            org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
            pref.edit().clear().commit()
            Ivica.osvezi()
        }
    }

    @Test
    @Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-night-xhdpi", application = android.app.Application::class)
    fun trakeIPanelTamna() = trakeIPanel("tamna")

    @Test
    @Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-notnight-xhdpi", application = android.app.Application::class)
    fun trakeIPanelSvetla() = trakeIPanel("svetla")

    /** Izmišljeni primeri preko izmišljene aplikacije; tastatura je nacrtana. */
    private fun trakeIPanel(tema: String) {
        val dir = System.getenv("DIKTAT_EKRANI")
        assumeNotNull(dir)
        val pref = context.getSharedPreferences("ivica", 0)
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val cfg = Config(context)
        val ekran = android.graphics.Rect(0, 48, 822, 1530)
        fun postavi(blok: android.content.SharedPreferences.Editor.() -> Unit) = pref.edit().apply(blok).commit()
        fun kartica(ime: String) {
            Ivica.podesavanja(activity)
            val dijalog = ShadowAlertDialog.getLatestAlertDialog()
            val k = dijalog.findViewById<View>(android.R.id.content).findViewWithTag<View>("ivica-kartica")
            (k.parent as ViewGroup).removeView(k)
            slika(k, File(dir, "$ime-$tema.png"), 680)
            scena(File(dir, "$ime-ekran-$tema.png"), tema, false) { trake(it, activity, ekran, listOf(true, false)) }
            dijalog.dismiss()
            org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
        }
        try {
            Ivica.pripremi(activity)
            postavi { putBoolean("ukljuceno", true); putString("strana", "both"); putInt("duzina", 280); putInt("sirina", 28); putInt("visina", 35) }
            kartica("obe-zajedno")
            Ivica.postaviIsto(false)
            Ivica.upisi("visina", false, 85); Ivica.upisi("duzina", false, 160)
            kartica("obe-odvojeno")
            Ivica.postaviIsto(true)
            postavi { putInt("visina", 70); putInt("duzina", 240) }
            for (t in listOf(false, true)) scena(File(dir, "traka-${if (t) "sa" else "bez"}-tastature-$tema.png"), tema, t) {
                trake(it, activity, ekran, listOf(false))
            }
            fun panel(ime: String, levo: Boolean, tastatura: Boolean) = scena(File(dir, "panel-$ime-$tema.png"), tema, tastatura) { platno ->
                trake(platno, activity, ekran, listOf(levo))
                val m = Ivica.mesto(activity, ekran, levo)
                val v = PanelIstorije.napravi(activity, cfg.zapisi())
                val p = PanelIstorije.mesto(activity, v, levo, m.centerY(), ekran)
                crtaj(platno, v, p)
            }
            panel("prazan", false, false)
            listOf("Can you send me the updated file before the meeting tomorrow?",
                "Shopping list: bread, milk, two lemons, coffee and something for dinner.",
                "I will be there in ten minutes.",
                "The second draft is much clearer. I would only shorten the introduction and move the example to the end of the page, so the main point comes first.",
                "Thanks, that works for me.").forEach(cfg::addHistory)
            panel("desno", false, false)
            panel("levo", true, false)
            panel("tastatura", false, true)
            scena(File(dir, "sacuvano-$tema.png"), tema, false) { platno ->
                val pilula = Pilula(context, cfg, { 600 }) {}
                pilula.prikazi(); pilula.poruka("Saved in history")
                org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
                val v = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }.get(pilula) as View
                val lp = v.layoutParams as android.view.WindowManager.LayoutParams
                crtaj(platno, v, android.graphics.Rect(lp.x, 68, lp.x + lp.width, 68 + lp.height))
                pilula.sakrij()
            }
        } finally {
            pref.edit().clear().commit()
            context.getSharedPreferences("diktat", 0).edit().clear().commit()
            Ivica.osvezi()
        }
    }

    private fun trake(platno: Canvas, activity: android.app.Activity, ekran: android.graphics.Rect, strane: List<Boolean>) {
        for (levo in strane) crtaj(platno, Ivica.Traka(activity, levo), Ivica.mesto(activity, ekran, levo))
    }

    private fun crtaj(platno: Canvas, v: View, m: android.graphics.Rect) {
        v.measure(View.MeasureSpec.makeMeasureSpec(m.width(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.height(), View.MeasureSpec.EXACTLY))
        v.layout(0, 0, m.width(), m.height())
        platno.save(); platno.translate(m.left.toFloat(), m.top.toFloat()); v.draw(platno); platno.restore()
    }

    private fun scena(fajl: File, tema: String, tastatura: Boolean, crtez: (Canvas) -> Unit) {
        val tamna = tema == "tamna"
        val slika = Bitmap.createBitmap(822, 1560, Bitmap.Config.ARGB_8888)
        val platno = Canvas(slika)
        val c = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun kutija(l: Float, g: Float, d: Float, o: Float, boja: Long) { c.color = boja.toInt(); platno.drawRoundRect(l, g, d, o, 24f, 24f, c) }
        platno.drawColor((if (tamna) 0xff101214 else 0xfff4f5f7).toInt())
        c.color = (if (tamna) 0xffffffff else 0xff000000).toInt(); c.textSize = 34f
        platno.drawText("Messages (sample app)", 40f, 110f, c)
        for (i in 0..5) kutija(if (i % 2 == 0) 60f else 300f, 190f + i * 130, if (i % 2 == 0) 520f else 760f, 290f + i * 130, if (tamna) 0xff23272b else 0xffe1e5ea)
        val dno = if (tastatura) 960f else 1500f
        kutija(60f, dno - 90, 760f, dno - 14, if (tamna) 0xff2d3237 else 0xffffffff)
        if (tastatura) {
            c.color = (if (tamna) 0xff1b1d20 else 0xffd5d9de).toInt(); platno.drawRect(0f, 960f, 822f, 1560f, c)
            for (r in 0..3) for (k in 0..9) kutija(12f + k * 80, 1010f + r * 120, 84f + k * 80, 1110f + r * 120, if (tamna) 0xff34383d else 0xffffffff)
        }
        crtez(platno)
        fajl.outputStream().use { slika.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Dozvola ostala od verzije bez gestova: servis radi, a dodir ne moze da prosledi. */
    @Test
    @Okruzenje(sdk = [34], qualifiers = "w411dp-h780dp-night-xhdpi", application = android.app.Application::class)
    fun uputstvoZaStaruDozvolu() {
        val servis = Robolectric.buildService(InsertService::class.java).create()
        val polje = InsertService::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val pref = context.getSharedPreferences("ivica", 0)
        try {
            polje.set(null, servis.get())
            pref.edit().putBoolean("ukljuceno", true).commit()
            val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
            Ivica.pripremi(activity)
            Ivica.podesavanja(activity)
            val dijalog = ShadowAlertDialog.getLatestAlertDialog()
            val k = dijalog.findViewById<View>(android.R.id.content).findViewWithTag<View>("ivica-kartica")
            org.junit.Assert.assertEquals(View.VISIBLE, k.findViewWithTag<View>("ivica-dodir").visibility)
            (k.parent as ViewGroup).removeView(k)
            System.getenv("DIKTAT_EKRANI")?.let { slika(k, File(it, "ivica-stara-dozvola.png"), 822) }
            dijalog.dismiss()
            org.robolectric.shadows.ShadowLooper.runUiThreadTasks()
        } finally {
            polje.set(null, null)
            servis.destroy()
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
