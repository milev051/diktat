package studio.room211.diktat

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Okruzenje

/** Koji prozori znače da je korisnik prešao u drugu aplikaciju (1.131). */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class PrednjaAplikacijaTest {
    private fun prozor(tip: Int, paket: String, fokus: Boolean): AccessibilityWindowInfo {
        val p = AccessibilityWindowInfo.obtain()
        shadowOf(p).apply {
            setType(tip)
            setFocused(fokus)
            setRoot(AccessibilityNodeInfo.obtain().apply { packageName = paket })
        }
        return p
    }

    private fun vidi(vararg prozori: AccessibilityWindowInfo): String? {
        val c = Robolectric.buildService(InsertService::class.java).create()
        InsertService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(c.get())
        shadowOf(c.get()).setWindows(prozori.toList())
        try { return InsertService.aplikacija() } finally { c.destroy() }
    }

    private val app = AccessibilityWindowInfo.TYPE_APPLICATION

    @Test fun tastaturaIOkvirNeMenjajuAplikaciju() = assertEquals("com.example.chat", vidi(
        prozor(AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY, "studio.room211.diktat", false),
        prozor(AccessibilityWindowInfo.TYPE_INPUT_METHOD, "com.example.keyboard", false),
        prozor(app, "com.example.chat", true)))

    @Test fun zavesaINasiISistemskiProzoriNisuPrelazak() {
        assertNull(vidi(prozor(AccessibilityWindowInfo.TYPE_SYSTEM, "com.android.systemui", true),
            prozor(app, "com.example.chat", false)))
        for (p in listOf("studio.room211.diktat", "android", "com.google.android.permissioncontroller"))
            assertNull(p, vidi(prozor(app, p, true), prozor(app, "com.example.chat", false)))
    }

    @Test fun drugaAplikacijaIPocetniEkranSeVide() {
        assertEquals("com.example.launcher", vidi(prozor(app, "com.example.launcher", true)))
        assertEquals("com.example.mail", vidi(prozor(app, "com.example.chat", false), prozor(app, "com.example.mail", true)))
    }

    // ------------------------------------------------ izbor polja dodirom (1.133)

    private fun polje(lozinka: Boolean = false) = AccessibilityNodeInfo.obtain().apply {
        packageName = "com.example.chat"; isEditable = true; isPassword = lozinka
    }

    private fun saServisom(posao: (InsertService) -> Unit) {
        val c = Robolectric.buildService(InsertService::class.java).create()
        InsertService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(c.get())
        try { posao(c.get()) } finally { DictationService.proveriSlanje = null; c.destroy() }
    }

    @Test fun klikNaPoljeJesteIzborALozinkaIDiktatKojiNeTraceNisu() = saServisom { servis ->
        fun klik(cvor: AccessibilityNodeInfo) = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED).also {
            it.packageName = "com.example.chat"
            shadowOf(it).setSourceNode(cvor)
        }.let(servis::onAccessibilityEvent)
        klik(polje())
        assertNull("bez diktata se ne prati", servis.izbor.izabrano)
        var provera = 0
        DictationService.proveriSlanje = { provera++ }
        klik(polje(lozinka = true))
        assertNull(servis.izbor.izabrano)
        klik(polje())
        assertEquals(1L, servis.izbor.izabrano?.id)
        assertEquals(1, provera)
        InsertService.noviDiktat()
        assertNull(servis.izbor.izabrano)
    }

    @Test fun snimakEkranaNalaziPoljaUSvimProzorimaAplikacija() = saServisom { servis ->
        val prozori = listOf(app to true, app to false, AccessibilityWindowInfo.TYPE_INPUT_METHOD to false).map { (tip, fokus) ->
            prozor(tip, "com.example.chat", fokus).also {
                shadowOf(it).setRoot(AccessibilityNodeInfo.obtain().apply {
                    packageName = "com.example.chat"
                    shadowOf(this).addChild(polje())
                })
            }
        }
        shadowOf(servis).setWindows(prozori)
        val s = servis.snimiEkran(android.os.SystemClock.elapsedRealtime())!!
        assertEquals(2, s.polja.size)
        assertEquals(true, s.tastatura)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500))
        assertNull("kasno snimanje nije dokaz", servis.snimiEkran(android.os.SystemClock.elapsedRealtime() - 500))
    }

    @Test fun okvirJavljaDodirVanSebe() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val pilula = Pilula(ctx, Config(ctx), { 600 }) {}
        var dodira = 0
        pilula.naDodir = { dodira++ }
        pilula.prikazi()
        val v = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }.get(pilula) as android.view.View
        for (radnja in listOf(android.view.MotionEvent.ACTION_OUTSIDE, android.view.MotionEvent.ACTION_DOWN))
            assertEquals(false, v.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, radnja, 0f, 0f, 0)))
        assertEquals(1, dodira)
        val z = (v.layoutParams as android.view.WindowManager.LayoutParams).flags
        assertEquals(android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            z and android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        pilula.sakrij()
    }
}
