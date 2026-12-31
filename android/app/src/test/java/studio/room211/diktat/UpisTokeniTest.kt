package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Okruzenje

/** 1.132: Soniox potvrđuje delove reči; u polju mora da bude isto što i u istoriji. */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class UpisTokeniTest {
    private val cfg = Config(RuntimeEnvironment.getApplication())
    private val tokeni = listOf("Ne", " znam", ",", " otvori", " progra", "m", " i", " tako", " dal", "je", ".",
        " To", " je", " to", ".", " Kosta", " 5", ".000", " din", "ara", ",", " na", " primer", " reč", ",", " pa",
        " novi", " red", " Mis", "lim", " da", " ne", "?", " Kraj", ".")

    private fun obrada(t: String) = TextPolish.glasovneKomande(GeminiStt.postProcess(t, cfg)).trim()

    private fun diktiraj(korakMs: Long): String {
        val upis = DictationService.upisZa<String>(cfg, uzivo = true)
        var polje = ""
        var sirovo = ""
        var sada = 0L
        fun vidi(kraj: Boolean = false) = upis.obradi("p", sirovo, polje, polje.isEmpty(), sada,
            kraj = kraj, aplikacija = "A", paket = "A") { polje += it; true }
        for (t in tokeni) { sirovo += t; sada += korakMs; vidi(); sada += korakMs; vidi() }
        vidi(kraj = true)
        return polje
    }

    private fun sveOpcije(radnja: (String) -> Unit) {
        for (i in 0 until 8) {
            cfg.abbreviations = i and 1 != 0
            cfg.stripPunctuation = i and 2 != 0
            cfg.lowercase = i and 4 != 0
            radnja("skracenice=${cfg.abbreviations} bezZnakova=${cfg.stripPunctuation} mala=${cfg.lowercase}")
        }
    }

    @Test fun tokenPoTokenDajeIstoStoIIstorija() = sveOpcije { opcije ->
        assertEquals(opcije, obrada(tokeni.joinToString("")), diktiraj(100).trim())
    }

    /** Sa pauzom posle svakog tokena reči ulaze ranije, ali nijedna ne nestaje i ne ponavlja se. */
    @Test fun pauzaPosleSvakogTokenaNeGubiINePonavljaReci() = sveOpcije { opcije ->
        cfg.abbreviations = false
        fun reci(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        // Komanda presečena pauzom ostaje ispisana rečima, zato se poredi sirov govor.
        assertEquals(opcije, reci(tokeni.joinToString("").replace("5.000", "5 000")),
            reci(diktiraj(1_300).replace("5000", "5 000").replace("5.000", "5 000")))
    }
}
