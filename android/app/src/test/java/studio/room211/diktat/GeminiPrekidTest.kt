package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Gemini Live veza pukne usred diktata (12.12.2026, „high demand" posle 9 s):
 * prepoznat tekst ostaje, nepotvrdjen zvuk ide u novu vezu, a ako obnova ne
 * uspe greska nosi sav tekst. Isto kao `tests/test_gemini_prekid.py`.
 */
class GeminiPrekidTest {
    private val zvuk = byteArrayOf(1, 2)

    init { GeminiStt.obnovaPauzaMs = 0 }

    private fun prekid(delimicno: String, potvrdjeno: String, nepotvrdjen: ByteArray, retryable: Boolean = true) =
        GeminiStt.GeminiSttException("Gemini Transcribe Live: high demand", retryable, delimicno).apply {
            this.potvrdjeno = potvrdjeno
            nepotvrdjenZvuk = nepotvrdjen
        }

    @Test
    fun prekidUsredDiktataNastavljaNovomVezom() {
        val tok = ArrayDeque(listOf(zvuk, zvuk, zvuk))
        val prikazi = mutableListOf<String>()
        val primljeno = mutableListOf<Int>()
        var veza = 0
        val tekst = GeminiStt.obnavljaj({ tok.removeFirstOrNull() }, { prikazi += it }) { prikaz, izvor ->
            veza++
            if (veza == 1) {
                izvor.sledeci()
                prikaz?.invoke("Prvi deo. Dru")
                throw prekid("Prvi deo. Dru", "Prvi deo.", byteArrayOf(9, 9))
            }
            var n = 0
            while (true) { val k = izvor.sledeci() ?: break; n += k.size }
            primljeno += n
            prikaz?.invoke("Drugi deo.")
            "Drugi deo."
        }
        assertEquals("Prvi deo. Drugi deo.", tekst)
        assertEquals(2, veza)
        // Nepotvrdjen zvuk (2 bajta) i preostala dva komada.
        assertEquals(listOf(6), primljeno)
        assertTrue("Prvi deo. Drugi deo." in prikazi)
    }

    @Test
    fun mikrofonVecStaoIpakSeObnavlja() {
        var veza = 0
        val tekst = GeminiStt.obnavljaj({ null }, null) { _, izvor ->
            veza++
            if (veza == 1) {
                izvor.sledeci()
                throw prekid("Prvi deo. Dru", "Prvi deo.", byteArrayOf(9, 9))
            }
            assertTrue(izvor.sledeci() != null)
            "Drugi deo."
        }
        assertEquals("Prvi deo. Drugi deo.", tekst)
    }

    @Test
    fun obnovaBezTekstaVracaStariMedjurezultat() {
        var veza = 0
        val tekst = GeminiStt.obnavljaj({ null }, null) { _, izvor ->
            veza++
            if (veza == 1) {
                izvor.sledeci()
                throw prekid("Prvi deo. Dru", "Prvi deo.", byteArrayOf(9, 9))
            }
            while (izvor.sledeci() != null) {}
            ""
        }
        assertEquals("Prvi deo. Dru", tekst)
    }

    @Test
    fun serverKojiStalnoOdbijaDajeGreskuSaTekstom() {
        var veza = 0
        try {
            GeminiStt.obnavljaj({ zvuk }, null) { _, izvor ->
                veza++
                if (veza == 1) {
                    izvor.sledeci()
                    throw prekid("Prvi deo.", "Prvi deo.", ByteArray(0))
                }
                throw prekid("", "", ByteArray(0))
            }
            fail("ocekivana greska")
        } catch (e: GeminiStt.GeminiSttException) {
            assertEquals("Prvi deo.", e.delimicno)
            assertEquals(1 + GeminiStt.LIVE_MAX_OBNOVA, veza)
        }
    }

    @Test
    fun trajnaGreskaSeNeObnavlja() {
        var veza = 0
        try {
            GeminiStt.obnavljaj({ zvuk }, null) { _, _ ->
                veza++
                throw prekid("Prvi deo.", "Prvi deo.", zvuk, retryable = false)
            }
            fail("ocekivana greska")
        } catch (e: GeminiStt.GeminiSttException) {
            assertEquals("Prvi deo.", e.delimicno)
            assertEquals(1, veza)
        }
    }
}
