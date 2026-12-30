package studio.room211.diktat

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * PCM -> Ogg/Opus u hodu, za Soniox. Prevod `dictate/opus.py`; ako se Ogg omot
 * menja, menja se na oba mesta.
 *
 * Koder je sistemski (`MediaCodec`, od Androida 10), pa nema nove biblioteke.
 * Svaka greska je [Greska]; pozivalac tada prelazi na PCM.
 */
object OggOpus {
    class Greska(message: String, cause: Throwable? = null) : Exception(message, cause)

    const val RATE = 16_000
    const val OKVIR = 320                 // 20 ms na 16 kHz
    const val BITRATE = 32_000
    private const val PRESKOK = 312       // uzorci koje dekoder odbacuje (48 kHz)

    val podrzano: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** Koder vraca gotove pakete od po 20 ms; ostatak ceka sledeci komad. */
    interface Koder {
        fun koduj(pcm: ByteArray): List<ByteArray>
        fun zatvori()
    }

    private val CRC = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    internal fun crc(data: ByteArray): Int {
        var r = 0
        for (b in data) r = (r shl 8) xor CRC[(r ushr 24) xor (b.toInt() and 0xFF)]
        return r
    }

    /** Opus paketi u Ogg strane. Granule se broji u uzorcima na 48 kHz. */
    class Ogg(private val serija: Int = 1, private val rate: Int = RATE) {
        private var broj = 0
        private var granule = 0L

        private fun strana(paketi: List<ByteArray>, granule: Long, vrsta: Int): ByteArray {
            val duzine = ByteArrayOutputStream()
            for (p in paketi) {
                repeat(p.size / 255) { duzine.write(255) }
                duzine.write(p.size % 255)
            }
            if (duzine.size() > 255) throw Greska("Too many packets for one Ogg page")
            val out = ByteBuffer.allocate(27 + duzine.size() + paketi.sumOf { it.size })
                .order(ByteOrder.LITTLE_ENDIAN)
            out.put("OggS".toByteArray()).put(0).put(vrsta.toByte()).putLong(granule)
                .putInt(serija).putInt(broj).putInt(0)
                .put(duzine.size().toByte()).put(duzine.toByteArray())
            paketi.forEach { out.put(it) }
            broj++
            out.putInt(22, crc(out.array()))
            return out.array()
        }

        fun zaglavlje(): ByteArray {
            val glava = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
                .put("OpusHead".toByteArray()).put(1).put(1).putShort(PRESKOK.toShort())
                .putInt(rate).putShort(0).put(0).array()
            val ime = "Diktat".toByteArray()
            val oznake = ByteBuffer.allocate(16 + ime.size).order(ByteOrder.LITTLE_ENDIAN)
                .put("OpusTags".toByteArray()).putInt(ime.size).put(ime).putInt(0).array()
            return strana(listOf(glava), 0, 2) + strana(listOf(oznake), 0, 0)
        }

        fun strana(paketi: List<ByteArray>): ByteArray {
            if (paketi.isEmpty()) return ByteArray(0)
            granule += paketi.size.toLong() * OKVIR * 48_000 / rate
            return strana(paketi, granule, 0)
        }
    }

    /** Sistemski Opus koder. */
    private class Sistemski(private val rate: Int) : Koder {
        private val codec: MediaCodec
        private val info = MediaCodec.BufferInfo()
        private var pcm = ByteArray(0)
        private var poslato = 0L
        private var primljeno = 0L

        init {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, rate, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, OKVIR * 2)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            try {
                c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                c.start()
            } catch (e: Exception) {
                runCatching { c.release() }
                throw e
            }
            codec = c
        }

        override fun koduj(pcm: ByteArray): List<ByteArray> {
            this.pcm += pcm
            val paketi = mutableListOf<ByteArray>()
            var od = 0
            // Po jedan okvir od 20 ms u baferu: tako svaki izlaz nosi jedan paket.
            while (this.pcm.size - od >= OKVIR * 2) {
                var i = codec.dequeueInputBuffer(ROK_US)
                if (i < 0) {
                    // Svi ulazi zauzeti: isprazni izlaz i probaj jos jednom.
                    // Ako i tada stoji, ostatak ceka; [Tok] prepozna zastoj.
                    izvuci(paketi, 0)
                    i = codec.dequeueInputBuffer(ROK_US)
                    if (i < 0) break
                }
                codec.getInputBuffer(i)!!.apply { clear(); put(this@Sistemski.pcm, od, OKVIR * 2) }
                codec.queueInputBuffer(i, 0, OKVIR * 2, poslato * OKVIR * 1_000_000L / rate, 0)
                poslato++
                od += OKVIR * 2
                izvuci(paketi, 0)
            }
            this.pcm = this.pcm.copyOfRange(od, this.pcm.size)
            // Koder radi u svojoj niti; kratko cekanje da paketi ne kasne komad.
            val rok = System.nanoTime() + CEKANJE_NS
            while (primljeno < poslato && System.nanoTime() < rok) izvuci(paketi, 5_000)
            return paketi
        }

        private fun izvuci(paketi: MutableList<ByteArray>, cekajUs: Long) {
            var cekaj = cekajUs
            while (true) {
                val i = codec.dequeueOutputBuffer(info, cekaj)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return
                if (i < 0) continue
                val konfiguracija = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (!konfiguracija && info.size > 0) {
                    val b = codec.getOutputBuffer(i)!!
                    b.position(info.offset)
                    paketi += ByteArray(info.size).also { b.get(it) }
                    primljeno++
                }
                codec.releaseOutputBuffer(i, false)
                cekaj = 0
            }
        }

        override fun zatvori() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        private companion object {
            const val ROK_US = 20_000L
            const val CEKANJE_NS = 30_000_000L
        }
    }

    fun sistemski(rate: Int): Koder {
        if (!podrzano) throw Greska("Opus encoding needs Android 10 or newer")
        return Sistemski(rate)
    }

    /** Jedan neprekidan tok: [dodaj] za svaki komad, [kraj] na Stop. */
    class Tok(private val koder: Koder, rate: Int = RATE) {
        private val ogg = Ogg(rate = rate)
        private var zaglavlje = ogg.zaglavlje()
        private var ulaz = 0L
        private var izlaz = 0L

        fun dodaj(pcm: ByteArray): ByteArray {
            val paketi = try {
                koder.koduj(pcm)
            } catch (e: Exception) {
                throw Greska("Opus koder: ${e.message}", e)
            }
            ulaz += pcm.size / 2
            izlaz += paketi.size.toLong() * OKVIR
            // Koder sme da drzi najvise pola sekunde; vise znaci da je stao.
            if (ulaz - izlaz > RATE / 2) throw Greska("The Opus encoder returns no audio")
            val out = ByteArrayOutputStream()
            out.write(zaglavlje)
            zaglavlje = ByteArray(0)
            for (deo in paketi.chunked(25)) out.write(ogg.strana(deo))
            return out.toByteArray()
        }

        /** Nedovrsen okvir i kasnjenje kodera, dopunjeni tisinom. */
        fun kraj(): ByteArray {
            val fali = ((OKVIR - ulaz % OKVIR) % OKVIR).toInt()
            return dodaj(ByteArray((fali + 2 * OKVIR) * 2))
        }

        fun zatvori() = koder.zatvori()
    }
}
