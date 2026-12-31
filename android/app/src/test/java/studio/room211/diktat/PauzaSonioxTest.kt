package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class PauzaSonioxTest {
    private val tiho = ByteArray(3200)
    private val glas = ByteArray(3200).apply { this[1] = 4 }

    @Test fun dvaStrimaJedanPrepisIBezGubitkaPocetka() {
        val komadi = (List(3) { glas } + List(125) { tiho } + List(4) { glas }).iterator()
        val stanje = mutableListOf<Boolean>()
        val sat = longArrayOf(0)
        val latencije = mutableListOf<Long>()
        val veze = mutableListOf<List<ByteArray>>()
        val pauza = PauzaSoniox(16000, { sat[0] }, stanje::add, { fail("istek") }, latencije::add)
        val tekst = pauza.prepisi({ if (komadi.hasNext()) komadi.next().also { sat[0] = sat[0] + 100L } else null }, {}, {}) { izvor, prikaz, _ ->
            if (veze.isNotEmpty()) sat[0] = sat[0] + 230L
            val poslato = generateSequence(izvor).toList()
            veze.add(poslato)
            val rec = if (veze.size == 1) "First." else "second"
            prikaz(rec)
            rec
        }
        assertEquals("First. Second", tekst)
        assertEquals(listOf(true, false), stanje)
        assertEquals(83, veze[0].size)
        assertTrue(veze[1].take(15).all { it === tiho })
        assertEquals(4, veze[1].count { it === glas })
        assertEquals(listOf(530L), latencije)
    }

    @Test fun stopUTisiniNeOtvaraNovuVezu() {
        val komadi = List(100) { tiho }.iterator()
        var veze = 0
        val rezultat = PauzaSoniox(16000, { 0 }, {}, { fail("istek") }, {})
            .prepisi({ if (komadi.hasNext()) komadi.next() else null }, {}, {}) { izvor, _, _ ->
                veze++
                assertEquals(80, generateSequence(izvor).count())
                "First"
            }
        assertEquals("First", rezultat)
        assertEquals(1, veze)
    }

    @Test fun desetMinutaUTisiniIstekneBezSpajanja() {
        val komadi = List(6200) { tiho }.iterator()
        var isteka = 0
        val rezultat = PauzaSoniox(16000, { 0 }, {}, { isteka++ }, {})
            .prepisi({ if (komadi.hasNext()) komadi.next() else null }, {}, {}) { izvor, _, _ ->
                assertEquals(80, generateSequence(izvor).count())
                "First"
            }
        assertEquals("First", rezultat)
        assertEquals(1, isteka)
    }

    @Test fun padDrugeVezeNosiceoDotadasnjiTekst() {
        val komadi = (List(100) { tiho } + listOf(glas)).iterator()
        var veza = 0
        val e = assertThrows(SonioxStt.SonioxException::class.java) {
            PauzaSoniox(16000, { 0 }, {}, {}, {})
                .prepisi({ if (komadi.hasNext()) komadi.next() else null }, {}, {}) { izvor, _, _ ->
                    if (++veza == 2) throw SonioxStt.SonioxException("Connection failed").apply { delimicno = "second" }
                    generateSequence(izvor).count()
                    "First"
                }
        }
        assertEquals("First Second", e.delimicno)
    }
}
