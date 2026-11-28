package studio.room211.diktat

import org.junit.Assert.*
import org.junit.Test

class MobilePolicyTest {
    @Test fun `new and obsolete providers select Gemini while Google remains available`() {
        for (old in listOf(null, "openai", "gemini", "", "gemini_live"))
            assertEquals("gemini_live", MobilePolicy.provider(old))
        assertEquals("google", MobilePolicy.provider("google"))
        assertEquals("soniox", MobilePolicy.provider("soniox"))
        assertEquals(setOf("google", "gemini_live", "soniox"), MobilePolicy.providers)
    }
    @Test fun `snimanje do sat vremena, Gemini do granice sesije`() {
        for (provider in MobilePolicy.providers) {
            val ocekivano = if (provider == "gemini_live") 600 else 3600
            assertEquals(provider, ocekivano, Granica.sekundi(provider, true, MobilePolicy.MAX_SECONDS,
                3600, MobilePolicy.MAX_SECONDS, 30))
        }
    }
    @Test fun `soniox u polje salje samo cele konacne reci`() {
        val delovi = mutableListOf<String>()
        val c = CeleReci { delovi += it }
        c.posalji("Do")
        c.posalji("Dobar dan svi")
        c.posalji("Dobar dan svima ")
        assertEquals(listOf("Dobar dan", "svima"), delovi)
    }
    @Test fun `soniox tokens drop control markers`() {
        val tokeni = listOf("Dobar", " dan", "<end>").map { org.json.JSONObject().put("text", it) }
        assertEquals("Dobar dan", SonioxStt.tekst(tokeni))
    }
}
