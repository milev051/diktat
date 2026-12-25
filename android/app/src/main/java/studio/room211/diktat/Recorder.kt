package studio.room211.diktat

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Mikrofon -> 16-bit PCM, isti format koji endpoint prima.
 *
 * Komadi izlaze kroz red umesto da se gomilaju u jednom baferu: u neprekidnom
 * rezimu snimanje traje koliko treba, a sat vremena bi u baferu bilo preko
 * 100 MB. Potrosac skuplja samo tekuci segment i pusta ga cim ga posalje.
 */
class Recorder(
    private val sampleRate: Int,
    private val tisina: Tisina? = null,
    private val otvoriMikrofon: (Int) -> Mikrofon = ::sistemskiMikrofon,
) {

    private val queue = LinkedBlockingQueue<ByteArray>()
    private var record: Mikrofon? = null
    private var worker: Thread? = null
    @Volatile private var running = false

    /**
     * Pauza (1.104): mikrofon se zaista zaustavlja (`AudioRecord.stop`), pa
     * se taj deo ne snima i nista ne ide na mrezu. Nastavak ga ponovo pokrece.
     */
    @Volatile
    var pauza = false

    @Volatile
    var captured = 0L
        private set

    fun start() {
        val rec = otvoriMikrofon(sampleRate)
        record = rec
        running = true
        rec.pokreni()
        runCatching { tisina?.pocni() }

        worker = thread(name = "diktat-rec") {
            val size = rec.komad
            while (running) {
                if (pauza) {
                    if (rec.snima) runCatching { rec.zaustavi() }
                    Thread.sleep(40)
                    continue
                }
                if (!rec.snima) runCatching { rec.pokreni() }
                val chunk = ByteArray(size)
                val read = rec.citaj(chunk)
                if (read > 0) {
                    captured += read
                    queue.put(if (read == size) chunk else chunk.copyOf(read))
                }
            }
            // Mikrofon gasi nit koja ga cita, cim se zatrazi kraj: potrosac
            // moze da pozove `stop` tek kasnije (1.111).
            runCatching { rec.zaustavi() }
        }
    }

    /**
     * Sledeci komad zvuka.
     *
     * Prazan niz znaci "jos nista, ali snimanje traje" — potrosac tada moze da
     * osvezi prikaz. `null` znaci da je snimanje zaustavljeno i red ispraznjen.
     */
    fun nextChunk(timeoutMs: Long = 250): ByteArray? {
        val chunk = queue.poll(timeoutMs, TimeUnit.MILLISECONDS)
        if (chunk != null) return chunk
        return if (running) ByteArray(0) else null
    }

    /**
     * Trazi kraj snimanja bez ciscenja: `nextChunk` ce vratiti jos ono sto je
     * u redu, pa tek onda null. Petlja koja secka segmente tako pokupi i
     * poslednje komade pre nego sto posalje rep.
     */
    fun requestStop() {
        running = false
        // Zvuk se vraca cim korisnik zaustavi, ne tek kad rep ode na mrezu.
        runCatching { tisina?.vrati() }
    }

    /** Zaustavi snimanje i vrati sve sto jos stoji u redu. */
    fun stop(): ByteArray {
        running = false
        runCatching { tisina?.vrati() }
        worker?.join(1000)
        worker = null
        record?.let { m ->
            runCatching { m.zaustavi() }
            runCatching { m.pusti() }
        }
        record = null

        val rest = ByteArrayOutputStream()
        while (true) {
            val chunk = queue.poll() ?: break
            rest.write(chunk)
        }
        return rest.toByteArray()
    }

    /** Snimaj do zaustavljanja i vrati sve odjednom — za obican rezim. */
    fun drainAll(): ByteArray {
        val all = ByteArrayOutputStream()
        while (true) {
            val chunk = nextChunk() ?: break
            if (chunk.isNotEmpty()) all.write(chunk)
        }
        all.write(stop())
        return all.toByteArray()
    }
}

/** Ono sto [Recorder] trazi od mikrofona; u testu ga menja lazni. */
interface Mikrofon {
    /** Koliko bajtova cita odjednom. */
    val komad: Int
    val snima: Boolean
    fun pokreni()
    fun zaustavi()
    fun citaj(bafer: ByteArray): Int
    fun pusti()
}

@SuppressLint("MissingPermission")
private fun sistemskiMikrofon(sampleRate: Int): Mikrofon {
    val minBuf = AudioRecord.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )
    val rec = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        maxOf(minBuf, sampleRate),   // bar sekunda, da ne pucketa
    )
    check(rec.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon nije dostupan" }
    return object : Mikrofon {
        override val komad = minOf(4096, maxOf(minBuf, 2048))
        override val snima get() = rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
        override fun pokreni() = rec.startRecording()
        override fun zaustavi() = rec.stop()
        override fun citaj(bafer: ByteArray) = rec.read(bafer, 0, bafer.size)
        override fun pusti() = rec.release()
    }
}
