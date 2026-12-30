package studio.room211.diktat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Izgled okvira uzivo po uzoru na Agent Desk (1.115), isto kao `overlay.py` na
 * Macu: tamna kartica (podloga 85 %, od 1.126), squircle uglovi, tanka ivica. Vrednosti su iz
 * `public/style.css`: `.files-card`, `--r-polje`, `--voice-error-*`.
 */
internal object Izgled {
    const val POVRSINA = 0xFF171717.toInt()
    const val IVICA = 0xFF3A3A3A.toInt()
    const val TEKST = 0xFFF2F2F2.toInt()
    /** Svetlije od Agent Deska (999999): preko providne podloge mora 4,5:1. */
    const val PRIGUSENO = 0xFFC4C4C4.toInt()
    const val ZUTO = 0xFFF4C75B.toInt()            // prepis kasni
    const val ZUTA_POVRSINA = 0xFF383121.toInt()   // zuta 15 % preko povrsine
    const val UGAO_DP = 24
    /** Podloga okvira sa tekstom; tekst i ivica su uvek neprovidni. */
    const val NEPROVIDNOST = 0.85f

    fun providna(boja: Int, neprovidnost: Float = NEPROVIDNOST) =
        (boja and 0xFFFFFF) or (Math.round(255 * neprovidnost) shl 24)
}

/**
 * Oblik `corner-shape: squircle` iz CSS-a: u svakom uglu superelipsa |x|⁴+|y|⁴=1.
 * Tacke idu u krug, u smeru kazaljke, kao niz x, y, x, y…
 */
internal object Squircle {
    private const val KORAKA = 16

    fun tacke(levo: Float, gore: Float, desno: Float, dole: Float, ugao: Float): FloatArray {
        val r = min(ugao, min(desno - levo, dole - gore) / 2).coerceAtLeast(0f)
        val cx = floatArrayOf(desno - r, desno - r, levo + r, levo + r)
        val cy = floatArrayOf(gore + r, dole - r, dole - r, gore + r)
        val out = FloatArray(4 * (KORAKA + 1) * 2)
        var n = 0
        for (u in 0 until 4) for (k in 0..KORAKA) {
            val a = Math.PI / 2 * (u - 1 + k.toDouble() / KORAKA)
            out[n++] = cx[u] + r * stepen(cos(a))
            out[n++] = cy[u] + r * stepen(sin(a))
        }
        return out
    }

    // Parametarski: x = sign(cos)·√|cos| daje x⁴ + y⁴ = 1.
    private fun stepen(v: Double): Float =
        if (abs(v) < 1e-9) 0f else (sign(v) * abs(v).pow(0.5)).toFloat()
}

/** Pozadina okvira. Putanje se racunaju samo kad se promeni velicina ili ivica. */
internal class Kartica(private val ugao: Float) : Drawable() {
    private val boja = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Samo ivica (prsten): inace bi se videla kroz providnu podlogu. */
    private val prsten = Path()
    private val unutra = Path()
    private var povrsina = Izgled.POVRSINA
    private var ivica = Izgled.IVICA
    private var debljina = 1f

    fun postavi(povrsina: Int, ivica: Int, debljina: Float) {
        this.povrsina = povrsina
        this.ivica = ivica
        if (this.debljina != debljina) {
            this.debljina = debljina
            izracunaj()
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) = izracunaj()

    private fun izracunaj() {
        val b = RectF(bounds)
        prsten.rewind()
        prsten.fillType = Path.FillType.EVEN_ODD
        oblik(prsten, b, ugao)
        b.inset(debljina, debljina)
        unutra.rewind()
        oblik(unutra, b, ugao - debljina)
        prsten.addPath(unutra)
    }

    private fun oblik(p: Path, b: RectF, r: Float) {
        if (b.isEmpty) return
        val t = Squircle.tacke(b.left, b.top, b.right, b.bottom, r)
        p.moveTo(t[0], t[1])
        for (i in 2 until t.size step 2) p.lineTo(t[i], t[i + 1])
        p.close()
    }

    override fun draw(canvas: Canvas) {
        boja.color = povrsina
        canvas.drawPath(unutra, boja)
        boja.color = ivica
        canvas.drawPath(prsten, boja)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
