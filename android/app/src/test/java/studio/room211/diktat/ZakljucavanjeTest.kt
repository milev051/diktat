package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.111: zakljucavanje telefona tokom snimanja je Stop. */
class ZakljucavanjeTest {

    private class LazniMikrofon : Mikrofon {
        override val komad = 4
        @Volatile override var snima = false
        @Volatile var pokretanja = 0
        @Volatile var pusten = false
        override fun pokreni() { snima = true; pokretanja++ }
        override fun zaustavi() { snima = false }
        override fun citaj(bafer: ByteArray): Int { Thread.sleep(5); return bafer.size }
        override fun pusti() { pusten = true }
    }

    private fun cekaj(uslov: () -> Boolean) {
        val kraj = System.currentTimeMillis() + 2_000
        while (!uslov() && System.currentTimeMillis() < kraj) Thread.sleep(5)
    }

    private fun snimac(m: Mikrofon) = Recorder(16_000, null) { m }.also { it.start() }

    @Test
    fun krajSnimanjaGasiMikrofonOdmahIBezCitacaReda() {
        val m = LazniMikrofon()
        val rec = snimac(m)
        rec.requestStop()
        cekaj { !m.snima }
        assertFalse(m.snima)
        rec.stop()
    }

    @Test
    fun zakljucavanjeTokomPauzeNePaliMikrofonPonovo() {
        val m = LazniMikrofon()
        val rec = snimac(m)
        cekaj { rec.captured > 0 }
        rec.pauza = true
        cekaj { !m.snima }
        val prePauze = m.pokretanja
        rec.stop()
        rec.pauza = false
        Thread.sleep(100)
        assertFalse(m.snima)
        assertEquals(prePauze, m.pokretanja)
        assertEquals(true, m.pusten)
    }

    @Test
    fun zakljucavanjeTokomObnoveVezeNePaliMikrofon() {
        GeminiStt.obnovaPauzaMs = 0
        val m = LazniMikrofon()
        val rec = snimac(m)
        cekaj { rec.captured > 0 }
        var veza = 0
        var ostatak: ByteArray? = null
        val izvor = {
            rec.nextChunk() ?: ostatak
        }
        GeminiStt.obnavljaj(izvor, null) { _, tok ->
            if (++veza == 1) {
                tok.sledeci()
                rec.stop()   // telefon zakljucan dok se veza obnavlja
                throw GeminiStt.GeminiSttException("prekid", true, "Prvi deo.").apply {
                    nepotvrdjenZvuk = byteArrayOf(9, 9)
                }
            }
            while (tok.sledeci() != null) {}
            ""
        }
        assertEquals(2, veza)
        assertNull(rec.nextChunk())
        assertFalse(m.snima)
        assertEquals(1, m.pokretanja)
    }

    @Test
    fun prijemnikSePrijaviJednomIOdjaviJednom() {
        var prijava = 0
        var odjava = 0
        var signal: (() -> Unit)? = null
        val z = Zakljucavanje { onOff ->
            prijava++
            signal = onOff
            return@Zakljucavanje { odjava++; Unit }
        }
        var stopova = 0
        z.prati { stopova++ }
        z.prati { stopova += 100 }
        signal!!()
        z.pusti()
        z.pusti()
        assertEquals(1, prijava)
        assertEquals(1, odjava)
        assertEquals(1, stopova)
        z.prati {}
        assertEquals(2, prijava)
    }
}
