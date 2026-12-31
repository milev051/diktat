package studio.room211.diktat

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
}
