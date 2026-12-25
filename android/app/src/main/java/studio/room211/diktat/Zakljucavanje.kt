package studio.room211.diktat

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager

/**
 * Zakljucan telefon ili ugasen ekran dok se snima znaci Stop (1.111).
 *
 * [registruj] prijavi slusaoca i vrati postupak za odjavu; odvojeno od
 * Androida da bi se zivotni vek proverio i bez uredjaja.
 */
class Zakljucavanje(private val registruj: (() -> Unit) -> () -> Unit) {
    private var odjava: (() -> Unit)? = null

    /** Ponovljen poziv ne prijavljuje drugi prijemnik. */
    fun prati(onOff: () -> Unit) {
        if (odjava == null) odjava = registruj(onOff)
    }

    fun pusti() {
        val o = odjava ?: return
        odjava = null
        runCatching(o)
    }

    companion object {
        private const val PARCIJALNI_MS = 3 * 60_000L

        /** `ACTION_SCREEN_OFF` se ne moze prijaviti u manifestu, samo ovako. */
        fun za(context: Context) = Zakljucavanje { onOff ->
            val prijemnik = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_OFF) onOff()
                }
            }
            context.registerReceiver(prijemnik, IntentFilter(Intent.ACTION_SCREEN_OFF))
            return@Zakljucavanje { context.unregisterReceiver(prijemnik) }
        }

        fun ekranUpaljen(context: Context): Boolean =
            context.getSystemService(PowerManager::class.java)?.isInteractive ?: true

        fun zakljucan(context: Context): Boolean =
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false

        /**
         * Uz ugasen ekran procesor sme da zaspi cim mikrofon stane, pa bi
         * prepis stao do sledeceg budjenja. Brava sama istice.
         */
        @SuppressLint("WakelockTimeout")
        fun budanZaPrepis(context: Context) {
            runCatching {
                context.getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "diktat:prepis")
                    ?.acquire(PARCIJALNI_MS)
            }
        }
    }
}
