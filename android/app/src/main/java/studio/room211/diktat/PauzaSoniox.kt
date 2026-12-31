package studio.room211.diktat

/** Zvuk teče iz istog mikrofona. Samo Soniox veza ima zaseban životni ciklus. */
internal class PauzaSoniox(
    rate: Int,
    private val sada: () -> Long,
    private val naPauzu: (Boolean) -> Unit,
    private val naIstek: () -> Unit,
    private val naPrvuRec: (Long) -> Unit,
) {
    private val bajtovaSekund = rate * 2L
    private val preZvuka = bajtovaSekund * 3 / 2
    private val detektor = PauseDetector(factor = 1.25, floorMin = 0.0008)
    private val rep = ArrayDeque<ByteArray>()
    private var bajtovaRepa = 0L
    private var tisina = 0L
    private var pocetakGlasa: Long? = null

    private fun govor(pcm: ByteArray): Boolean {
        val nivo = peakLevel(pcm)
        detektor.feed(nivo, pcm.size.toDouble() / bajtovaSekund)
        val cut = nivo < minOf(detektor.threshold, 0.0015)
        tisina = if (cut) tisina + pcm.size else 0L
        return !cut
    }

    private fun pamti(pcm: ByteArray) {
        rep.addLast(pcm)
        bajtovaRepa += pcm.size
        while (rep.isNotEmpty() && bajtovaRepa - rep.first().size >= preZvuka) {
            bajtovaRepa -= rep.removeFirst().size
        }
    }

    fun prepisi(
        izvor: () -> ByteArray?,
        prikaz: (String) -> Unit,
        potvrda: (String) -> Unit,
        veza: (() -> ByteArray?, (String) -> Unit, (String) -> Unit) -> String,
    ): String {
        var prethodno = ""
        var pokusaj = false
        var kraj = false
        while (!kraj) {
            var pauza = false
            val spremno = ArrayDeque<ByteArray>()
            if (pokusaj) {
                while (true) {
                    val pcm = izvor() ?: return prethodno
                    if (pcm.isEmpty()) continue
                    if (govor(pcm)) {
                        pocetakGlasa = sada()
                        spremno.addAll(rep)
                        rep.clear()
                        bajtovaRepa = 0
                        spremno.addLast(pcm)
                        break
                    }
                    pamti(pcm)
                    if (tisina >= 600 * bajtovaSekund) {
                        naIstek()
                        return prethodno
                    }
                }
                naPauzu(false)
            }
            fun spoji(deo: String): String {
                val novo = deo.trim()
                if (novo.isEmpty()) return prethodno
                if (prethodno.isEmpty()) return novo
                return "$prethodno ${novo.replaceFirstChar { it.uppercaseChar() }}"
            }
            val deo = try {
                veza({
                    if (spremno.isNotEmpty()) spremno.removeFirst()
                    else if (pauza || kraj) null
                    else {
                        val pcm = izvor()
                        if (pcm == null) kraj = true
                        else if (pcm.isNotEmpty()) {
                            if (govor(pcm)) {
                                rep.clear()
                                bajtovaRepa = 0
                            } else {
                                pamti(pcm)
                                // Ovaj komad ide staroj vezi. Sledeći poziv šalje kraj strima.
                                pauza = tisina >= 8 * bajtovaSekund
                            }
                        }
                        pcm
                    }
                }, { text ->
                    if (text.isNotBlank()) {
                        pocetakGlasa?.let { naPrvuRec(sada() - it) }
                        pocetakGlasa = null
                    }
                    prikaz(spoji(text))
                }, { potvrda(spoji(it) + if (it.endsWith(" ")) " " else "") })
            } catch (e: SonioxStt.SonioxException) {
                e.delimicno = spoji(e.delimicno)
                throw e
            }
            prethodno = spoji(deo)
            potvrda(prethodno)
            prikaz(prethodno)
            if (!pauza) return prethodno
            pokusaj = true
            naPauzu(true)
        }
        return prethodno
    }
}
