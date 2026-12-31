package studio.room211.diktat

/**
 * Jedna sesija, na niti za upis. Aplikacija i polje se vezuju cim se vide, pre
 * prve reci (1.131): ranije tek uz prvu predaju, pa je tekst posle prelaska u
 * drugu aplikaciju ulazio u njeno polje.
 *
 * Od 1.132 prima SIROV prepis i pamti dokle je predat, a [obrada] ide samo nad
 * delom koji se predaje. Ranije se poredio obradjen tekst, pa bi upis trajno
 * stao cim se rec dovrsi, dobije zarez ili postane skracenica.
 * [fraze] su reci koje obrada spaja, da se fraza ne presece na pola.
 */
internal class UpisUzivo<T>(
    private val stopNaSlanje: Boolean,
    private val fraze: List<List<String>> = emptyList(),
    private val mirMs: Long = 1_200,
    private val obrada: (String) -> String = { it },
) {
    private var cilj: T? = null
    private var pocetna: String? = null
    /** Zasto upis trenutno stoji, za dnevnik; null kad tece. */
    var razlog: String? = null
        private set
    private var van = false
    private var vracanje = false
    private var posleVan = false
    private var poslednjiSadrzaj = ""
    /** Kraj svega sto je upisano, da se polje prepozna posle povratka. */
    private var trag = ""

    @Volatile private var predato = ""
    private var upisano = false
    private var vidjenSadrzaj = false
    private var ocekivaniRep = ""
    private var praznoOd: Long? = null
    private var biraoTekst = false
    private var vidjenTekst: String? = null
    private var vidjenOd = 0L

    /** VAN: korisnik je u drugoj aplikaciji, ili se vratio, a polje nije pouzdano isto. */
    enum class Stanje {
        OKVIR, POLJE, POSLATO, VAN;
        val nijeUPolju get() = this == OKVIR || this == VAN
    }

    /** [aplikacija] je ona ispred korisnika, null kad se ne zna; [paket] je vlasnik polja. */
    fun obradi(
        polje: T?, tekst: String, sadrzaj: String?, prazno: Boolean, sada: Long,
        klik: Boolean = false, selekcija: Boolean = false, kraj: Boolean = false,
        aplikacija: String? = null, paket: String? = null, upisi: (String) -> Boolean,
    ): Stanje {
        if (tekst != vidjenTekst) {
            vidjenTekst = tekst
            vidjenOd = sada
        }
        if (pocetna == null) pocetna = aplikacija ?: paket
        else if (aplikacija != null) van = aplikacija != pocetna
        if (van) {
            vracanje = true
            razlog = "promena_aplikacije"
            resetPrazno()
            return Stanje.VAN
        }
        if (polje == null || paket != pocetna || (cilj != null && cilj != polje)) {
            resetPrazno()
            return if (vracanje) Stanje.VAN else Stanje.OKVIR
        }
        if (vracanje) {
            // Isti cvor moze da nosi drugi razgovor, pa i sadrzaj mora da bude nas.
            if (cilj != null && !istiSadrzaj(sadrzaj.orEmpty())) {
                razlog = "polje_nije_isto"
                return Stanje.VAN
            }
            vracanje = false
            posleVan = true
            razlog = null
        }
        cilj = polje
        poslednjiSadrzaj = sadrzaj.orEmpty()
        if (!prazno) posleVan = false
        // Posle povratka prazno polje nije slanje dok se u njemu nesto ne vidi.
        if (stopNaSlanje && upisano && !posleVan) {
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
        val nastavlja = ocekivaniRep.isNotEmpty() && sadrzaj?.endsWith(ocekivaniRep) == true
        val deo = novo(tekst, kraj || sada - vidjenOd >= mirMs, nastavlja)
        if (deo == null) {
            razlog = "tekst_promenjen"
            return Stanje.OKVIR
        }
        razlog = null
        if (deo.tekst.isNotEmpty()) {
            val razmak = if (!deo.lepi && upisano && !prazno && !deo.tekst.startsWith("\n") &&
                !ocekivaniRep.endsWith("\n")) " " else ""
            val zaPolje = razmak + deo.tekst
            if (!upisi(zaPolje + if (kraj && !zaPolje.endsWith("\n")) " " else "")) return Stanje.OKVIR
            upisano = true
            trag = (trag + zaPolje).takeLast(TRAG)
            ocekivaniRep = ((if (deo.lepi) ocekivaniRep else "") + deo.tekst).takeLast(TRAG)
            poslednjiSadrzaj += zaPolje
        }
        if (deo.kraj != NISTA) predato = tekst.take(deo.kraj)
        return Stanje.POLJE
    }

    /** Obradjen tekst koji jos nije u polju, za okvir; null kad granica nije pouzdana. */
    fun rep(tekst: String): String? = novo(tekst, true, true)?.tekst

    private fun istiSadrzaj(sada: String) =
        sada == poslednjiSadrzaj || (trag.isNotEmpty() && sada.contains(trag))

    private fun resetPrazno() {
        praznoOd = null
        vidjenSadrzaj = false
        biraoTekst = false
    }

    // ------------------------------------------------------------ granica

    private class Deo(val tekst: String, val kraj: Int, val lepi: Boolean = false)

    /**
     * Sta sledece ide u polje. Razmak na kraju sirovog teksta znaci da je
     * poslednja rec gotova; inace ceka sledecu rec, mir ili Stop ([gotovo]).
     */
    private fun novo(tekst: String, gotovo: Boolean, nastavlja: Boolean): Deo? {
        val dato = predato
        val od = poravnaj(dato, tekst) ?: return null
        val kraj = if (gotovo) tekst.trimEnd().length else granica(tekst)
        if (od < 0 || kraj <= od) return Deo("", NISTA)
        // Rec koja je vec u polju je porasla („progra“, pa „m“): dopisuje se bez razmaka.
        val lepi = od > 0 && !tekst[od].isWhitespace()
        val pocetak = if (lepi && !nastavlja)
            (od until kraj).firstOrNull { tekst[it].isWhitespace() } ?: kraj else od
        val ceo = obrada(tekst.substring(pocetak))
        val cekaZnak = tekst.substring(kraj)
        val ceka = if (cekaZnak.isBlank()) "" else obrada(cekaZnak).trim()
        // Obrada gleda i sledecu rec (zarezi, velika slova), pa se cekajuci deo
        // skida sa celine; ako se tu ne vidi isti, obradjuje se samo predati deo.
        val deo = when {
            cekaZnak.isBlank() -> ceo
            ceka.isNotEmpty() && ceo.trimEnd().endsWith(ceka) &&
                ceo.trimEnd().dropLast(ceka.length).lastOrNull()?.isWhitespace() != false ->
                ceo.trimEnd().dropLast(ceka.length)
            else -> obrada(tekst.substring(pocetak, kraj))
        }
        return Deo(deo.trim(' ', '\t'), kraj, lepi && nastavlja)
    }

    /** Dokle su reci sigurno gotove: bez poslednje i bez zapocete fraze. */
    private fun granica(tekst: String): Int {
        if (tekst.lastOrNull()?.isWhitespace() == true) return tekst.trimEnd().length
        val r = reci(tekst)
        if (r.isEmpty()) return 0
        var ceka = 1
        for (f in fraze) for (n in 2..minOf(f.size, r.size)) {
            val rep = r.subList(r.size - n, r.size)
            if ((0 until n - 1).all { rep[it].rec == f[it] } && f[n - 1].startsWith(rep[n - 1].rec))
                ceka = maxOf(ceka, n)
        }
        val i = r.size - ceka
        return if (i == 0) 0 else r[i - 1].kraj
    }

    private class Rec(val rec: String, val kraj: Int)

    private fun reci(t: String): List<Rec> = CELA.findAll(t)
        .map { Rec(it.value.lowercase().filter(Char::isLetterOrDigit), it.range.last + 1) }
        .filter { it.rec.isNotEmpty() }.toList()

    /**
     * Gde se u novom sirovom tekstu zavrsava ono sto je vec predato. -1: nov
     * tekst jos nije stigao do te tacke. null: ne zna se pouzdano.
     */
    private fun poravnaj(dato: String, tekst: String): Int? {
        if (tekst.startsWith(dato)) return dato.length
        val d = reci(dato)
        val t = reci(tekst)
        var isto = 0
        while (isto < d.size && isto < t.size && d[isto].rec == t[isto].rec) isto++
        if (isto == d.size) return if (isto == 0) 0 else t[isto - 1].kraj
        if (isto == t.size) return -1
        // Obnova veze ponovo prepisuje poslednje reci. Prihvata se samo kraj
        // koji je jasno bolji od svakog drugog.
        val staro = d.drop(isto).map { it.rec }
        val novo = t.drop(isto).map { it.rec }.take(staro.size + 10)
        if (staro.size > NAJVISE_RECI) return null
        val cene = cene(staro, novo) { a, b ->
            val razlika = cene(a.toList(), b.toList()) { x, y -> if (x == y) 0.0 else 1.0 }.last() / maxOf(a.length, b.length)
            if (razlika <= 0.5) razlika else 1.0
        }
        val k = cene.indices.minByOrNull { cene[it] }!!
        val drugi = cene.filterIndexed { i, _ -> i != k }.minOrNull() ?: Double.MAX_VALUE
        if (cene[k] >= staro.size || drugi - cene[k] < 0.5) return null
        if (isto + k == t.size) return -1
        return if (isto + k == 0) 0 else t[isto + k - 1].kraj
    }

    /** Levenstajn: cena da se celo [a] pretvori u prvih k clanova [b], za svako k. */
    private fun <E> cene(a: List<E>, b: List<E>, zamena: (E, E) -> Double): List<Double> {
        var red = List(b.size + 1) { it.toDouble() }
        for (i in a.indices) {
            val nov = mutableListOf(i + 1.0)
            for (j in b.indices) nov += minOf(red[j] + zamena(a[i], b[j]), red[j + 1] + 1, nov[j] + 1)
            red = nov
        }
        return red
    }

    companion object {
        private const val TRAG = 64
        private const val NISTA = -1
        private const val NAJVISE_RECI = 40
        private val CELA = Regex("\\S+")
    }
}

private val posalji = Regex("(?:^|[_\\W])(?:send(?:_?button)?|submit|po\\u0161alji|posalji|\\u0161alji)(?:$|[_\\W])",
    RegexOption.IGNORE_CASE)

internal fun znakSlanja(vararg oznake: CharSequence?): Boolean =
    oznake.any { it != null && posalji.containsMatchIn(it) }
