package studio.room211.diktat

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Poslednji diktati uz ivicu ekrana (1.126), kao držanje tastera na Macu: dodir
 * na stavku je upisuje u polje sa kursorom, a dugme vodi u podešavanja.
 *
 * Prozor ne uzima fokus (FLAG_NOT_FOCUSABLE), pa polje zadržava kursor, a
 * tastatura ostaje otvorena. Zato ne dobija ni taster Back: zatvara ga dodir van
 * panela, u koji spada i potez za Back sa ivice.
 */
internal object PanelIstorije {
    private const val POKUSAJA = 4
    /** Dodir na traku i dodir van panela su isti dodir; redosled nije zadat. */
    private const val ISTI_DODIR_MS = 150L

    private var pogled: View? = null
    private var windows: WindowManager? = null
    private var zatvorenDodiromU = Long.MIN_VALUE / 2

    val otvoren get() = pogled != null

    fun otvori(context: Context, wm: WindowManager, tip: Int, levo: Boolean, sredinaY: Int, bezbedno: Rect) {
        zatvori()
        if (!Pokretanje.sme(context)) return
        val view = napravi(context, Config(context).zapisi())
        val m = mesto(context, view, levo, sredinaY, bezbedno)
        val lp = Ivica.prozor(tip, m.width(), m.height(), m.left, m.top).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        runCatching { wm.addView(view, lp) }.onSuccess {
            pogled = view
            windows = wm
        }.onFailure { IvicaStart.zapis(context, "panel_odbijen", it.javaClass.simpleName) }
    }

