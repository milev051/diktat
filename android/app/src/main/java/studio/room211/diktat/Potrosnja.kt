package studio.room211.diktat

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Koliko je zvuka stvarno poslato po diktatu (1.118). Isto kao na Macu
 * (`dictate/potrosnja.py`); polja su opisana u `docs/potrosnja-zvuka.md`.
 *
 * Na kraju sesije jedan red ide u
 * `Android/data/studio.room211.diktat/files/dnevnik.log`. Samo brojevi i
 * nazivi: bez teksta, zvuka i kljuceva.
 *
 * Brojac se vezuje za nit sesije ([uz]), a pune ga uticnica i HTTP slanje, pa
 * servisi ne moraju da ga prosledjuju. Bez brojaca pozivi ne rade nista.
 */
object Potrosnja {
    private const val NAJVISE = 256 * 1024L
    private val nit = ThreadLocal<Brojac?>()

    @Volatile private var ctx: Context? = null

    /** U testu se red hvata umesto upisa u fajl. */
    internal var upisi: (String) -> Unit = ::uFajl

    fun pripremi(context: Context) {
        ctx = context.applicationContext ?: context
    }

    fun servis(cfg: Config): String = cfg.transcriptionProvider

    fun fajl(): File? = ctx?.let { File(it.getExternalFilesDir(null) ?: it.filesDir, "dnevnik.log") }

    @Synchronized
    private fun uFajl(red: String) {
        val f = fajl() ?: return
        if (f.length() > NAJVISE) f.renameTo(File(f.path + ".1"))
        val vreme = SimpleDateFormat("yyyy-MM-dd HH:mm:ss,SSS", Locale.US).format(Date())
        f.appendText("$vreme $red\n")
    }

    class Brojac(
        private val sesija: Int?,
        private val servis: String,
        private val vrsta: String = "diktat",
        private val rate: Int = 16_000,
    ) {
        private var pcm = 0L
        private var kodirano = 0L
        private var ukupno = 0L
        private var veza = 0
        private var padova = 0
        private var pauze = 0
        private var vremeVeze = 0L
        private var prvaRecMs = 0L
        private var nastavci = 0
        private val formati = linkedSetOf<String>()
        private var ishod = "ok"
        private var drze = 1               // sama sesija; delovi dodaju svoje
        private var krajSnimanja = false

        /** Zvuk koji je dao mikrofon (ili fajl), kao sirov PCM. */
        @Synchronized fun snimljeno(bajtova: Int) { pcm += bajtova }

        /** Zvuk u obliku u kom ide servisu, pre base64 i omota poruke. */
        @Synchronized fun zvuk(format: String, bajtova: Int) {
            kodirano += bajtova
            if (bajtova > 0) formati += format
        }

        @Synchronized fun poslato(bajtova: Int) { ukupno += bajtova }
        @Synchronized fun novaVeza() { veza++ }
        @Synchronized fun trajanjeVeze(ms: Long) { vremeVeze += ms }
        @Synchronized fun pauza() { pauze++ }
        @Synchronized fun prvaRec(ms: Long) { prvaRecMs += ms; nastavci++ }
        @Synchronized fun pad() { padova++ }
        @Synchronized fun greska() { if (ishod == "ok") ishod = "greska" }
        @Synchronized fun otkazano() { ishod = "otkazano" }
        @Synchronized fun zadrzi() { drze++ }

        /** Snimanje je gotovo; ponovljen poziv ne radi nista. */
        fun zavrsi() {
            synchronized(this) {
                if (krajSnimanja) return
                krajSnimanja = true
            }
            pusti()
        }

        fun pusti() {
            val red = synchronized(this) {
                drze--
                if (drze != 0) return
                "zvuk sesija=${sesija ?: "-"} vrsta=$vrsta servis=$servis ishod=$ishod " +
                    "trajanje=${"%.1f".format(Locale.US, pcm / 2.0 / rate)}s " +
                    "format=${formati.joinToString("+").ifEmpty { "-" }} pcm=$pcm " +
                    "kodirano=$kodirano poslato=$ukupno veza=$veza pad=$padova" +
                    if (servis == "soniox") " veza_ms=$vremeVeze pauze=$pauze nastavci=$nastavci prva_rec_ms=$prvaRecMs" else ""
            }
            // Merenje ne sme da obori diktat.
            runCatching { upisi(red) }
        }
    }

    fun tekuci(): Brojac? = nit.get()

    /** Sve sto ova nit posalje broji se u `brojac`. */
    fun <T> uz(brojac: Brojac?, posao: () -> T): T {
        val pre = nit.get()
        nit.set(brojac)
        try {
            return posao()
        } finally {
            nit.set(pre)
        }
    }

    /** Prepis gotovog zvuka kao zaseban red (rezerva, tastatura, fajl). */
    fun <T> izmeri(
        sesija: Int?, servis: String, vrsta: String, pcm: Int, rate: Int, posao: () -> T,
    ): T {
        val b = Brojac(sesija, servis, vrsta, rate)
        b.snimljeno(pcm)
        try {
            return uz(b, posao)
        } catch (e: Exception) {
            b.greska()
            throw e
        } finally {
            b.zavrsi()
        }
    }

    fun zvuk(format: String, bajtova: Int) { tekuci()?.zvuk(format, bajtova) }

    fun pad() { tekuci()?.pad() }

    /** Jedan HTTP zahtev cije je telo predato vezi. */
    fun http(format: String, zvuka: Int, telo: Int) {
        tekuci()?.run { novaVeza(); zvuk(format, zvuka); poslato(telo) }
    }
}
