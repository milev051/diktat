package studio.room211.diktat

import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

internal enum class TokVeza {
    RADI, POTVRDI_U_TOKU, PADNE_U_TOKU, PADNE_NA_KRAJU, ODBIJA, CUTI,
    /** Posle kraja zvuka deo teksta, pa CLOSE bez kraja prepisa (Soniox 1000, Gemini 1011). */
    DEO_PA_CLOSE,
    /** Isto, ali veza samo nestane. */
    DEO_PA_PAD,
    /** Prestane da cita: slanje se zaglavi. */
    NE_CITA,
}

/**
 * Ponasa se kao pravi serveri. Soniox (izmereno 29.12.2026): posle prazne
 * poruke stize ostatak, `finished`, pa CLOSE 1000. Gemini: posle
 * `audioStreamEnd` konacan prepis za 0,4 s, pa jos dve poruke bez teksta, a
 * veza ostaje otvorena (izmereno 29.12.2026, 14 s bez CLOSE).
 */
internal class TokServer(private val soniox: Boolean, private vararg val veze: TokVeza) {
    val uho = ServerSocket(0)
    val url = "ws://127.0.0.1:${uho.localPort}/"
    val zvuk = CopyOnWriteArrayList<Long>()
    private val otvorene = CopyOnWriteArrayList<Socket>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { uho.accept() }.getOrNull() ?: break
                otvorene += s
                val i = zvuk.size
                zvuk += 0L
                thread(isDaemon = true) {
                    runCatching { s.use { posluzi(it, i, veze.getOrElse(i) { TokVeza.RADI }) } }
                }
            }
        }
    }

    fun ugasi() { uho.close(); otvorene.forEach { runCatching { it.close() } } }

    private fun InputStream.tacno(n: Int) = ByteArray(n).also {
        var i = 0
        while (i < n) { val k = read(it, i, n - i); check(k > 0); i += k }
    }

    private fun posluzi(s: Socket, i: Int, v: TokVeza) {
        val ul = s.getInputStream().buffered()
        val iz: OutputStream = s.getOutputStream()
        val glava = StringBuilder()
        while (!glava.endsWith("\r\n\r\n")) glava.append(ul.tacno(1)[0].toInt().toChar())
        val kljuc = Regex("Sec-WebSocket-Key: (.*)\r\n").find(glava)!!.groupValues[1]
        iz.write("HTTP/1.1 101 OK\r\nSec-WebSocket-Accept: ${WSock.accept(kljuc)}\r\n\r\n".toByteArray())
        if (v == TokVeza.ODBIJA) return
        fun posalji(t: String) {
            val d = t.toByteArray()
            iz.write(byteArrayOf(0x81.toByte(), 126, (d.size shr 8).toByte(), d.size.toByte()) + d)
            iz.flush()
        }
        fun prepis(t: String, konacan: Boolean) = posalji(
            if (soniox) """{"tokens":[{"text":"$t","start_ms":0,"end_ms":100,"is_final":$konacan}]}"""
            else """{"serverContent":{"${if (konacan) "inputTranscription" else "interimInputTranscription"}":{"text":"$t"}}}""")
        var komada = 0
        while (true) {
            val h = ul.tacno(2)
            var n = (h[1].toInt() and 0x7F).toLong()
            val vise = when (n) { 126L -> 2; 127L -> 8; else -> 0 }
            if (vise > 0) n = ul.tacno(vise).fold(0L) { z, b -> (z shl 8) or (b.toLong() and 0xFF) }
            val maska = ul.tacno(4)
            val d = WSock.mask(ul.tacno(n.toInt()), maska)
            val op = h[0].toInt() and 0x0F
            if (op == WSock.OP_CLOSE) return
            val poruka = if (op == WSock.OP_TEXT && d.isNotEmpty()) JSONObject(String(d)) else null
            val ulaz = poruka?.optJSONObject("realtimeInput")
            val audio = ulaz?.optJSONObject("audio")?.getString("data")
            if (poruka?.has("setup") == true) posalji("""{"setupComplete":{}}""")
            if (op == WSock.OP_BINARY || audio != null) {
                zvuk[i] += (audio?.let { java.util.Base64.getDecoder().decode(it).size } ?: d.size).toLong()
                komada++
                if (v == TokVeza.CUTI) continue
                if (komada == 5) prepis("jedan dva", v == TokVeza.POTVRDI_U_TOKU)
                if (v == TokVeza.PADNE_U_TOKU && komada == 12) return
                if (v == TokVeza.NE_CITA && komada == 5) { Thread.sleep(20_000); return }
            }
            val kraj = if (soniox) op == WSock.OP_TEXT && d.isEmpty()
                else ulaz?.optBoolean("audioStreamEnd") == true
            if (!kraj || v == TokVeza.CUTI) continue
            if (v == TokVeza.PADNE_NA_KRAJU) return
            if (v == TokVeza.DEO_PA_CLOSE || v == TokVeza.DEO_PA_PAD) {
                prepis("jedan dva", true)
                if (v == TokVeza.DEO_PA_CLOSE) {
                    val kod = if (soniox) 1000 else 1011
                    iz.write(byteArrayOf(0x88.toByte(), 2, (kod shr 8).toByte(), kod.toByte())); iz.flush()
                }
                return
            }
            Thread.sleep(150)
            prepis(if (v == TokVeza.POTVRDI_U_TOKU) " tri" else "jedan dva tri", true)
            if (soniox) {
                posalji("""{"tokens":[],"finished":true}""")
                iz.write(byteArrayOf(0x88.toByte(), 2, 3, 0xE8.toByte())); iz.flush()
                return
            }
            posalji("""{"serverContent":{"generationComplete":true}}""")
            posalji("""{"serverContent":{},"voiceActivity":{}}""")
        }
    }
}

internal class TokMikrofon : Mikrofon {
    override val komad = 3200
    @Volatile var dao = 0
    @Volatile var pusten = false
    private val ton = ByteArray(komad) { if (it % 2 == 1) (if (it % 4 == 1) 0x20 else -0x20) else 0 }
    override fun pokreni() {}
    override fun zaustavi() {}
    override fun citaj(bafer: ByteArray): Int {
        Thread.sleep(20); ton.copyInto(bafer); dao += komad; return komad
    }
    override fun pusti() { pusten = true }
}
