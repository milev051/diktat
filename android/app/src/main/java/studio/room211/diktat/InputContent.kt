package studio.room211.diktat

/** Kada node.text sme da se koristi kao postojeći korisnikov tekst. */
internal object InputContent {
    /** Ne gradi se ceo tekst polja od accessibility natpisa ili selekcije. */
    fun setTextFallback(current: String, showingHint: Boolean, spoken: String): String? =
        if (current.isEmpty() || showingHint) spoken else null
}
