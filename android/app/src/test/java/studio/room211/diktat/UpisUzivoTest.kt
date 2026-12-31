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
                 app: String? = "A", paket: String? = "A",
                 izbor: Long = 0, doDodira: String = "", bezDodira: Boolean = true) =
            upis.obradi(polje, tekst, prikaz, prikaz.isEmpty(), vreme, klik, selekcija, kraj, app, paket, izbor, doDodira, bezDodira) {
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

    @Test fun rucniTekstPoslatDugmetomJesteStopABezDugmetaNije() {
        for (kasniKlik in listOf(0L, 150L)) {
            val d = Diktat()
            d.vidi(tekst = "", prikaz = "typed by hand")
            d.vidi(tekst = "Hello", prikaz = "typed by hand", vreme = 50, prima = false)
            d.vidi(tekst = "Hello", prikaz = "", klik = kasniKlik == 0L, vreme = 100)
            assertEquals(UpisUzivo.Stanje.OKVIR, d.vidi(tekst = "Hello", prikaz = "", klik = true, vreme = 100 + kasniKlik))
            assertEquals(UpisUzivo.Stanje.POSLATO, d.vidi(tekst = "Hello", prikaz = "", vreme = 180 + kasniKlik))
            assertEquals(emptyList<String>(), d.delovi)
        }
        val d = Diktat()
        d.vidi(tekst = "", prikaz = "typed by hand")
        for (t in listOf(100L, 300L, 600L, 900L))
            assertNotEquals(UpisUzivo.Stanje.POSLATO, d.vidi(tekst = "", prikaz = "", vreme = t))
        // Korisnik je sam obrisao tekst, pa kasniji dodir na dugme nije slanje.
        for (t in listOf(1000L, 1300L))
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi(tekst = "", prikaz = "", klik = true, vreme = t))
    }

    // ---------------------------------------------------------- 1.133

    /** Send u polju [polje]: dugmetom, ili tasterom (bez dogadjaja klika). */
    private fun salje(d: Diktat, polje: String, app: String, ceo: String, dugme: Boolean, prekid: Boolean = false) {
        fun v(p: String?, prikaz: String, t: Long, klik: Boolean = false) =
            d.vidi(p, ceo, prikaz, t, klik, app = app, paket = p?.let { app })
        assertEquals(UpisUzivo.Stanje.POLJE, v(polje, "Hello there", 5_000))
        val sadrzaj = "Hello there" + d.delovi.joinToString("")
        assertEquals(UpisUzivo.Stanje.POLJE, v(polje, sadrzaj, 5_010, dugme))
        if (prekid) v(null, "", 5_015)
        v(polje, "", 5_020, dugme)
        assertEquals(if (dugme) 80L else 180L, d.upis.doPotvrde(5_020))
        val rok = if (dugme) 80L else 180L
        assertEquals(UpisUzivo.Stanje.OKVIR, v(polje, "", 5_020 + rok - 1))
        assertEquals(UpisUzivo.Stanje.POSLATO, v(polje, "", 5_020 + rok))
    }

    /** Svi nacini na koje polje postaje cilj, pa Send u njemu. */
    @Test fun slanjeRadiZaSvakiNacinIzboraPolja() {
        val nacini = mapOf<String, (Diktat) -> Pair<String, String>>(
            "na pocetku" to { d -> d.vidi("p", "", ""); "p" to "A" },
            "naknadno, ista aplikacija" to { d ->
                d.vidi(null, "Hello", paket = null)
                d.vidi("p", "Hello", "", izbor = 1, bezDodira = false); "p" to "A"
            },
            "sa pocetnog ekrana" to { d ->
                d.vidi(null, "Hello", app = "launcher", paket = null)
                d.vidi("p", "Hello", "", izbor = 1, bezDodira = false); "p" to "A"
            },
            "posle povratka" to { d ->
                d.vidi("p", "Hello", "")
                d.vidi(null, "Hello", app = "B", paket = null)
                d.vidi("p", "Hello", "Hello"); "p" to "A"
            },
            "druga aplikacija" to { d ->
                d.vidi("p", "Hello", "")
                d.vidi("q", "Hello", "", app = "B", paket = "B", izbor = 1, doDodira = "Hello", bezDodira = false); "q" to "B"
            },
            "drugo polje, ista aplikacija" to { d ->
                d.vidi("p", "Hello", "")
                d.vidi("q", "Hello", "", izbor = 1, doDodira = "Hello", bezDodira = false); "q" to "A"
            },
            "vraceno dodirom" to { d ->
                d.vidi("p", "Hello", "")
                d.vidi("q", "Hello", "", app = "B", paket = "B", izbor = 1, doDodira = "Hello", bezDodira = false)
                d.vidi("p", "Hello", "Hello", izbor = 2, doDodira = "Hello", bezDodira = false); "p" to "A"
            },
        )
        for ((ime, izaberi) in nacini) for (dugme in listOf(true, false)) for (prekid in listOf(true, false)) {
            val d = Diktat()
            val (polje, app) = izaberi(d)
            runCatching { salje(d, polje, app, "Hello there", dugme, prekid) }
                .onFailure { throw AssertionError("$ime, dugme=$dugme, prekid=$prekid", it) }
        }
    }

    @Test fun prvoDodirnutoPoljeDobijaSve() {
        for (app in listOf("A", "B")) {
            val d = Diktat()
            d.vidi(null, "Hello", paket = null)
            // Fokus bez dodira na polje: nista.
            d.vidi("p", "Hello big", "", app = app, paket = app, bezDodira = false)
            assertEquals(emptyList<String>(), d.delovi)
            assertEquals(if (app == "A") "polje_nije_izabrano" else "promena_aplikacije", d.upis.razlog)
            d.vidi("p", "Hello big world", "", app = app, paket = app, izbor = 1, doDodira = "Hello big", bezDodira = false)
            assertEquals(listOf("Hello big world"), d.delovi)
            assertEquals(1, d.upis.izbora)
        }
    }

    @Test fun sledecePoljeDobijaSamoReciPosleDodira() {
        val d = Diktat(mirMs = 1_200)
        fun b(tekst: String, prikaz: String, t: Long, izbor: Long = 0) = d.vidi("q", tekst, prikaz, t,
            app = "B", paket = "B", izbor = izbor, doDodira = "one two three pro", bezDodira = false)
        d.vidi("p", "one two ", "")
        assertEquals(UpisUzivo.Stanje.VAN, b("one two three ", "", 100))
        assertEquals(listOf("one two"), d.delovi)
        // Rec u toku („pro“) pripada delu pre dodira i cela ostaje u istoriji.
        assertEquals(UpisUzivo.Stanje.POLJE, b("one two three ", "draft", 200, izbor = 1))
        b("one two three program ", "draft", 300)
        b("one two three program four ", "draft", 400)
        b("one two three program four five ", "draft four", 500)
        assertEquals(listOf("one two", " four", " five"), d.delovi)
        // Povratak bez dodira ne nastavlja prethodno polje, dodir ga nastavlja.
        val ceo = "one two three program four five six "
        assertEquals(UpisUzivo.Stanje.VAN, d.vidi("p", ceo, "one two", 600, bezDodira = false))
        d.vidi("p", ceo, "one two", 700, izbor = 2, doDodira = ceo.trim(), bezDodira = false)
        d.vidi("p", ceo + "seven ", "one two", 800, bezDodira = false)
        assertEquals(listOf("one two", " four", " five", " seven"), d.delovi)
    }

    @Test fun prepravljenPrikazPosleDodiraNeZaustavljaUpis() {
        val d = Diktat()
        d.vidi("p", "one", "")
        d.vidi("q", "one", "", izbor = 1, doDodira = "one alpha beta gamma", bezDodira = false)
        d.vidi("q", "one xylophone quartz zebra next", "", bezDodira = false)
        assertEquals(listOf("one", "next"), d.delovi)
    }

    @Test fun ponovljenDodirNaIstoPoljeNeMenjaNista() {
        val d = Diktat()
        d.vidi("p", "Hello", "")
        d.vidi("p", "Hello big", "Hello", izbor = 1, doDodira = "Hello big", bezDodira = false)
        // Ode i vrati se dodirom, bez drugog izbora: dopisuje se sve.
        d.vidi(null, "Hello big world", app = "B", paket = null, bezDodira = false)
        d.vidi("p", "Hello big world", "Hello big", izbor = 2, doDodira = "Hello big world", bezDodira = false)
        assertEquals("Hello big world", d.delovi.joinToString(""))
        assertEquals(0, d.upis.izbora)
    }

    @Test fun slanjeUPrethodnojAplikacijiNeZaustavlja() {
        val d = Diktat()
        d.vidi("p", "Hello", "")
        d.vidi("p", "Hello", "Hello", 10)
        d.vidi("q", "Hello", "", 20, app = "B", paket = "B", izbor = 1, doDodira = "Hello", bezDodira = false)
        for (t in listOf(100L, 300L, 600L))
            assertEquals(UpisUzivo.Stanje.VAN, d.vidi("p", "Hello", "", t, klik = true, bezDodira = false))
        // Prazno novo polje bez ijednog upisa nije slanje.
        for (t in listOf(700L, 1000L))
            assertEquals(UpisUzivo.Stanje.POLJE, d.vidi("q", "Hello", "", t, app = "B", paket = "B", bezDodira = false))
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
