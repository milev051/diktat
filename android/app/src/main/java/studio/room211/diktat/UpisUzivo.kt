package studio.room211.diktat

/**
 * Jedna sesija, na niti za upis. Aplikacija i polje se vezuju cim se vide, pre
 * prve reci (1.131): ranije tek uz prvu predaju, pa je tekst posle prelaska u
 * drugu aplikaciju ulazio u njeno polje.
 */
internal class UpisUzivo<T>(private val stopNaSlanje: Boolean) {
    private var cilj: T? = null
    private var pocetna: String? = null
    /** Predjeno je u drugu aplikaciju: do kraja diktata nema upisa, ni posle povratka. */
    var prekinut = false
        private set
    @Volatile private var predato = ""
    private var vidjenSadrzaj = false
    private var ocekivaniRep = ""
    private var praznoOd: Long? = null
    private var biraoTekst = false

    enum class Stanje { OKVIR, POLJE, POSLATO }

    /** [aplikacija] je ona ispred korisnika, null kad se ne zna; [paket] je vlasnik polja. */
    fun obradi(
        polje: T?, tekst: String, sadrzaj: String?, prazno: Boolean, sada: Long,
        klik: Boolean = false, selekcija: Boolean = false, kraj: Boolean = false,
        aplikacija: String? = null, paket: String? = null, upisi: (String) -> Boolean,
    ): Stanje {
        if (pocetna == null) pocetna = aplikacija ?: paket
        else if (aplikacija != null && aplikacija != pocetna) prekinut = true
        if (prekinut || polje == null || paket != pocetna || (cilj != null && cilj != polje)) {
            resetPrazno()
            return Stanje.OKVIR
        }
        cilj = polje
        if (stopNaSlanje && predato.isNotEmpty()) {
            if (!prazno) {
                praznoOd = null
                biraoTekst = selekcija
                // Ako je korisnik menjao sadržaj i uklonio naš rep pre pražnjenja,
                // sledeće prazno polje ne tumačimo kao slanje.
                if (sadrzaj != null) vidjenSadrzaj = ocekivaniRep.isNotEmpty() &&
                    sadrzaj.contains(ocekivaniRep)
            } else if (klik || (!selekcija && !biraoTekst && (vidjenSadrzaj || praznoOd != null))) {
                val od = praznoOd ?: sada.also { praznoOd = it }
                return if (!kraj && sada - od >= 180) Stanje.POSLATO else Stanje.OKVIR
            }
        }
        val rep = rep(tekst)
        if (rep == null) return Stanje.OKVIR
        if (rep.isNotEmpty()) {
            val razmak = if (predato.isNotEmpty() && !prazno) " " else ""
            if (!upisi(razmak + rep + if (kraj) " " else "")) return Stanje.OKVIR
            predato = tekst.trim()
            ocekivaniRep = rep.takeLast(64)
        }
        return Stanje.POLJE
    }

    fun rep(tekst: String): String? {
        val ceo = tekst.trim()
        return when {
            predato.isEmpty() -> ceo
            ceo == predato -> ""
            ceo.startsWith(predato) && ceo.getOrNull(predato.length)?.isWhitespace() == true -> ceo.drop(predato.length).trimStart()
            else -> null
        }
    }

    private fun resetPrazno() {
        praznoOd = null
        vidjenSadrzaj = false
        biraoTekst = false
    }
}

private val posalji = Regex("(?:^|[_\\W])(?:send(?:_?button)?|submit|po\\u0161alji|posalji|\\u0161alji)(?:$|[_\\W])",
    RegexOption.IGNORE_CASE)

internal fun znakSlanja(vararg oznake: CharSequence?): Boolean =
    oznake.any { it != null && posalji.containsMatchIn(it) }
