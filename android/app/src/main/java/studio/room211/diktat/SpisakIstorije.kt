package studio.room211.diktat

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Spisak diktata sa svojim skrolom: visok je tacno koliko prvih pet redova,
 * i uz uvecan sistemski font. Ugnezdeni skrol predaje potez stranici tek kad
 * spisak dodje do kraja.
 */
internal class SpisakIstorije(context: Context, private val redovi: LinearLayout) : ScrollView(context) {
    init {
        isNestedScrollingEnabled = true
        isVerticalScrollBarEnabled = true
        isScrollbarFadingEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(redovi)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // Linija, pa red i linija za svaki diktat.
        val vidljivo = (0 until minOf(redovi.childCount, 1 + 2 * VIDLJIVO))
            .sumOf { redovi.getChildAt(it).measuredHeight }
        if (measuredHeight > vidljivo) setMeasuredDimension(measuredWidth, vidljivo)
    }

    companion object { const val VIDLJIVO = 5 }
}
