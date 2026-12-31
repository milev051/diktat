package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class IzborPoljaTest {
    private val izbor = IzborPolja<String>()
    private fun dodir(t: Long, fokus: String?, vararg polja: String, tastatura: Boolean = false, kursor: Int = 0) {
        izbor.dodirnuto(t, "do $t")
        izbor.snimljeno(t, IzborPolja.Snimak(fokus, polja.toList(), setOf(1), tastatura, "abc", kursor))
    }
    private fun oceni(t: Long, fokus: String?, prozor: Int = 1, tastatura: Boolean = false,
                      tekst: String = "abc", kursor: Int = 0, zabranjeno: Boolean = false): String? {
        izbor.oceni(fokus, prozor, tastatura, tekst, kursor, zabranjeno, t)
        return izbor.odbijeno
    }

    @Test fun vidljivoPoljeKojeDobijeFokusPosleDodiraJesteIzbor() {
        dodir(100, null, "p", "q")
        assertNull(oceni(220, null))
        assertNull(izbor.izabrano)
        assertNull(oceni(350, "q"))
        assertEquals(IzborPolja.Izabrano("q", 1, "do 100"), izbor.izabrano)
        oceni(500, "p")          // jedan dodir bira najvise jedno polje
        assertEquals("q", izbor.izabrano?.polje)
    }

    @Test fun automatskiFokusINejasniSlucajeviNisuIzbor() {
        assertEquals("bez_dodira", oceni(50, "p"))
        izbor.dodirnuto(100, ""); assertEquals("nema_snimka", oceni(220, "p"))
        dodir(1_000, null, "list"); assertEquals("polje_nije_vidjeno", oceni(1_200, "p"))
        dodir(2_000, null, "p"); assertEquals("nov_prozor", oceni(2_200, "p", prozor = 2))
        dodir(3_000, null, "p"); assertEquals("bez_dodira", oceni(4_300, "p"))
        dodir(5_000, "p", "p"); assertEquals("vec_u_fokusu", oceni(5_200, "p"))
        dodir(6_000, "p", "p"); assertEquals("vec_u_fokusu", oceni(6_200, "p", tekst = "abcd", kursor = 4))
        dodir(7_000, null, "p"); assertEquals("zabranjeno", oceni(7_200, "p", zabranjeno = true))
        assertNull(izbor.izabrano)
    }

    @Test fun poljeVecUFokusuPrihvataSamoUzDokaz() {
        dodir(100, "p", "p"); assertNull(oceni(300, "p", tastatura = true))
        assertEquals(1L, izbor.izabrano?.id)
        dodir(1_000, "p", "p"); assertNull(oceni(1_200, "p", kursor = 2))
        assertEquals(2L, izbor.izabrano?.id)
        izbor.klik("p", 2_500, "sada")
        assertEquals(IzborPolja.Izabrano("p", 3, "sada"), izbor.izabrano)
        dodir(3_000, "p", "p"); izbor.klik("p", 3_100, "kasnije")
        assertEquals("do 3000", izbor.izabrano?.doDodira)
        izbor.ponisti(); assertNull(izbor.izabrano)
    }
}
