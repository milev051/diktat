package studio.room211.diktat

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.room211.diktat.Pokretanje.Radnja

/** 1.113: zakljucan telefon ili ugasen ekran ne pokrece snimanje. */
class PokretanjeTest {

    private val start = listOf(DictationService.ACTION_TOGGLE, DictationService.ACTION_START)

    @Test
    fun snimaSeSamoUzUpaljenEkranIOtkljucanTelefon() {
        assertTrue(Pokretanje.dozvoljeno(ekranUpaljen = true, zakljucan = false))
        assertFalse(Pokretanje.dozvoljeno(ekranUpaljen = true, zakljucan = true))
        assertFalse(Pokretanje.dozvoljeno(ekranUpaljen = false, zakljucan = true))
        // Telefon bez podesenog zakljucavanja, ugasen ekran.
        assertFalse(Pokretanje.dozvoljeno(ekranUpaljen = false, zakljucan = false))
    }

    @Test
    fun novoSnimanjeZavisiOdZakljucavanja() {
        for (a in start) {
            assertEquals(Radnja.POKRENI, Pokretanje.radnja(a, false, false, sme = true))
            assertEquals(Radnja.ODBIJ, Pokretanje.radnja(a, false, false, sme = false))
        }
    }

    @Test
    fun stopIOtkazRadeUvek() {
        for (sme in listOf(true, false)) {
            assertEquals(Radnja.ZAUSTAVI, Pokretanje.radnja(DictationService.ACTION_TOGGLE, true, false, sme))
            assertEquals(Radnja.ZAVRSI_ODMAH, Pokretanje.radnja(DictationService.ACTION_TOGGLE, false, true, sme))
            assertEquals(Radnja.ZAUSTAVI, Pokretanje.radnja(DictationService.ACTION_STOP, true, false, sme))
            assertEquals(Radnja.ZAVRSI_ODMAH, Pokretanje.radnja(DictationService.ACTION_STOP, false, true, sme))
            assertEquals(Radnja.UGASI, Pokretanje.radnja(DictationService.ACTION_RESET, true, false, sme))
            assertEquals(Radnja.NISTA, Pokretanje.radnja(DictationService.ACTION_START, true, false, sme))
            assertEquals(Radnja.NISTA, Pokretanje.radnja(null, false, false, sme))
        }
    }

    @Test
    fun odbijenPritisakNePraviServisAliStopStizeDoAktivnog() {
        assertFalse(Pokretanje.trebaServis(servisAktivan = false, sme = false))
        assertTrue(Pokretanje.trebaServis(servisAktivan = false, sme = true))
        assertTrue(Pokretanje.trebaServis(servisAktivan = true, sme = false))
    }

    @Test
    fun pritisakKojiJeProbudioEkranNeVazi() {
        val e = Pokretanje.Ekran()
        assertFalse(e.tekProbudjen(0))              // pracenje ne radi: ne blokira
        e.dogadjaj(Intent.ACTION_SCREEN_OFF, 1_000)
        assertTrue(e.tekProbudjen(60_000))          // vest o paljenju jos nije stigla
        e.dogadjaj(Intent.ACTION_SCREEN_ON, 60_000)
        assertTrue(e.tekProbudjen(61_000))
        assertFalse(e.tekProbudjen(61_500))
    }

    @Test
    fun pokretanjeKojeJeCekaloOtkljucavanjeNeVazi() {
        val e = Pokretanje.Ekran()
        e.dogadjaj(Intent.ACTION_SCREEN_ON, 1_000)
        e.dogadjaj(Intent.ACTION_USER_PRESENT, 20_000)
        assertTrue(e.tekProbudjen(20_300))
        assertFalse(e.tekProbudjen(20_700))
    }

    @Test
    fun prekidPracenjaNeOstavljaTasterBlokiran() {
        val e = Pokretanje.Ekran()
        e.dogadjaj(Intent.ACTION_SCREEN_OFF, 1_000)
        e.zaboravi()
        assertFalse(e.tekProbudjen(2_000))
    }

    @Test
    fun istiPritisakDvaputNijeStartPaStop() {
        assertTrue(Pokretanje.dvostruko(1_000, 1_050))
        assertFalse(Pokretanje.dvostruko(1_000, 1_400))
        assertFalse(Pokretanje.dvostruko(Long.MIN_VALUE / 2, 5))
    }
}
