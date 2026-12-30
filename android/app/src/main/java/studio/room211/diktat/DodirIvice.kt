package studio.room211.diktat

import android.content.Context
import android.graphics.Path
import android.hardware.input.InputManager
import android.os.Build
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.sqrt

internal enum class SmerIvice { CEKA, KA_UNUTRA, USPRAVNO, NAPOLJE }

internal fun smerIvice(dx: Float, dy: Float, levo: Boolean, prag: Float): SmerIvice = when {
    maxOf(abs(dx), abs(dy)) <= prag -> SmerIvice.CEKA
    abs(dy) > abs(dx) -> SmerIvice.USPRAVNO
    (dx > 0) == levo -> SmerIvice.KA_UNUTRA
    else -> SmerIvice.NAPOLJE
}

internal class DodirIvice(private val x: Float, private val y: Float, private val pocetak: Long) {
    private val put = Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }
    private var poslednjeX = x
    private var poslednjeY = y

    fun dodaj(x: Float, y: Float) {
        if (x == poslednjeX && y == poslednjeY) return
        poslednjeX = x
        poslednjeY = y
        put.lineTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f))
    }

    fun zavrsi(smer: SmerIvice, sada: Long): SnimljenDodir {
        val trajanje = (sada - pocetak).coerceIn(16, 1500)
        if (smer != SmerIvice.CEKA) return SnimljenDodir(put, trajanje, x, y)
        val klik = if (trajanje >= ViewConfiguration.getLongPressTimeout()) trajanje else 16
        return SnimljenDodir(Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }, klik, x, y)
    }
}

internal data class SnimljenDodir(val put: Path, val ms: Long, val x: Float = 0f, val y: Float = 0f)

/**
 * Zastavica prozora važi tek posle narednog iscrtavanja, a sistem je onda još
 * mora preneti delu koji deli dodire. Zato tri kadra, a ne jedan.
 */
internal fun posleKadrova(uradi: () -> Unit) {
    val kadar = android.view.Choreographer.getInstance()
    kadar.postFrameCallback { kadar.postFrameCallback { kadar.postFrameCallback { uradi() } } }
}

/** Jedan dodir koji treba ponoviti aplikaciji ispod trake. */
internal class Predaja(
    val dodir: SnimljenDodir,
    val pustenoU: Long,
    /** Traka čiji je dodir; kad nje nema, predaja se otkazuje. */
    val traka: Any,
    /** Traka propušta dodire. Vraća da li je sistem to primio. */
    val propusti: () -> Boolean,
    val vrati: () -> Unit,
    /** Razlog zbog kog se ne predaje, ili null. */
    val smeta: () -> String?,
    /** Predaje sistemu; vraća razlog odbijanja ili null. Ishod javlja jednom: true je potvrda. */
    val posalji: ((Boolean) -> Unit) -> String?,
)

/**
 * Najviše jedan gest u letu i jedan koji čeka (1.127). Svaki dodir se
 * aplikaciji ispod preda jednom; ponavlja se samo gest za koji se zna da je
 * pao nazad na samu traku, dakle nije stigao do aplikacije.
 */
