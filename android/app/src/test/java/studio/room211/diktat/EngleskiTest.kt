package studio.room211.diktat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sve što korisnik vidi je na engleskom (1.125). Pravila i uputstva za srpski tekst ostaju. */
class EngleskiTest {
    private val koren = File("src/main")
    private val znak = Regex("[čćžšđČĆŽŠĐ\\u0400-\\u04FF]")
    private val rec = Regex("(?iu)(?<![\\p{L}\\d_])(nije|nema|nisam|je|se|za|sa|iz|na|ne|da|bez|od|pre|posle|kad|kada|samo|ovo|" +
        "veza|vezu|mikrofon|snim\\p{L}*|prepis\\p{L}*|prepozna\\p{L}*|servis|tekst\\p{L}*|fajl\\p{L}*|kopir\\p{L}*|" +
        "gres\\p{L}*|kljuc\\p{L}*|dozvol\\p{L}*|otvor\\p{L}*|zatvor\\p{L}*|pokre\\p{L}*|zaustav\\p{L}*|proveri|provera|" +
        "gotovo|levo|desno|visina|ivic\\p{L}*|potez|podes\\p{L}*|obrad\\p{L}*|poruk\\p{L}*|ponovo|vreme|isteklo|nov\\p{L}*|" +
        "dodirni|telefon\\p{L}+|jezik\\p{L}*|zahtev\\p{L}*|odgovor\\p{L}*|vratio|odbio|uspe\\p{L}*|moze|mogu)(?![\\p{L}\\d_])")

    /** Rečnici i pretvaranje pisma: ceo sadržaj je pravilo za srpski tekst. */
    private val pravila = setOf("Abbreviations.kt", "TextPolish.kt")
    /** Dnevnik i uputstvo modelu u jednom redu. */
    private val nevidljivo = listOf("Potrosnja.upisi(", "Potrosnja.http(", "vrsta=\$vrsta", "kodirano=\$kodirano", "Poštuj uputstvo i vrati", "Sirov transkript:")

    private fun literali(red: String): List<String> {
        val bezKomentara = red.trimStart().let { if (it.startsWith("//") || it.startsWith("*") || it.startsWith("/*")) "" else red }
        return Regex("\"((?:\\\\.|[^\"\\\\])*)\"").findAll(bezKomentara.substringBefore(" // ")).map { it.groupValues[1] }.toList()
    }

    /** Nazivi podešavanja i polja (jedna reč malim slovima) nisu tekst za korisnika. */
    private fun srpski(tekst: String): Boolean {
        val vidljivo = tekst.replace(Regex("\\$\\{[^}]*\\}?|\\$\\w+"), "").replace("\\n", " ")
        if (znak.containsMatchIn(vidljivo)) return true
        if (Regex("[a-z0-9_.=:-]*|\\[\\^.*]").matches(vidljivo)) return false
        return rec.containsMatchIn(vidljivo)
    }

    @Test
    fun vidljivTekstNijeNaSrpskom() {
        val nadjeno = mutableListOf<String>()
        val izvori = koren.resolve("java").walk().filter { it.extension == "kt" && it.name !in pravila }.toList()
        assertTrue(izvori.size > 30)
        for (fajl in izvori) {
            var uputstvo = false
            fajl.readLines().forEachIndexed { i, red ->
                if ("uputstvo modelu: početak" in red) uputstvo = true
                if ("uputstvo modelu: kraj" in red) uputstvo = false
                if (uputstvo || nevidljivo.any { it in red }) return@forEachIndexed
                literali(red).filter(::srpski).forEach { nadjeno += "${fajl.name}:${i + 1}: $it" }
            }
            assertFalse("${fajl.name}: uputstvo bez kraja", uputstvo)
        }
        for (fajl in koren.resolve("res").walk().filter { it.extension == "xml" } + koren.resolve("AndroidManifest.xml")) {
            val xml = fajl.readText().replace(Regex("(?s)<!--.*?-->"), "")
            (Regex(">([^<>]+)<").findAll(xml) + Regex("android:(?:label|description|text)=\"([^\"]+)\"").findAll(xml))
                .map { it.groupValues[1].trim() }.filter { !it.startsWith("@") && srpski(it) }
                .forEach { nadjeno += "${fajl.name}: $it" }
        }
        assertEquals("Srpski u vidljivom tekstu", emptyList<String>(), nadjeno)
    }

    @Test
    fun proveraHvataSrpskiAliNeNaziveIEngleski() {
        listOf("Mikrofon nije dostupan", "Veza je stala.", "Otkaži", "Gotovo", "Снимај").forEach { assertTrue(it, srpski(it)) }
        listOf("ukljuceno", "Strip length", "Copied", "Microphone: \${exc.message}", "Position").forEach { assertFalse(it, srpski(it)) }
    }
}
