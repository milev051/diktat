package studio.room211.diktat

/** Fixed settings shared by the compact screen and the recording service. */
object MobilePolicy {
    /** Sat vremena (od 1.93, isto kao Mac). */
    const val MAX_SECONDS = 3600
    /** Gemini Live snima najvise 10 min (od 1.94, bez nastavka sesije). */
    const val GEMINI_SESIJA = 10 * 60
    val providers = setOf("google", "gemini_live", "soniox")
    /**
     * "gemini_live" je jedini Gemini izvor (gemini-transcribe-live-1). Gemini
     * 3.5 Transcribe Live je uklonjen u 1.107, pa i stari "gemini_live_1" iz
     * 1.106 pada ovde, kao i svaka nepoznata vrednost.
     */
    fun provider(value: String?) = when (value) {
        "google", "soniox" -> value
        else -> "gemini_live"
    }
}
