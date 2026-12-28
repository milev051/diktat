package studio.room211.diktat

import android.app.Activity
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
        Pokretanje.posalji(this, DictationService.ACTION_TOGGLE, bocniTaster = true)
        finish()
        overridePendingTransition(0, 0)
    }
}