internal class ProslediDodir(
    private val posleKadrova: (() -> Unit) -> Unit,
    private val zakaziRok: (Long, () -> Unit) -> (() -> Unit),
    private val sat: () -> Long,
    private val zabelezi: (String) -> Unit,
) {
    companion object {
        /** Starije od ovoga se ne predaje: ekran ispod se možda promenio. */
        const val NAJSTARIJE_MS = 300L
        /** Uvek posle [NAJSTARIJE_MS], da se traka ne vrati pre predaje. */
        const val ROK_MS = 450L
    }

    private var tekuca: Predaja? = null
    private var sledeca: Predaja? = null
    /** Od kada se meri starost: puštanje prsta, ili dolazak na red. */
    private var od = 0L
    private var predatoU: Long? = null
    private var vraceno = false
    private var ponovljeno = false
    private var prstDole = false
    private var spremno = false
    private var otkaziRok: (() -> Unit)? = null
    /** Raste sa svakim pokušajem, pa zakasneli pozivi starog ne rade ništa. */
    private var pokusaj = 0

    val aktivno get() = tekuca != null

    fun dodaj(p: Predaja) {
        when {
            tekuca == null -> { ponovljeno = false; pocni(p, p.pustenoU) }
            sledeca == null -> sledeca = p
            else -> red(p, "odbaceno razlog=red_pun", null)
        }
    }

    /**
     * Novi prst na traci. Predaja bi ga prekinula, pa čeka da se digne.
     * Vraća true kad to nije prst nego naš gest koji je pao nazad na traku.
     */
    fun prst(nasGest: (SnimljenDodir) -> Boolean): Boolean {
        val p = tekuca
        if (p != null && predatoU != null && nasGest(p.dodir)) {
            vraceno = true
            return true
        }
        prstDole = true
        return false
    }

    fun prstDignut() {
        if (!prstDole) return
        prstDole = false
        if (tekuca != null && predatoU == null && spremno) {
            od = sat()
            predaj()
        }
    }

    fun otkazi(traka: Any) {
        sledeca?.takeIf { it.traka === traka }?.let { sledeca = null; red(it, "odbaceno razlog=traka_uklonjena", null) }
        if (tekuca?.traka === traka) kraj("odbaceno razlog=traka_uklonjena")
    }

    private fun pocni(p: Predaja, pocetak: Long) {
        tekuca = p
        od = pocetak
        predatoU = null
        vraceno = false
        spremno = false
        val moj = ++pokusaj
        if (!p.propusti()) return kraj("odbijeno razlog=prozor")
        rok(ROK_MS) { if (prstDole && spremno) false else { kraj("odbaceno razlog=nema_kadra"); true } }
        posleKadrova {
            if (moj == pokusaj && tekuca === p) {
                spremno = true
                if (!prstDole) predaj()
            }
        }
    }

    private fun predaj() {
        val p = tekuca ?: return
        p.smeta()?.let { return kraj("odbaceno razlog=$it") }
        if (sat() - od > NAJSTARIJE_MS) return kraj("odbaceno razlog=zastarelo")
        val moj = pokusaj
        predatoU = sat()
        rok(p.dodir.ms + ROK_MS) { kraj("bez_potvrde"); true }
        val razlog = p.posalji { potvrda ->
            if (moj == pokusaj && tekuca === p) when {
                vraceno && !ponovljeno -> { ponovljeno = true; pocni(p, sat()) }
                vraceno -> kraj("odbijeno razlog=vraceno_traci")
                else -> kraj(if (potvrda) "potvrdjeno" else "otkazano")
            }
        }
        if (razlog != null && moj == pokusaj && tekuca === p) {
            predatoU = null
            kraj("odbijeno razlog=$razlog")
        }
    }

    /** Posao vraća false kad treba sačekati još jedan rok. */
    private fun rok(ms: Long, posao: () -> Boolean) {
        otkaziRok?.invoke()
        val moj = pokusaj
        otkaziRok = zakaziRok(ms) { if (moj == pokusaj && tekuca != null && !posao()) rok(ms, posao) }
    }

    private fun kraj(ishod: String) {
        val p = tekuca ?: return
        tekuca = null
        pokusaj++
        otkaziRok?.invoke()
        otkaziRok = null
        p.vrati()
        red(p, ishod, predatoU)
        ponovljeno = false
        sledeca?.let { sledeca = null; pocni(it, sat()) }
    }

    /** Bez koordinata i sadržaja: samo ishod i trajanja. */
    private fun red(p: Predaja, ishod: String, predato: Long?) = zabelezi(
        "dodir ishod=$ishod predato=${if (predato != null) 1 else 0}" +
            (if (predato != null) " predaja_ms=${predato - p.pustenoU}" else "") +
            " ukupno_ms=${sat() - p.pustenoU} gest_ms=${p.dodir.ms} ponovljeno=${if (ponovljeno && predato != null) 1 else 0}")
}

/** Dva nedodirljiva obična prozora (okvir i mikrofon) mogu se preklopiti. */
internal fun propusnaNeprovidnost(context: Context, tip: Int): Float {
    if (Build.VERSION.SDK_INT < 31 || tip != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) return 1f
    val limit = context.getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch ?: 0.8f
    return 1f - sqrt(1f - limit.coerceIn(0f, 1f) * 0.98f)
}
