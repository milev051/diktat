package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class UpisUzivoTest {
    private class Diktat(stop: Boolean = true, mirMs: Long = 0) {
        val upis = UpisUzivo<String>(stop, mirMs = mirMs)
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

    @Test fun uDrugojAplikacijiStojiAPoslePovratkaStizeSve() {
        for (prvi in listOf("", "Hello")) {
            val d = Diktat()
            d.vidi(tekst = prvi, prikaz = "")
            // Isti identitet polja, druga aplikacija: ni tada ne sme.
            assertEquals(UpisUzivo.Stanje.VAN, d.vidi(tekst = "Hello big", app = "B", paket = "B"))
            assertEquals("promena_aplikacije", d.upis.razlog)
            assertEquals(UpisUzivo.Stanje.VAN, d.vidi(tekst = "Hello big", app = null, paket = "B"))
            assertEquals(UpisUzivo.Stanje.VAN, d.vidi(polje = null, tekst = "Hello big", paket = null))
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "Hello big world", prikaz = prvi))
            assertNull(d.upis.razlog)
            assertEquals("Hello big world", d.delovi.joinToString(""))
        }
    }

    @Test fun stopUDrugojAplikacijiNePredajeNista() {
        val d = Diktat()
        d.vidi()
        d.vidi(polje = null, app = "launcher", paket = null)
        assertEquals(UpisUzivo.Stanje.VAN, d.vidi("tudje", "Hello world", kraj = true, app = "B", paket = "B"))
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun praznoIliTudjePoljePoslePovratkaNijeNiSlanjeNiCilj() {
        for ((polje, sadrzaj) in listOf("poruka" to "", "poruka" to "Other draft", "drugo" to "Hello")) {
            val d = Diktat()
            d.vidi(prikaz = "")
            d.vidi()
            d.vidi(polje = null, app = "B", paket = null)
            for (t in listOf(100L, 400L, 900L))
                assertEquals(UpisUzivo.Stanje.VAN, d.vidi(polje, "Hello world", sadrzaj, t, klik = true))
            assertEquals(UpisUzivo.Stanje.VAN, d.vidi(polje, "Hello world", sadrzaj, 1000, kraj = true))
            assertEquals(listOf("Hello"), d.delovi)
        }
    }

    @Test fun slanjePoslePovratkaIDaljeZaustavlja() {
        val d = Diktat()
        d.vidi(prikaz = "")
        d.vidi(polje = null, app = "B", paket = null)
        d.vidi(tekst = "Hello world", prikaz = "Hello")
        d.vidi(tekst = "Hello world", prikaz = "Hello world", vreme = 100)
        d.vidi(tekst = "Hello world", prikaz = "", klik = true, vreme = 200)
        assertEquals(UpisUzivo.Stanje.POSLATO, d.vidi(tekst = "Hello world", prikaz = "", vreme = 400))
    }

    @Test fun poslednjaRecCekaSledecuMirZatvorenSegmentIliStop() {
        fun d() = Diktat(mirMs = 1_200).also { it.vidi(tekst = "one two", prikaz = "") }
        assertEquals(listOf("one"), d().delovi)
        assertEquals("one two", d().apply { vidi(tekst = "one two three", prikaz = "one") }.delovi.joinToString(""))
        assertEquals("one two", d().apply { vidi(tekst = "one two", prikaz = "one", vreme = 1_200) }.delovi.joinToString(""))
        assertEquals("one two", d().apply { vidi(tekst = "one two ", prikaz = "one") }.delovi.joinToString(""))
        assertEquals("one two ", d().apply { vidi(tekst = "one two", prikaz = "one", kraj = true) }.delovi.joinToString(""))
    }

    @Test fun obnovaVezeNastavljaBezPonavljanja() {
        for ((novi, ceo) in listOf(
            "one two free four five" to "one two three four five",   // ista rec, malo drugacija
            "One, two three. Four five" to "one two three Four five", // drugi znaci
        )) {
            val d = Diktat()
            d.vidi(tekst = "one two three", prikaz = "")
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "one two", prikaz = "one two three"))
            d.vidi(tekst = novi, prikaz = "one two three")
            assertEquals(ceo, d.delovi.joinToString(""))
        }
        val d = Diktat()
        d.vidi(tekst = "one two three", prikaz = "")
        assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "something else entirely now", prikaz = "one two three"))
        assertEquals("tekst_promenjen", d.upis.razlog)
        assertEquals(listOf("one two three"), d.delovi)
    }

    @Test fun poljeDrugeAplikacijeNeDobijaTekstNiPreNegoStoSePrelazakVidi() {
        val d = Diktat()
        d.vidi(polje = null, paket = null)
        for (app in listOf("A", null)) d.vidi("tudje", tekst = "Hello", app = app, paket = "B")
        assertEquals(emptyList<String>(), d.delovi)
        assertNull(d.upis.razlog)
        d.vidi()
        assertEquals(listOf("Hello"), d.delovi)
    }

    @Test fun nepoznatProzorNijePrelazak() {
        val d = Diktat()
        d.vidi()
        d.vidi(polje = null, app = null, paket = null)
        assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "Hello world"))
        assertNull(d.upis.razlog)
        assertEquals(listOf("Hello", " world"), d.delovi)
    }

    @Test fun slanjePreDiktiranogTekstaNijeStop() {
        val d = Diktat()
        d.vidi(tekst = "", prikaz = "typed by hand")
        for (t in listOf(100L, 400L))
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "", prikaz = "", klik = true, vreme = t))
    }

    @Test fun recIzViseDelovaIKasnijiZnakNeZaustavljajuUpis() {
        for (tok in listOf(
            listOf("Otvori progra", "Otvori program", "Otvori program sada", "Otvori program sada odmah"),
            listOf("Dobra reč", "Dobra reč,", "Dobra reč, zar", "Dobra reč, zar ne"),
        )) {
            val d = Diktat()
            tok.forEach { d.vidi(tekst = it, prikaz = d.delovi.joinToString("")) }
            d.vidi(tekst = tok.last(), kraj = true)
            assertEquals(tok.last(), d.delovi.joinToString("").trim())
        }
    }
}