    /** Uz ivicu i u visini trake, ceo na bezbednom delu ekrana; tastatura se ne računa. */
    fun mesto(context: Context, view: View, levo: Boolean, sredinaY: Int, bezbedno: Rect): Rect {
        fun px(n: Int) = Ivica.dp(context, n)
        val sirina = minOf(px(320), bezbedno.width() - px(24))
        view.measure(View.MeasureSpec.makeMeasureSpec(sirina, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(minOf(px(400), bezbedno.height() - px(16)), View.MeasureSpec.AT_MOST))
        val visina = view.measuredHeight
        val x = if (levo) bezbedno.left + px(8) else bezbedno.right - px(8) - sirina
        val y = (sredinaY - visina / 2).coerceIn(bezbedno.top + px(8), maxOf(bezbedno.top + px(8), bezbedno.bottom - px(8) - visina))
        return Rect(x, y, x + sirina, y + visina)
    }

    fun zatvori() {
        val view = pogled ?: return
        pogled = null
        runCatching { windows?.removeViewImmediate(view) }
        windows = null
    }

    /** Za traku: vraća true ako ovaj dodir zatvara panel (ili ga je upravo zatvorio). */
    fun zatvoriDodirom(): Boolean {
        val upravo = SystemClock.elapsedRealtime() - zatvorenDodiromU < ISTI_DODIR_MS
        val bio = otvoren
        zatvori()
        return bio || upravo
    }

    internal fun vreme(u: Long, sada: Long = System.currentTimeMillis()): String {
        if (u <= 0) return ""
        val a = Calendar.getInstance().apply { timeInMillis = u }
        val b = Calendar.getInstance().apply { timeInMillis = sada }
        val danas = a[Calendar.YEAR] == b[Calendar.YEAR] && a[Calendar.DAY_OF_YEAR] == b[Calendar.DAY_OF_YEAR]
        return SimpleDateFormat(if (danas) "HH:mm" else "d MMM, HH:mm", Locale.ENGLISH).format(Date(u))
    }

    internal fun napravi(context: Context, zapisi: List<Config.Zapis>): View {
        val ctx = Ui.tema(context)
        fun px(n: Int) = Ivica.dp(ctx, n)
        val tekst = Ui.boja(ctx, com.google.android.material.R.attr.colorOnSurface)
        val priguseno = Ui.boja(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val linija = Ui.boja(ctx, com.google.android.material.R.attr.colorOutlineVariant)
        val naglasak = Ui.boja(ctx, androidx.appcompat.R.attr.colorPrimary)
        val talas = TypedValue().also {
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }.resourceId

        val okvir = @SuppressLint("ViewConstructor") object : FrameLayout(ctx) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    zatvorenDodiromU = SystemClock.elapsedRealtime()
                    zatvori()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }
        }
        okvir.background = Kartica(px(22).toFloat()).apply {
            postavi(Ui.boja(ctx, com.google.android.material.R.attr.colorSurfaceContainer), linija, 1f)
        }
        val kolona = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(2), px(4), px(2), px(6))
        }
        okvir.addView(kolona, FrameLayout.LayoutParams(-1, -2))

        val poruka = TextView(ctx).apply {
            tag = "panel-poruka"
            textSize = 13f
            setTextColor(naglasak)
            setPadding(px(16), 0, px(16), px(8))
            visibility = View.GONE
        }
        fun javi(sta: String) {
            poruka.text = sta
            poruka.visibility = View.VISIBLE
        }

        kolona.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), 0, px(6), 0)
            addView(TextView(ctx).apply {
                text = "Recent dictations"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
                setTextColor(tekst)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(ctx).apply {
                tag = "panel-podesavanja"
                text = "Settings"
                textSize = 14f
                gravity = Gravity.CENTER
                minHeight = px(48)
                setPadding(px(12), 0, px(12), 0)
                setTextColor(naglasak)
                setBackgroundResource(talas)
                setOnClickListener {
                    zatvori()
                    context.startActivity(Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                }
            })
        })
        kolona.addView(poruka)
        kolona.addView(View(ctx).apply { setBackgroundColor(linija) }, LinearLayout.LayoutParams(-1, 1))

        if (zapisi.isEmpty()) {
            kolona.addView(TextView(ctx).apply {
                text = "No dictations yet"
                textSize = 15f
                setTextColor(priguseno)
                setPadding(px(16), px(20), px(16), px(12))
            })
            return okvir
        }

        var upisuje = false
        fun upisi(zapis: Config.Zapis) {
            if (upisuje) return              // drugi dodir ne sme da upiše dvaput
            upisuje = true
            val ceo = if (Config(context).trailingSpace) TextPolish.zavrsiRazmakom(zapis.tekst) else zapis.tekst
            thread(name = "diktat-panel-upis") {
                val ishod = InsertService.insert(ceo, POKUSAJA)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    upisuje = false
                    when {
                        ishod == InsertService.Ishod.UPISANO -> if (pogled === okvir) zatvori()
                        !InsertService.isRunning -> javi("Turn on Diktat in Accessibility")
                        ishod == InsertService.Ishod.NEMA_POLJA -> javi("No text field")
                        else -> javi("This field didn't accept the text")
                    }
                }
            }
        }

        kolona.addView(ListView(ctx).apply {
            tag = "panel-spisak"
            divider = android.graphics.drawable.ColorDrawable(linija)
            dividerHeight = 1
            adapter = object : BaseAdapter() {
                override fun getCount() = zapisi.size
                override fun getItem(i: Int) = zapisi[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, stari: View?, roditelj: ViewGroup): View {
                    val red = (stari as? LinearLayout) ?: red(ctx, tekst, priguseno, talas)
                    val zapis = zapisi[i]
                    val kada = vreme(zapis.vreme)
                    red.findViewWithTag<TextView>("tekst").text = zapis.tekst.replace(Regex("\\s+"), " ").trim()
                    red.findViewWithTag<TextView>("vreme").apply {
                        text = kada
                        visibility = if (kada.isEmpty()) View.GONE else View.VISIBLE
                    }
                    red.setOnClickListener { upisi(zapis) }
                    red.findViewWithTag<View>("kopiraj").setOnClickListener {
                        // Jedini put sa ovog panela u clipboard: izričit dodir.
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("Diktat", zapis.tekst))
                        javi("Copied")
                    }
                    return red
                }
            }
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { height = -2 })
        return okvir
    }

    private fun red(ctx: Context, boja: Int, priguseno: Int, talas: Int): LinearLayout {
        fun px(n: Int) = Ivica.dp(ctx, n)
        return LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(56)
            setPadding(px(16), px(8), px(4), px(8))
            setBackgroundResource(talas)
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    tag = "tekst"
                    textSize = 15f
                    setTextColor(boja)
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    tag = "vreme"
                    textSize = 12f
                    setTextColor(priguseno)
                    setPadding(0, px(2), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(IkonaKopiraj(ctx, priguseno).apply {
                tag = "kopiraj"
                contentDescription = "Copy"
                setBackgroundResource(talas)
            }, LinearLayout.LayoutParams(px(48), px(48)))
        }
    }

    /** Dva preklopljena lista, 18 dp. */
    private class IkonaKopiraj(context: Context, boja: Int) : View(context) {
        private val olovka = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = boja
        }

        override fun onDraw(canvas: Canvas) {
            val d = resources.displayMetrics.density
            canvas.save()
            canvas.translate(width / 2f, height / 2f)
            canvas.scale(d, d)
            canvas.drawRoundRect(-3f, -3f, 8f, 8f, 2f, 2f, olovka)
            canvas.drawPath(android.graphics.Path().apply {
                moveTo(-5.5f, 3f); lineTo(-6f, 3f)
                quadTo(-8f, 3f, -8f, 1f); lineTo(-8f, -6f)
                quadTo(-8f, -8f, -6f, -8f); lineTo(1f, -8f)
                quadTo(3f, -8f, 3f, -6f); lineTo(3f, -5.5f)
            }, olovka)
            canvas.restore()
        }
    }
}
