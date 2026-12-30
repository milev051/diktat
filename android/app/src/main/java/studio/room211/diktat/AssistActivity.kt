package studio.room211.diktat

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Okidac sa bocnog tastera.
 *
 * Aktivnost je providna i odmah se zatvara — sav posao radi servis, da polje u
 * kome je kursor sto krace bude bez fokusa.
 *
 * U manifestu ima `showWhenLocked` (1.113): bez toga bi na zakljucanom telefonu
 * mogla da saceka otkljucavanje i tek tada pokrene snimanje. Ovako odmah vidi
 * da je telefon zakljucan i zatvori se.
 */
class AssistActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        okidac("onCreate", intent)
    }

    /** `singleInstance`: ako prethodna jos nije unistena, pritisak stize ovde (1.126). */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        okidac("onNewIntent", intent)
    }

    private fun okidac(ulaz: String, intent: Intent?) {
        Pokretanje.asistent(this, ulaz, intent?.action)
        finish()
        overridePendingTransition(0, 0)
    }
}
