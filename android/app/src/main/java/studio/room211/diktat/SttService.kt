package studio.room211.diktat

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import kotlin.concurrent.thread

/**
 * Put A — mikrofon na postojecoj tastaturi.
 *
 * Kad je izabrana kao "Voice input", tastatura zove nas umesto Google-a, mi
 * vratimo vec doteran tekst, a ona ga sama ubaci. Bez ijedne posebne dozvole
 * osim mikrofona.
 */
class SttService : RecognitionService() {

    private companion object {
        const val EKRAN_MS = 10 * 60_000L
    }

    private var recorder: Recorder? = null
    private lateinit var cfg: Config
    private var activeListener: Callback? = null
    private val handler = Handler(Looper.getMainLooper())
    private val zakljucavanje by lazy { Zakljucavanje.za(this) }
    private var ekran: PowerManager.WakeLock? = null
    private val safetyStop = Runnable {
        activeListener?.let { finish(it) }
    }

    override fun onCreate() {
        super.onCreate()
        cfg = Config(this)
    }

    override fun onStartListening(intent: Intent, listener: Callback) {
        cfg = Config(this)
        // Tastatura ume sama da zatrazi nov snimak; uz ugasen ekran (1.111) i na
        // zakljucanom telefonu (1.113) ne sme.
        if (!Pokretanje.sme(this)) {
            listener.error(SpeechRecognizer.ERROR_AUDIO)
            return
        }
        activeListener = listener
        listener.readyForSpeech(Bundle())
        try {
            recorder = Recorder(cfg.sampleRate, Tisina.za(this, cfg)).also { it.start() }
            listener.beginningOfSpeech()
            drziEkran()
            zakljucavanje.prati { activeListener?.let { finish(it, zakljucano = true) } }
            if (cfg.transcriptionProvider == "openai") {
                val seconds = if (cfg.openAiLongRecording) {
                    cfg.openAiMaxSeconds
                } else {
                    cfg.maxSeconds
                }
                handler.postDelayed(safetyStop, seconds * 1000L)
            }
        } catch (exc: Exception) {
            activeListener = null
            listener.error(SpeechRecognizer.ERROR_AUDIO)
        }
    }

    override fun onStopListening(listener: Callback) = finish(listener)

    override fun onCancel(listener: Callback) {
        // Zakljucavanje sakrije tastaturu i ona otkaze: za nas je to Stop (1.111).
        if (recorder != null && !Zakljucavanje.ekranUpaljen(this)) {
            finish(listener, zakljucano = true)
            return
        }
        pustiEkran()
        handler.removeCallbacks(safetyStop)
        val pcm = recorder?.stop() ?: ByteArray(0)
        cfg.addRecordedSeconds(pcm.size / 2.0 / cfg.sampleRate)
        recorder = null
        activeListener = null
    }

    /** Ekran ostaje upaljen dok se snima (servis nema svoj prozor). */
    @Suppress("DEPRECATION")
    private fun drziEkran() {
        ekran = runCatching {
            getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "diktat:snimanje")
                ?.apply { acquire(EKRAN_MS) }
        }.getOrNull()
    }

    private fun pustiEkran() {
        zakljucavanje.pusti()
        ekran?.let { brava -> runCatching { if (brava.isHeld) brava.release() } }
        ekran = null
    }

    private fun finish(listener: Callback, zakljucano: Boolean = false) {
        if (recorder == null) return
        pustiEkran()
        if (zakljucano) Zakljucavanje.budanZaPrepis(this)
        handler.removeCallbacks(safetyStop)
        val pcm = recorder?.stop() ?: ByteArray(0)
        cfg.addRecordedSeconds(pcm.size / 2.0 / cfg.sampleRate)
        recorder = null
        activeListener = null
        runCatching { listener.endOfSpeech() }
        thread {
            try {
                val text = Prepoznaj.tekst(pcm, cfg)
                if (text.isBlank()) {
                    listener.error(SpeechRecognizer.ERROR_NO_MATCH)
                    return@thread
                }
                // Posle zakljucavanja tastatura mozda vise ne prima: tekst se
                // zato cuva i u istoriji i u clipboard-u.
                if (zakljucano) sacuvaj(text)
                listener.results(Bundle().apply {
                    putStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)
                    )
                    putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(1f))
                })
            } catch (exc: Exception) {
                // Bez Toast-a: tastatura vec prikazuje gresku, a dodatna
                // poruka je izgledala kao da isti poziv puca vise puta.
                // Prekinut prepis nije ceo, pa ide u istoriju i clipboard, ne u polje.
                if (exc is Prepoznaj.Nepotpuno) sacuvaj(exc.deo)
                runCatching { listener.error(SpeechRecognizer.ERROR_NETWORK) }
            }
        }
    }

    private fun sacuvaj(text: String) {
        handler.post {
            cfg.addHistory(text)
            getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("diktat", text))
        }
    }

    override fun onDestroy() {
        pustiEkran()
        handler.removeCallbacks(safetyStop)
        val pcm = recorder?.stop() ?: ByteArray(0)
        cfg.addRecordedSeconds(pcm.size / 2.0 / cfg.sampleRate)
        recorder = null
        activeListener = null
        super.onDestroy()
    }
}
