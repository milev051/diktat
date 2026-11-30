package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.104: pauza zatvara Soniox vezu, nastavak otvara novu (kao Mac). */
class SonioxPauzaTest {
    private val zvuk = byteArrayOf(1, 2)

    @Test
    fun pauzaDeliNaDveVeze() {
        var pauza = false
        val tok = ArrayDeque<() -> ByteArray?>(listOf(
            { zvuk }, { pauza = true; ByteArray(0) }, { ByteArray(0) },
            { pauza = false; zvuk }, { zvuk }, { null },
        ))
        val veze = mutableListOf<Int>()
        val prikazi = mutableListOf<String>()
        val tekst = SonioxStt.podeliPoPauzama({ pauza }, { tok.removeFirstOrNull()?.invoke() }, { prikazi += it }) { prikaz, deo ->
            var n = 0
            while (true) { val k = deo() ?: break; if (k.isNotEmpty()) n++ }
            veze += n
            prikaz?.invoke("deo${veze.size}")
            "deo${veze.size}"
        }
        assertEquals("deo1 deo2", tekst)
        assertEquals(listOf(1, 2), veze)
        assertTrue("deo1 deo2" in prikazi)
    }

    @Test
    fun stopZaVremePauzeNeOtvaraNovuVezu() {
        var pauza = false
        val tok = ArrayDeque<() -> ByteArray?>(listOf(
            { zvuk }, { pauza = true; ByteArray(0) }, { null },
        ))
        var veza = 0
        val tekst = SonioxStt.podeliPoPauzama({ pauza }, { tok.removeFirstOrNull()?.invoke() }, null) { _, deo ->
            veza++
            while (deo() != null) {}
            "jedan"
        }
        assertEquals("jedan", tekst)
        assertEquals(1, veza)
    }

    @Test
    fun bezPauzeJednaVeza() {
        val tok = ArrayDeque<() -> ByteArray?>(listOf({ zvuk }, { ByteArray(0) }, { zvuk }, { null }))
        var veza = 0
        SonioxStt.podeliPoPauzama({ false }, { tok.removeFirstOrNull()?.invoke() }, null) { _, deo ->
            veza++
            while (deo() != null) {}
            "x"
        }
        assertEquals(1, veza)
    }
}
