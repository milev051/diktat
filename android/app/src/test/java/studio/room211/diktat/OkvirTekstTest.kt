package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Test

class OkvirTekstTest {
    @Test fun pocetakOstajeDokNemaPunoRedova() {
        val poceci = (0 until OkvirTekst.PRAG_REDOVA).map { it * 40 }
        assertEquals(0, OkvirTekst.noviPocetak(0, poceci))
    }

    @Test fun odbacujuSeSamoCeliRedovi() {
        val poceci = (0..OkvirTekst.PRAG_REDOVA).map { it * 40 }
        val novi = OkvirTekst.noviPocetak(100, poceci)
        // Novi pocetak je tacno pocetak reda, ZADRZI_REDOVA od kraja.
        assertEquals(100 + poceci[poceci.size - OkvirTekst.ZADRZI_REDOVA], novi)
    }

    @Test fun kraciTekstVracaPocetakNaNulu() {
        assertEquals(0, OkvirTekst.vidljiviPocetak("kratko", 50))
        assertEquals(3, OkvirTekst.vidljiviPocetak("dugacak tekst", 3))
    }

    @Test fun pomakPokazujePoslednjiRed() {
        assertEquals(0, OkvirTekst.pomak(40, 57))
        assertEquals(19, OkvirTekst.pomak(76, 57))
    }

    @Test fun okvirRasteRedPoRedDoPet() {
        assertEquals(listOf(1, 1, 2, 3, 4, 5, 5, 5), listOf(0, 1, 2, 3, 4, 5, 6, 40).map { OkvirTekst.redovaOkvira(it, 5) })
    }

    @Test fun visinaOkviraJeCeoBrojRedovaPlusLuft() {
        assertEquals(57 + 2 * 36, OkvirTekst.visinaOkvira(1, 57, 36))
        assertEquals(5 * 57 + 2 * 36, OkvirTekst.visinaOkvira(5, 57, 36))
        assertEquals(57 + 2 * 36, OkvirTekst.visinaOkvira(0, 57, 36))
    }

    // 1.105: sa includeFontPadding jedan red je visi od lineHeight, pa okvir
    // od jednog reda sece donji deo slova u natpisu „Listening…”.
    @Test fun trakaBezDodatnogLuftaFonta() {
        val izvor = java.io.File("src/main/java/studio/room211/diktat/Pilula.kt").readText()
        org.junit.Assert.assertTrue(izvor.contains("includeFontPadding = false"))
        org.junit.Assert.assertFalse(izvor.contains("includeFontPadding = true"))
    }
}
