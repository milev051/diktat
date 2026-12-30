package studio.room211.diktat

import android.graphics.Path
import android.graphics.PathMeasure
import android.os.Looper
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DodirIviceTest {
    @Test fun dodirNaPocetnojTackiIDugPritisak() {
        val dodir = DodirIvice(13f, 290f, 100)
        dodir.dodaj(15f, 291f)
        for ((kraj, ocekivano) in listOf(190L to 16L, 800L to 700L)) {
            val zavrsen = dodir.zavrsi(SmerIvice.CEKA, kraj)
            assertEquals(ocekivano, zavrsen.ms)
            val gest = android.accessibilityservice.GestureDescription.StrokeDescription(zavrsen.put, 0, zavrsen.ms)
            val granica = android.graphics.RectF()
            gest.path.computeBounds(granica, true)
            assertEquals(13f, granica.left, 0.01f)
            assertEquals(290f, granica.top, 0.01f)
        }
    }

    @Test fun skrolCuvaPutanjuITrajanje() {
        val dodir = DodirIvice(400f, 100f, 100)
        dodir.dodaj(400f, 150f)
        dodir.dodaj(420f, 150f)
        val zavrsen = dodir.zavrsi(SmerIvice.USPRAVNO, 380)
        assertEquals(280L, zavrsen.ms)
        assertEquals(70f, PathMeasure(zavrsen.put, false).length, 0.01f)
    }

    @Test fun trakaZadrzavaSamoPotezKaUnutra() {
        for (levo in listOf(true, false)) {
            val x = if (levo) 1f else -1f
            assertEquals(SmerIvice.CEKA, smerIvice(2f, 3f, levo, 8f))
            assertEquals(SmerIvice.USPRAVNO, smerIvice(x * 5, 30f, levo, 8f))
            assertEquals(SmerIvice.NAPOLJE, smerIvice(-x * 20, 0f, levo, 8f))
            assertEquals(SmerIvice.KA_UNUTRA, smerIvice(x * 54, 0f, levo, 8f))
            val potez = PotezIvice(levo, 54f)
            potez.pomak(x * 54f)
            potez.pomak(x * 54f)
            assertTrue(potez.spreman)
        }
    }

    /** Traka, sat i sistem u rukama testa. */
    private class Proba {
        var sada = 1_000L
        var kadar: (() -> Unit)? = null
        var rok: (() -> Unit)? = null
        var rokMs = 0L
        var potvrda: (Boolean) -> Unit = {}
        var smeta: String? = null
        var odbija: String? = null
        val nedodirljive = mutableSetOf<String>()
        val poslato = mutableListOf<String>()
        val redovi = mutableListOf<String>()
        val prosledi = ProslediDodir(
            posleKadrova = { kadar = it },
            zakaziRok = { ms, posao -> rokMs = ms; rok = posao; ({ rok = null }) },
            sat = { sada },
            zabelezi = { redovi += it },
        )
        fun pusti(ime: String, traka: String = "desna", prozor: Boolean = true) =
            prosledi.dodaj(Predaja(SnimljenDodir(Path(), 16, 5f, 7f), sada, traka,
                propusti = { nedodirljive += traka; prozor },
                vrati = { nedodirljive -= traka },
                smeta = { smeta },
                posalji = {
                    assertTrue("traka mora prva da propusti dodir", traka in nedodirljive)
                    potvrda = it
                    if (odbija == null) poslato += ime
                    odbija
                }))
        fun kadrovi(ms: Long = 48) { sada += ms; kadar.also { kadar = null }?.invoke() }
        fun istekao() { sada += rokMs; rok.also { rok = null }?.invoke() }
    }

    @Test fun jedanDodirIdeJednomPoslePropustanjaITekTadaSeTrakaVraca() {
        val p = Proba()
        p.pusti("a")
        assertTrue(p.poslato.isEmpty())
        p.kadrovi()
        assertEquals(listOf("a"), p.poslato)
        assertEquals(setOf("desna"), p.nedodirljive)
        p.sada += 20
        p.potvrda(true)
        p.potvrda(true)
        assertNull(p.rok)
        assertTrue(p.nedodirljive.isEmpty())
        assertEquals(listOf("dodir ishod=potvrdjeno predato=1 predaja_ms=48 ukupno_ms=68 gest_ms=16 ponovljeno=0"), p.redovi)
    }

    @Test fun sporTelefonIpakPredajeATrakaCekaPredaju() {
        val p = Proba()
        p.pusti("a")
        assertTrue("rok mora biti posle najstarije predaje", p.rokMs > ProslediDodir.NAJSTARIJE_MS)
        p.kadrovi(300)
        assertEquals(listOf("a"), p.poslato)
        assertEquals(16 + ProslediDodir.ROK_MS, p.rokMs)
        val q = Proba()
        q.pusti("a")
        q.kadrovi(301)
        assertTrue(q.poslato.isEmpty())
        assertTrue(q.redovi.single(), "odbaceno razlog=zastarelo predato=0" in q.redovi.single())
    }

    @Test fun svakiNeuspehVracaTrakuIOstavljaRazlog() {
        fun proba(ocekivano: String, uradi: Proba.() -> Unit) {
            val p = Proba()
            p.uradi()
            assertTrue(p.nedodirljive.isEmpty())
            assertFalse(p.prosledi.aktivno)
            assertTrue(p.redovi.single(), "ishod=$ocekivano " in p.redovi.single())
        }
        proba("odbijeno razlog=sistem") { odbija = "sistem"; pusti("a"); kadrovi() }
        proba("odbijeno razlog=prozor") { pusti("a", prozor = false) }
        proba("odbaceno razlog=zakljucano") { smeta = "zakljucano"; pusti("a"); kadrovi() }
        proba("odbaceno razlog=nema_kadra") { pusti("a"); istekao(); kadrovi(); assertTrue(poslato.isEmpty()) }
        proba("otkazano") { pusti("a"); kadrovi(); potvrda(false) }
        proba("bez_potvrde") { pusti("a"); kadrovi(); istekao(); potvrda(true); assertEquals(1, poslato.size) }
        proba("odbaceno razlog=traka_uklonjena") { pusti("a"); prosledi.otkazi("desna"); kadrovi(); assertTrue(poslato.isEmpty()) }
    }

    @Test fun drugiBrziDodirCekaRedATreciSeBelezi() {
        val p = Proba()
        p.pusti("a")
        // Drugi prst je na traci pre nego što je prvi predat: predaja čeka da se digne.
        assertFalse(p.prosledi.prst { true })
        p.kadrovi()
        assertTrue(p.poslato.isEmpty())
        p.sada += 400
        p.pusti("b")
        p.prosledi.prstDignut()
        assertEquals(listOf("a"), p.poslato)
        p.pusti("c")
        assertTrue("razlog=red_pun" in p.redovi.single())
        p.potvrda(true)
        assertEquals(setOf("desna"), p.nedodirljive)
        p.kadrovi()
        assertEquals(listOf("a", "b"), p.poslato)
        p.potvrda(true)
        assertTrue(p.nedodirljive.isEmpty())
        assertFalse(p.prosledi.aktivno)
    }

    @Test fun rokNeGubiDodirDokJeDrugiPrstNaTraci() {
        val p = Proba()
        p.pusti("a")
        p.prosledi.prst { false }
        p.kadrovi()
        p.istekao()
        assertTrue(p.prosledi.aktivno)
        p.prosledi.prstDignut()
        assertEquals(listOf("a"), p.poslato)
    }

    @Test fun gestKojiPadneNaTrakuPonavljaSeSamoJednom() {
        val p = Proba()
        p.pusti("a")
        p.kadrovi()
        assertTrue(p.prosledi.prst { it.x == 5f && it.y == 7f })
        p.potvrda(true)
        assertTrue(p.prosledi.aktivno)
        p.kadrovi()
        assertEquals(2, p.poslato.size)
        assertTrue(p.prosledi.prst { true })
        p.potvrda(true)
        assertEquals(2, p.poslato.size)
        assertTrue(p.redovi.single(), "odbijeno razlog=vraceno_traci" in p.redovi.single())
        assertTrue(p.nedodirljive.isEmpty())
    }

    @Test fun dveTrakeSvakaPropustaSvojDodir() {
        val p = Proba()
        p.pusti("a", "leva")
        p.pusti("b", "desna")
        p.kadrovi()
        assertEquals(setOf("leva"), p.nedodirljive)
        p.prosledi.otkazi("desna")
        p.potvrda(true)
        assertEquals(listOf("a"), p.poslato)
        p.pusti("c", "desna")
        p.kadrovi()
        assertEquals(setOf("desna"), p.nedodirljive)
        assertEquals(listOf("a", "c"), p.poslato)
    }

    @Test fun uputstvoZaStaruDozvolu() {
        assertEquals("Taps on the strip can't reach the app below yet. In Accessibility, turn Diktat off, then on again.",
            Ivica.pomocZaDodir(true))
        assertTrue("Turn on Diktat in Accessibility" in Ivica.pomocZaDodir(false))
    }

    @Test fun prozoriPrikazaNeZadrzavajuDodireNiKadSePreklope() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Ivica.pripremi(ctx)
        val tip = android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val mikrofon = Ivica.prozor(tip, 100, 50, 0, 50, dodir = false)
        val okvir = Pilula.zastavice(true)
        val maska = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        assertTrue(mikrofon.flags and maska != 0)
        assertTrue(okvir and maska != 0)
        val a = propusnaNeprovidnost(ctx, tip)
        val limit = ctx.getSystemService(android.hardware.input.InputManager::class.java)
            .maximumObscuringOpacityForTouch
        assertEquals(a, mikrofon.alpha, 0.001f)
        assertTrue(1 - (1 - a) * (1 - a) <= limit + 0.001f)
        assertEquals(1f, propusnaNeprovidnost(ctx,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY), 0f)
    }

    @Test fun panelPamtiSamoDodirKojiGaJeZatvorio() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val panel = PanelIstorije.napravi(ctx, emptyList())
        val dodir = android.view.MotionEvent.obtain(42L, 42L,
            android.view.MotionEvent.ACTION_OUTSIDE, 20f, 50f, 0)
        try {
            assertTrue(panel.dispatchTouchEvent(dodir))
            assertTrue(PanelIstorije.zatvoriDodirom(42L))
            assertFalse(PanelIstorije.zatvoriDodirom(43L))
        } finally {
            dodir.recycle()
        }
    }

    @Test fun predajaCekaTriKadra() {
        val stari = ShadowChoreographer.getFrameDelay()
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        try {
            val pocetak = SystemClock.uptimeMillis()
            var cekanje = -1L
            posleKadrova { cekanje = SystemClock.uptimeMillis() - pocetak }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(90))
            assertEquals(48L, cekanje)
        } finally {
            ShadowChoreographer.setFrameDelay(stari)
        }
    }
}
