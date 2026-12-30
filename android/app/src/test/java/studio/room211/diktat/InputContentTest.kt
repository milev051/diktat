package studio.room211.diktat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputContentTest {
    @Test fun `natpis prijavljen kao tekst nikad se ne nadovezuje`() {
        for (label in listOf("Poruka", "Message", "Napiši poruku", "Pretraga")) {
            assertNull(InputContent.setTextFallback(label, false, "moj diktat"))
        }
    }
    @Test fun `stvarni sadrzaj se ne prepisuje kad nema veze sa urednikom`() {
        assertNull(InputContent.setTextFallback("stara poruka", false, "novi diktat"))
    }
    @Test fun `prazno polje dobija iskljucivo diktat`() {
        assertEquals("moj diktat", InputContent.setTextFallback("", false, "moj diktat"))
    }
    @Test fun `prijavljen hint se ne ubacuje u tekst`() {
        assertEquals("moj diktat", InputContent.setTextFallback("Poruka", true, "moj diktat"))
    }
    @Test fun `izgovorena rec poruka ostaje deo diktata`() {
        assertEquals("poruka za tebe", InputContent.setTextFallback("", false, "poruka za tebe"))
    }
}
