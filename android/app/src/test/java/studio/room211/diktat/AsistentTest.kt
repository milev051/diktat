package studio.room211.diktat

import android.content.Intent
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Okruzenje
import org.robolectric.shadows.ShadowSystemClock

/** 1.126: drugi pritisak bočnog tastera uvek stigne do servisa kao Stop. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class AsistentTest {
    private val app = RuntimeEnvironment.getApplication()
    private val redovi = CopyOnWriteArrayList<String>()
    private val staroUpisi = Potrosnja.upisi

    init {
        Potrosnja.upisi = { redovi += it }
        Pokretanje.poslednjiAsistent = Long.MIN_VALUE / 2     // sat testa krece iznova
    }

    @After fun posle() { Potrosnja.upisi = staroUpisi }

    private fun protekne(ms: Long) = ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(ms))
    private val assist = Intent(Intent.ACTION_ASSIST)
    private val glas = Intent("android.intent.action.VOICE_COMMAND")

    @Test
    fun drugiPritisakJeStopIKrozOnNewIntent() {
        protekne(10_000)
        val prva = Robolectric.buildActivity(AssistActivity::class.java, assist).create()
        assertEquals(DictationService.ACTION_TOGGLE, shadowOf(app).nextStartedService.action)
        assertTrue(prva.get().isFinishing)
        val servis = Robolectric.buildService(DictationService::class.java).create()
        try {
            protekne(5_000)
            // Ista, jos neunistena aktivnost: do 1.125 je ovaj pritisak nestajao.
            prva.newIntent(glas)
            assertEquals(DictationService.ACTION_TOGGLE, shadowOf(app).nextStartedService.action)
            protekne(5_000)
            Robolectric.buildActivity(AssistActivity::class.java, assist).create()
            val komanda = shadowOf(app).nextStartedService
            assertEquals(DictationService.ACTION_TOGGLE, komanda.action)
            servis.get().onStartCommand(komanda.setAction(DictationService.ACTION_STOP), 0, 1)
            assertTrue(redovi.toString(), redovi.any { "ulaz=onNewIntent aktivan=true" in it && "odluka=poslato" in it })
            assertTrue(redovi.toString(), redovi.any { it.startsWith("asistent radnja=") })
        } finally {
            servis.destroy()
        }
    }

    @Test
    fun dvaOkidanjaJednogPritiskaSuJednaKomanda() {
        protekne(10_000)
        Robolectric.buildActivity(AssistActivity::class.java, assist).create()
        protekne(60)
        Robolectric.buildActivity(AssistActivity::class.java, glas).create()
        assertEquals(DictationService.ACTION_TOGGLE, shadowOf(app).nextStartedService.action)
        assertNull(shadowOf(app).nextStartedService)
        assertTrue(redovi.last(), "odluka=duplikat" in redovi.last())
    }
}
