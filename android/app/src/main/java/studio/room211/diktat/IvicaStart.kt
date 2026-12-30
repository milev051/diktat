package studio.room211.diktat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Direktni start, pa najviše jedan pokušaj iz vidljive aktivnosti. */
internal object IvicaStart {
    const val PUT = "ivica_put"
    const val DIREKTNO = "direktno"
    const val AKTIVNOST = "aktivnost"
    private val handler = Handler(Looper.getMainLooper())
    private var redniBroj = 0
    private var rezervniPokusaj: Int? = null

    fun gest(context: Context) {
        if (!Pokretanje.sme(context) && !DictationService.isActive) return
        if (rezervniPokusaj != null) {
            rezervniPokusaj = null
            if (!DictationService.isActive) return
        }
        val action = if (DictationService.isActive) DictationService.ACTION_TOGGLE
            else DictationService.ACTION_START
        try {
            Pokretanje.posalji(context, action, ivicaPut = DIREKTNO)
        } catch (e: RuntimeException) {
            if (action == DictationService.ACTION_START) odbijen(context, DIREKTNO, e)
            else kraj(context, e.javaClass.simpleName)
        }
    }

    fun odbijen(context: Context, put: String, e: RuntimeException) {
        zapis(context, "odbijen_$put", e.javaClass.simpleName)
        if (put != DIREKTNO || !Pokretanje.sme(context)) {
            kraj(context, e.javaClass.simpleName)
            return
        }
        val token = ++redniBroj
        rezervniPokusaj = token
        val app = context.applicationContext
        try {
            app.startActivity(Intent(app, IvicaActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("pokusaj", token))
            handler.postDelayed({
                if (rezervniPokusaj == token) kraj(app, "aktivnost_nije_vidljiva")
            }, 2500L)
        } catch (greska: RuntimeException) {
            kraj(app, greska.javaClass.simpleName)
        }
    }

    fun vidljiva(activity: Activity, token: Int) {
        if (rezervniPokusaj != token) return
        rezervniPokusaj = null
        if (!Pokretanje.sme(activity) || DictationService.isRecording) return
        try {
            Pokretanje.posalji(activity, DictationService.ACTION_START, ivicaPut = AKTIVNOST)
        } catch (e: RuntimeException) {
            kraj(activity, e.javaClass.simpleName)
        }
    }

    private fun kraj(context: Context, razlog: String) {
        rezervniPokusaj = null
        zapis(context, "nije_pokrenuto", razlog)
        Toast.makeText(context, "Diktat ne može da pristupi mikrofonu sa ivice. Otvori Diktat i pokreni snimanje.",
            Toast.LENGTH_LONG).show()
    }

    fun zapis(context: Context, ishod: String, podatak: String = "-") {
        runCatching {
            Potrosnja.pripremi(context)
            Potrosnja.upisi("ivica ishod=$ishod podatak=$podatak")
        }
    }
}

class IvicaActivity : Activity() {
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isFinishing) {
            IvicaStart.vidljiva(this, intent.getIntExtra("pokusaj", -1))
            finish()
            overridePendingTransition(0, 0)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing) finish()
    }
}
