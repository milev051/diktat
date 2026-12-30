package studio.room211.diktat

/**
 * Ceo snimak kroz izabran servis, sa istim pravilima kao ostatak aplikacije.
 *
 * Koriste ga oba puta preko tastature: `SttService` (sistemski servis za
 * prepoznavanje) i `GlasovnaTastatura` (glasovna tastatura, kao Google Voice
 * Typing). Jedno mesto, da se dva puta ne raziđu.
 */
object Prepoznaj {
    /** Prepis je prekinut i na drugom putu: `deo` nije ceo diktat i ne ide u polje. */
    class Nepotpuno(message: String, val deo: String) : Exception(message)

    /** Osnovni rok za ceo snimak; na njega ide dvostruko trajanje zvuka. */
    internal var rokMs = 60_000L

    fun tekst(pcm: ByteArray, cfg: Config): String {
        val servis = Potrosnja.servis(cfg)
        fun mereno(vrsta: String, koji: String, posao: () -> String) =
            Potrosnja.izmeri(null, koji, vrsta, pcm.size, cfg.sampleRate, posao)
        if (!GeminiStt.enabled(cfg) && !SonioxStt.enabled(cfg)) {
            return mereno("tastatura", servis) { prepisi(pcm, cfg) }
        }
        val greska = try {
            return GeminiStt.postProcess(mereno("tastatura", servis) { snimak(servis, pcm, cfg) }, cfg)
        } catch (e: Exception) {
            e
        }
        // Isto pravilo kao posle pada diktata uzivo (1.109): ceo zvuk drugim putem.
        var deo = delimicno(greska)
        val drugi = if (SonioxStt.enabled(cfg)) "gemini_live" else "soniox"
        val kljuc = if (drugi == "soniox") cfg.sonioxApiKey else cfg.polishApiKey
        if (kljuc.isNotBlank() && pcm.size >= GeminiStt.MIN_AUDIO_BYTES &&
            GeminiStt.vrh(pcm) >= GeminiStt.PRAG_TISINE) {
            try {
                val ceo = mereno("rezerva", drugi) { snimak(drugi, pcm, cfg) }
                if (ceo.isNotBlank()) return GeminiStt.postProcess(ceo, cfg)
            } catch (e: Exception) {
                deo = LivePrenos.najbolji(deo, delimicno(e))
            }
        }
        deo = TextPolish.glasovneKomande(GeminiStt.postProcess(deo, cfg)).trim()
        throw if (deo.isBlank()) greska else Nepotpuno(greska.message ?: "The connection was lost", deo)
    }

    fun delimicno(e: Throwable): String = when (e) {
        is GeminiStt.GeminiSttException -> e.delimicno
        is SonioxStt.SonioxException -> e.delimicno
        else -> ""
    }

    /**
     * Ceo snimak kroz jedan servis uzivo. Slanje u mrtvu mrezu nema svoj rok, pa
     * se veza posle roka sece i prepis zavrsi greskom umesto vecnog cekanja.
     */
    fun snimak(servis: String, pcm: ByteArray, cfg: Config): String {
        val veza = LiveVeza()
        val sat = java.util.Timer("diktat-rok", true)
        sat.schedule(object : java.util.TimerTask() {
            override fun run() = veza.prekini()
        }, rokMs + pcm.size * 1000L / cfg.sampleRate)
        try {
            return if (servis == "soniox") SonioxStt.recognize(pcm, cfg, veza)
            else GeminiStt.recognize(pcm, cfg, veza)
        } finally {
            sat.cancel()
        }
    }

    private fun prepisi(pcm: ByteArray, cfg: Config): String = when {
        cfg.transcriptionProvider == "openai" ->
            OpenAiTranscription.postProcess(OpenAiTranscription.recognize(pcm, cfg), cfg)
        else -> TextPolish.apply(WebStt.recognize(pcm, cfg), cfg)
    }

    /** Ista granica kao kod bočnog tastera (`Granica.sekundi`). */
    fun granica(cfg: Config): Int = Granica.sekundi(
        provider = cfg.transcriptionProvider,
        dugoSnimanje = cfg.longRecording,
        geminiLive = cfg.geminiLiveMaxSeconds,
        openAi = cfg.openAiMaxSeconds,
        neprekidno = cfg.continuousMaxSeconds,
        kratko = cfg.maxSeconds,
    )
}
