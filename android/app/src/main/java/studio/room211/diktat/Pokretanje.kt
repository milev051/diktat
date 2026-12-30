package studio.room211.diktat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock

/**
 * Kad snimanje sme da pocne (1.113): samo uz upaljen ekran i otkljucan telefon.
 *
 * Bocni taster, plocica i dugme u aplikaciji idu kroz [posalji], pre nego sto
 * servis uopste nastane, pa odbijen pritisak ne ostavlja ni obavestenje ni
 * traku. Servis, glasovna tastatura i sistemsko prepoznavanje proveravaju isto
 * [sme] neposredno pre otvaranja mikrofona. Stop i otkaz se nikad ne odbijaju.
 */
object Pokretanje {

    enum class Radnja { POKRENI, ZAUSTAVI, ZAVRSI_ODMAH, UGASI, ODBIJ, NISTA }

    fun dozvoljeno(ekranUpaljen: Boolean, zakljucan: Boolean) = ekranUpaljen && !zakljucan

    fun sme(context: Context) = dozvoljeno(
        Zakljucavanje.ekranUpaljen(context), Zakljucavanje.zakljucan(context)
    )

    /** Sta servis radi sa komandom; `sme` odlucuje samo o novom snimanju. */
    fun radnja(akcija: String?, snima: Boolean, zavrsava: Boolean, sme: Boolean): Radnja {
        val novo = if (sme) Radnja.POKRENI else Radnja.ODBIJ
        return when (akcija) {
            DictationService.ACTION_TOGGLE -> when {
                snima -> Radnja.ZAUSTAVI
                zavrsava -> Radnja.ZAVRSI_ODMAH
                else -> novo
            }
            DictationService.ACTION_START -> if (snima || zavrsava) Radnja.NISTA else novo
            DictationService.ACTION_STOP ->
                if (snima) Radnja.ZAUSTAVI else Radnja.ZAVRSI_ODMAH
            DictationService.ACTION_RESET -> Radnja.UGASI
            else -> Radnja.NISTA
        }
    }

    /** Aktivan servis komandu uvek dobija: to moze da bude Stop. */
    fun trebaServis(servisAktivan: Boolean, sme: Boolean) = servisAktivan || sme

    fun posalji(context: Context, akcija: String, bocniTaster: Boolean = false, ivicaPut: String? = null) {
        val sme = sme(context) &&
            (!bocniTaster || !ekran.tekProbudjen(SystemClock.elapsedRealtime()))
        if (!trebaServis(DictationService.isActive, sme)) return
        context.startForegroundService(
            Intent(context, DictationService::class.java).setAction(akcija).apply {
                if (ivicaPut != null) putExtra(IvicaStart.PUT, ivicaPut)
            }
        )
    }

    /**
     * Drzanje bocnog tastera samo pali ekran, pa provera u tom trenutku vidi
     * upaljen ekran, a bez zakljucavanja (ili uz brzo otkljucavanje) i otkljucan
     * telefon. Zato pritisak odmah posle paljenja ne vazi, kao ni pokretanje
     * koje je cekalo iza zakljucanog ekrana pa stiglo tek uz otkljucavanje.
     */
    class Ekran {
        @Volatile private var ugasen = false
        @Volatile private var upaljenU: Long? = null
        @Volatile private var otkljucanU: Long? = null

        fun dogadjaj(akcija: String?, sada: Long) {
            when (akcija) {
                Intent.ACTION_SCREEN_OFF -> ugasen = true
                Intent.ACTION_SCREEN_ON -> { upaljenU = sada; ugasen = false }
                Intent.ACTION_USER_PRESENT -> { otkljucanU = sada; ugasen = false }
            }
        }

        /** `ugasen` uz upaljen ekran: vest o paljenju jos nije stigla. */
        fun tekProbudjen(sada: Long): Boolean = ugasen ||
            upaljenU?.let { sada - it < POSLE_PALJENJA_MS } == true ||
            otkljucanU?.let { sada - it < POSLE_OTKLJUCAVANJA_MS } == true

        /** Kad se pracenje prekine, staro stanje ne sme da blokira taster. */
        fun zaboravi() {
            ugasen = false
            upaljenU = null
            otkljucanU = null
        }
    }

    const val POSLE_PALJENJA_MS = 1_500L
    const val POSLE_OTKLJUCAVANJA_MS = 700L

    val ekran = Ekran()

    /**
     * Prati paljenje ekrana dok radi servis Pristupacnosti, jedini koji zivi i
     * izmedju diktata. Vraca postupak za odjavu.
     */
    fun pratiEkran(context: Context): () -> Unit {
        val prijemnik = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) =
                ekran.dogadjaj(intent?.action, SystemClock.elapsedRealtime())
        }
        context.registerReceiver(prijemnik, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        return {
            runCatching { context.unregisterReceiver(prijemnik) }
            ekran.zaboravi()
        }
    }
}
