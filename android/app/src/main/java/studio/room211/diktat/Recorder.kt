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
    private val otvoriMikrofon: (Int) -> Mikrofon = mikrofon,
) {
    companion object {
        /** U testu se menja. */
        internal var mikrofon: (Int) -> Mikrofon = ::sistemskiMikrofon
    }

    private val queue = LinkedBlockingQueue<ByteArray>()
    private var record: Mikrofon? = null
    private var worker: Thread? = null
    @Volatile private var running = false

    @Volatile
    var captured = 0L
        private set

    @Volatile var imaSignal = false
        private set

    fun start(odbijenoCitanje: ((Int) -> Unit)? = null) {
        val rec = otvoriMikrofon(sampleRate)
        record = rec
        running = true
        rec.pokreni()
        runCatching { tisina?.pocni() }

        worker = thread(name = "diktat-rec") {
            val size = rec.komad
            while (running) {
                val chunk = ByteArray(size)
                val read = rec.citaj(chunk)
                if (read > 0) {
                    captured += read
                    if (!imaSignal) imaSignal = (0 until read - 1 step 2).any { i ->
                        val sample = (chunk[i].toInt() and 255) or (chunk[i + 1].toInt() shl 8)
                        sample < -32 || sample > 32
                    }
                    queue.put(if (read == size) chunk else chunk.copyOf(read))
                } else if (read < 0 && running && odbijenoCitanje != null) {
                    running = false
                    odbijenoCitanje(read)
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

    /**
     * Zaustavi i pusti mikrofon odmah, a zvuk koji ceka ostavi u redu onome ko
     * ga salje (Stop uzivo, 1.119).
     */
    @Synchronized
    fun pustiMikrofon() {
        running = false
        runCatching { tisina?.vrati() }
        worker?.join(1000)
        worker = null
        record?.let { m ->
            runCatching { m.zaustavi() }
            runCatching { m.pusti() }
        }
        record = null
    }

    /** Zaustavi snimanje i vrati sve sto jos stoji u redu. */
    fun stop(): ByteArray {
        pustiMikrofon()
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
    fun pokreni()
    fun zaustavi()
    fun citaj(bafer: ByteArray): Int
    fun pusti()
}

@SuppressLint("MissingPermission")
internal fun sistemskiMikrofon(sampleRate: Int): Mikrofon {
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
    check(rec.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
    return object : Mikrofon {
        override val komad = minOf(4096, maxOf(minBuf, 2048))
        override fun pokreni() {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING)
                throw SecurityException("The microphone did not start")
        }
        override fun zaustavi() = rec.stop()
        override fun citaj(bafer: ByteArray) = rec.read(bafer, 0, bafer.size)
        override fun pusti() = rec.release()
    }
}
