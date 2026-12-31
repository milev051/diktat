package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class UpisUzivoTest {
    private class Diktat(stop: Boolean = true) {
        val upis = UpisUzivo<String>(stop)
        val delovi = mutableListOf<String>()
        fun vidi(polje: String? = "poruka", tekst: String = "Hello", prikaz: String = "Hello",
                 vreme: Long = 0, klik: Boolean = false, selekcija: Boolean = false,
                 kraj: Boolean = false, prima: Boolean = true) =
            upis.obradi(polje, tekst, prikaz, prikaz.isEmpty(), vreme, klik, selekcija, kraj) {
                if (prima) delovi.add(it) else false
            }
    }

    @Test fun hvataPrvoPoljeIVracaSeSamoSaNedostajucimTekstom() {
        val d = Diktat()
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(polje = null))
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(prikaz = ""))
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(polje = "drugo", tekst = "Hello world"))
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(polje = null, tekst = "Hello world"))
        d.vidi(tekst = "Hello world")
        assertEquals(listOf("Hello", " world"), d.delovi)
    }

    @Test fun naStopDrugoPoljeNeDobijaNista() {
        val d = Diktat()
        d.vidi()
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi("drugo", "Hello world", kraj = true))
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun bezPoljaUSredGovoraPrihvataPrvoPoljeNaStop() {
        val d = Diktat()
        d.vidi(polje = null)
        d.vidi(tekst = "Hello world", prikaz = "", kraj = true)
        assertEquals(listOf("Hello world "), d.delovi)
    }

    @Test fun slanjeEnteromTraziStabilnoPraznoPolje() {
        val d = Diktat()
        d.vidi()
        d.vidi()
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(prikaz = "", vreme = 300))
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(prikaz = "", vreme = 450))
        assertEquals(UpisUzivo.Stanje.POSLATO, d.vidi(prikaz = "", vreme = 500))
        d.vidi(polje = null, tekst = "Hello world", kraj = true)
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun klikBezPraznjenjaNeZaustavljaAPrazanTreperiBezStopa() {
        val d = Diktat()
        d.vidi()
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(klik = true))
        d.vidi(prikaz = "", klik = true, vreme = 50)
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(vreme = 110))
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(klik = true, vreme = 400))
        d.vidi(prikaz = "", klik = true, vreme = 450)
        assertEquals(UpisUzivo.Stanje.POSLATO, d.vidi(prikaz = "", vreme = 680))
    }

    @Test fun postepenoBrisanjeISelekcijaNisuSlanje() {
        val d = Diktat()
        d.vidi()
        d.vidi()
        d.vidi(prikaz = "Hell")
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(prikaz = "", vreme = 300))
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(prikaz = "", vreme = 600))
        d.vidi(selekcija = true)
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(prikaz = "", vreme = 900))
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(prikaz = "", vreme = 1200))
    }

    @Test fun iskljucenStopIPreradjeniTekstNePonavljajuPrviDeo() {
        val d = Diktat(stop = false)
        d.vidi()
        d.vidi(tekst = "Hello world", prikaz = "", klik = true, vreme = 400)
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "Hello, beautiful world", kraj = true))
        assertEquals(listOf("Hello", "world"), d.delovi)
    }

    @Test fun odbijeniUpisNeVezujePoljeNitiBrojiTekstKaoPredat() {
        val d = Diktat()
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(prima = false))
        d.vidi("drugo", tekst = "Hello again")
        assertEquals(listOf("Hello again"), d.delovi)
        assertTrue(znakSlanja("app:id/send_button"))
        assertTrue(znakSlanja("Pošalji"))
        assertFalse(znakSlanja("Resend"))
    }
}
