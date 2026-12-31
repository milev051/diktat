package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class UpisUzivoTest {
    private class Diktat(stop: Boolean = true) {
        val upis = UpisUzivo<String>(stop)
        val delovi = mutableListOf<String>()
        fun vidi(polje: String? = "poruka", tekst: String = "Hello", prikaz: String = "Hello",
                 vreme: Long = 0, klik: Boolean = false, selekcija: Boolean = false,
                 kraj: Boolean = false, prima: Boolean = true,
                 app: String? = "A", paket: String? = "A") =
            upis.obradi(polje, tekst, prikaz, prikaz.isEmpty(), vreme, klik, selekcija, kraj, app, paket) {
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

    @Test fun odbijeniUpisNeBrojiTekstKaoPredat() {
        val d = Diktat()
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(prima = false))
        d.vidi(tekst = "Hello again")
        assertEquals(listOf("Hello again"), d.delovi)
        assertTrue(znakSlanja("app:id/send_button"))
        assertTrue(znakSlanja("Pošalji"))
        assertFalse(znakSlanja("Resend"))
    }

    @Test fun poljeSaPocetkaSeVezujePrePrveReci() {
        val d = Diktat()
        d.vidi("poruka", tekst = "", prikaz = "")
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi("drugo", tekst = "Hello", prikaz = ""))
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi("drugo", tekst = "Hello", prikaz = "", kraj = true))
        assertEquals(emptyList<String>(), d.delovi)
    }

    @Test fun drugaAplikacijaPrekidaUpisDoKrajaIPosleRanijegUpisa() {
        for (prvi in listOf("", "Hello")) {
            val d = Diktat()
            d.vidi(tekst = prvi, prikaz = "")
            // Isti identitet polja, druga aplikacija: ni tada ne sme.
            assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "Hello world", app = "B", paket = "B"))
            assertTrue(d.upis.prekinut)
            // Povratak u isto polje i Stop u njemu ne nastavljaju upis.
            assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "Hello world"))
            assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "Hello world", kraj = true))
            assertEquals(listOf(prvi).filter { it.isNotEmpty() }, d.delovi)
        }
    }

    @Test fun pocetniEkranBezPoljaPrekidaUpis() {
        val d = Diktat()
        d.vidi()
        d.vidi(polje = null, app = "launcher", paket = null)
        d.vidi(tekst = "Hello world", kraj = true)
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun poljeDrugeAplikacijeNeDobijaTekstNiPreNegoStoSePrelazakVidi() {
        val d = Diktat()
        d.vidi(polje = null, paket = null)
        for (app in listOf("A", null)) d.vidi("tudje", tekst = "Hello", app = app, paket = "B")
        assertEquals(emptyList<String>(), d.delovi)
        assertFalse(d.upis.prekinut)
        d.vidi()
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun nepoznatProzorNijePrelazak() {
        val d = Diktat()
        d.vidi()
        d.vidi(polje = null, app = null, paket = null)
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "Hello world"))
        assertFalse(d.upis.prekinut)
        assertEquals(listOf("Hello", " world"), d.delovi)
    }

    @Test fun slanjePreDiktiranogTekstaNijeStop() {
        val d = Diktat()
        d.vidi(tekst = "", prikaz = "typed by hand")
        for (t in listOf(100L, 400L))
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "", prikaz = "", klik = true, vreme = t))
    }
}
