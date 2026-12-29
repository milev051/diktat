package studio.room211.diktat

/**
 * Racun teksta u okviru uzivo (1.98). Tekst se prelama jednom, od istog
 * pocetka, i okvir pokazuje poslednja tri reda pomeranjem nagore. Ranije je
 * servis slao `takeLast(450)`, pa se pocetak pomerao usred reci i svi redovi
 * su se prelamali iznova: reci su skakale levo-desno.
 *
 * Da tekst od sat vremena ne raste beskonacno, pocetak se pomera samo za CELE
 * redove. Prelamanje je pohlepno red po red, pa redovi posle granice ostaju
 * isti i niko ne vidi pomak.
 */
object OkvirTekst {
    /** Kad prepis ima vise od ovoliko redova, stari redovi se odbacuju. */
    const val PRAG_REDOVA = 40
    /** Koliko redova ostaje posle odbacivanja (vise od 3, da ostane rezerve). */
    const val ZADRZI_REDOVA = 6

    /** Deo teksta koji okvir prelama; ako je tekst kraci od pocetka, krece se iz pocetka. */
    fun vidljiviPocetak(tekst: String, pocetak: Int): Int =
        if (pocetak in 1..tekst.length) pocetak else 0

    /**
     * Nov pocetak (u znakovima celog teksta) posle prelamanja.
     * [poceciRedova] su pocetci redova u prelomljenom delu, od nule.
     */
    fun noviPocetak(pocetak: Int, poceciRedova: List<Int>): Int {
        if (poceciRedova.size <= PRAG_REDOVA) return pocetak
        return pocetak + poceciRedova[poceciRedova.size - ZADRZI_REDOVA]
    }

    /** Koliko redova okvir zauzima (1.104): raste sa tekstom, najvise [max]. */
    fun redovaOkvira(lineCount: Int, max: Int): Int = lineCount.coerceIn(1, max)

    /**
     * Visina okvira u pikselima: [redova] celih redova i [luft] gore i dole.
     * [razmak] je dodatak izmedju redova: ulazi u [visinaReda], ali ga posle
     * poslednjeg reda nema.
     * Tacna je samo kad TextView nema includeFontPadding (1.105), jer je
     * tada visina rasporeda tacno redova × lineHeight.
     */
    fun visinaOkvira(redova: Int, visinaReda: Int, luft: Int, razmak: Int = 0): Int =
        visinaReda * redova.coerceAtLeast(1) - razmak + luft * 2

    /** Mesto okvira na ekranu, u pikselima. */
    data class Mesto(val x: Int, val y: Int, val sirina: Int)

    /**
     * Kartica (1.115): [razmak] od ivica ekrana i izreza za kameru i isto toliko
     * ispod statusne trake. Preko [najvise] se ne siri, nego stoji na sredini,
     * da u polozenom ekranu red ne bude predug za citanje.
     */
    fun mesto(ekran: Int, gore: Int, levo: Int, desno: Int, razmak: Int, najvise: Int): Mesto {
        val slobodno = (ekran - levo - desno - razmak * 2).coerceAtLeast(1)
        val sirina = minOf(slobodno, najvise)
        return Mesto(levo + razmak + (slobodno - sirina) / 2, gore + razmak, sirina)
    }

    /** Koliko piksela tekst ide nagore da se vidi poslednji red. */
    fun pomak(visinaTeksta: Int, vidljivaVisina: Int): Int =
        (visinaTeksta - vidljivaVisina).coerceAtLeast(0)
}
