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
}
