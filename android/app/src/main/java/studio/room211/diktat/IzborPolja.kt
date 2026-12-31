package studio.room211.diktat

/**
 * Da li je korisnik SAM dodirnuo polje (1.133). Android to ne javlja uvek: prvi
 * dodir obicnog polja daje samo fokus, a Compose i Chrome ne salju ni klik.
 * Zato se u trenutku dodira snimi sta je na ekranu, pa se gleda sta je dodir
 * promenio. Polje koje pre dodira nije postojalo (fokus koji je dala nova
 * strana) nije izbor. Kad dokaza nema, nije izbor.
 */
internal class IzborPolja<T> {
    /** Ekran u trenutku dodira. [polja] su sva vidjena polja za unos. */
    class Snimak<T>(
        val fokus: T?, val polja: Collection<T>, val prozori: Set<Int>,
        val tastatura: Boolean, val tekst: String?, val kursor: Int,
    )

    /** [doDodira]: prepis u trenutku dodira. */
    data class Izabrano<T>(val polje: T, val id: Long, val doDodira: String)

    private class Dodir<T>(val vreme: Long, val prepis: String) {
        var snimak: Snimak<T>? = null
        var iskoriscen = false
    }

    private var dodir: Dodir<T>? = null
    private var brojac = 0L
    @Volatile var izabrano: Izabrano<T>? = null
        private set
    /** Zasto poslednje polje sa fokusom nije prihvaceno; bez naziva i teksta. */
    @Volatile var odbijeno: String? = null
        private set

    @Synchronized fun ponisti() {
        dodir = null
        izabrano = null
        odbijeno = null
    }

    @Synchronized fun dodirnuto(sada: Long, prepis: String) {
        dodir = Dodir(sada, prepis)
    }

    @Synchronized fun snimljeno(vremeDodira: Long, s: Snimak<T>) {
        dodir?.takeIf { it.vreme == vremeDodira }?.snimak = s
    }

    /** Sistem je sam javio klik na polje; to je najsigurniji znak. */
    @Synchronized fun klik(polje: T, sada: Long, prepis: String) {
        val d = dodir?.takeIf { sada - it.vreme in 0..ROK_MS }
        d?.iskoriscen = true
        izaberi(polje, d?.prepis ?: prepis)
    }

    @Synchronized fun oceni(
        fokus: T?, prozor: Int, tastatura: Boolean, tekst: String?, kursor: Int,
        zabranjeno: Boolean, sada: Long,
    ) {
        if (fokus == null) return
        val d = dodir
        if (d?.iskoriscen == true) return
        odbijeno = when {
            zabranjeno -> "zabranjeno"
            d == null || sada - d.vreme !in 0..ROK_MS -> "bez_dodira"
            else -> {
                val s = d.snimak
                when {
                    s == null -> "nema_snimka"
                    prozor !in s.prozori -> "nov_prozor"
                    fokus !in s.polja && fokus != s.fokus -> "polje_nije_vidjeno"
                    fokus != s.fokus -> null
                    tastatura && !s.tastatura -> null
                    kursor >= 0 && s.kursor >= 0 && kursor != s.kursor && tekst == s.tekst -> null
                    else -> "vec_u_fokusu"
                }
            }
        }
        if (odbijeno == null) {
            d!!.iskoriscen = true
            izaberi(fokus, d.prepis)
        }
    }

    private fun izaberi(polje: T, prepis: String) {
        izabrano = Izabrano(polje, ++brojac, prepis)
        odbijeno = null
    }

    companion object { const val ROK_MS = 1_200L }
}
