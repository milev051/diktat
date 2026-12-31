package studio.room211.diktat

import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config as Okruzenje
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 1.119: obican Stop je jedna veza, bez drugog slanja i bez rezervnog prepisa,
 * a stvaran pad i dalje cuva tekst. Ide kroz ceo `DictationService`.
 */
@RunWith(RobolectricTestRunner::class)
@Okruzenje(sdk = [34], application = android.app.Application::class)
class StopUzivoTest {
    private val app = RuntimeEnvironment.getApplication()
    private val cfg = Config(app)
    private val redovi = CopyOnWriteArrayList<String>()
    private val staroUpisi = Potrosnja.upisi
    private val stariMikrofon = Recorder.mikrofon
    private lateinit var mikrofon: TokMikrofon
    private lateinit var servis: ServiceController<DictationService>
    private lateinit var gemini: TokServer
    private lateinit var soniox: TokServer
    private val clipboard = CopyOnWriteArrayList<String>()

    @Before
    fun pre() {
        Potrosnja.upisi = { redovi += it }
        Recorder.mikrofon = { TokMikrofon().also { mikrofon = it } }
        GeminiStt.obnovaPauzaMs = 0
        SonioxStt.kompresijaRadi = true
        SonioxStt.noviKoder = {
            object : OggOpus.Koder {
                override fun koduj(pcm: ByteArray) =
                    List(maxOf(1, (pcm.size + 639) / 640)) { ByteArray(40) { 1 } }
                override fun zatvori() {}
            }
        }
        cfg.sonioxApiKey = "x"; cfg.polishApiKey = "x"
        val c = app.getSystemService(ClipboardManager::class.java)
        c.addPrimaryClipChangedListener { clipboard += c.primaryClip!!.getItemAt(0).text.toString().trim() }
    }

    @After
    fun posle() {
        runCatching { komanda(DictationService.ACTION_RESET); servis.destroy() }
        gemini.ugasi(); soniox.ugasi()
        Potrosnja.upisi = staroUpisi
        Recorder.mikrofon = stariMikrofon
        GeminiStt.obnovaPauzaMs = 500
        GeminiStt.endpoint = GeminiStt.WS_ENDPOINT
        SonioxStt.endpoint = SonioxStt.WS_ENDPOINT
        SonioxStt.noviKoder = OggOpus::sistemski
        SonioxStt.kompresijaRadi = true
    }

    private fun cekaj(sta: String, ms: Long = 8_000, uslov: () -> Boolean) {
        val kraj = System.currentTimeMillis() + ms
        while (!uslov()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("isteklo: $sta; redovi=$redovi clipboard=$clipboard istorija=${cfg.history()}",
                System.currentTimeMillis() < kraj)
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun komanda(radnja: String) =
        servis.get().onStartCommand(Intent(app, DictationService::class.java).setAction(radnja), 0, 1)

    private fun kreni(usluga: String, g: TokServer, s: TokServer) {
        cfg.transcriptionProvider = usluga
        gemini = g; soniox = s
        GeminiStt.endpoint = g.url; SonioxStt.endpoint = s.url
        servis = Robolectric.buildService(DictationService::class.java).create()
        komanda(DictationService.ACTION_START)
        assertTrue(DictationService.isRecording)
    }

    private val prikaz get() = Config(app).nedovrseniPrepis
    private fun red(i: Int) = redovi[i].split(" ").filter { "=" in it }
        .associate { it.substringBefore("=") to it.substringAfter("=") }

    /** Kratko sacekaj da se vidi da li posle kraja krece jos nesto. */
    private fun jos() { val t = System.currentTimeMillis() + 700; cekaj("mir") { System.currentTimeMillis() > t } }

    private fun obicanStop(usluga: String) {
        kreni(usluga, TokServer(false), TokServer(true))
        cekaj("prikaz") { prikaz == "jedan dva" && mikrofon.dao > 12 * 3200 }
        komanda(DictationService.ACTION_STOP)
        assertTrue("mikrofon mora odmah da stane", mikrofon.pusten)
        servis.destroy()                    // sistem gasi servis cim je diktat gotov
        cekaj("red u dnevniku") { redovi.isNotEmpty() }
        jos()
        val (moj, drugi) = if (usluga == "soniox") soniox to gemini else gemini to soniox
        assertEquals("jedna veza", 1, moj.zvuk.size)
        assertEquals("drugi servis se ne zove", 0, drugi.zvuk.size)
        assertEquals(1, redovi.size)
        println("MERENJE $usluga mikrofon=${mikrofon.dao} ${redovi[0]}")
        assertEquals(listOf("ok", "1", "diktat"), listOf("ishod", "veza", "vrsta").map { red(0)[it] })
        assertEquals("ceo snimljen zvuk je poslat", mikrofon.dao.toString(), red(0)["pcm"])
        if (usluga != "soniox") assertEquals(mikrofon.dao + 64_000L, moj.zvuk[0])
        // Bez polja za unos tekst je samo u istoriji; clipboard se ne dira (1.126).
        assertEquals(emptyList<String>(), clipboard.toList())
        // Rec izgovorena uz Stop nije izgubljena: istorija, jedan unos.
        assertEquals(listOf("jedan dva tri"), cfg.history())
    }

    @Test fun obicanStopGemini() = obicanStop("gemini_live")
    @Test fun obicanStopSoniox() = obicanStop("soniox")

    @Test fun slanjeGasiMikrofonAZakasneliDeoIdeUSamoIstuIstoriju() {
        cfg.typeWhileSpeaking = true
        kreni("soniox", TokServer(false), TokServer(true, TokVeza.POTVRDI_U_TOKU))
        val polje = android.view.accessibility.AccessibilityNodeInfo.obtain()
        val primljeno = CopyOnWriteArrayList<String>()
        val tekst = java.util.concurrent.atomic.AtomicReference("")
        val klik = java.util.concurrent.atomic.AtomicBoolean(false)
        servis.get().otvoriPolje = {
            val trenutni = tekst.get()
            InsertService.PoljeUzivo(polje, trenutni, trenutni.isEmpty(), klik.get(), false) { deo, sme ->
                if (!sme()) false else {
                    tekst.set(trenutni + deo)
                    primljeno.add(deo)
                }
            }
        }
        fun korak() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250))
        cekaj("potvrđeni upis") { korak(); tekst.get() == "jedan dva" }
        klik.set(true)
        tekst.set("")
        cekaj("slanje") { korak(); !DictationService.isRecording }
        assertTrue(mikrofon.pusten)
        cekaj("istorija") { korak(); cfg.history() == listOf("jedan dva tri") }
        assertEquals("jedan dva", primljeno.joinToString(""))
        assertEquals("", tekst.get())
        assertEquals(emptyList<String>(), clipboard.toList())
    }

    /** 1.132: u drugoj aplikaciji upis stoji i okvir je bez teksta; posle povratka stiže sve. */
    private fun prelazak(prePrveReci: Boolean, povratak: Boolean) {
        cfg.typeWhileSpeaking = true
        val ispred = java.util.concurrent.atomic.AtomicReference("com.example.chat")
        val upisano = CopyOnWriteArrayList<Pair<String, String>>()
        val videno = CopyOnWriteArrayList<String>()
        val polja = listOf("com.example.chat", "com.example.mail").associateWith {
            android.view.accessibility.AccessibilityNodeInfo.obtain().apply { packageName = it }
        }
        fun postavi() = servis.get().apply {
            prednjaAplikacija = { ispred.get() }
            otvoriPolje = {
                val paket = ispred.get()
                val polje = polja.getValue(paket)
                videno += paket
                // Prelazak odmah posle prvog pogleda na polje, da ne zavisi od brzine racunara.
                val prvi = prePrveReci && videno.size == 1
                if (prvi) ispred.set("com.example.mail")
                val sadrzaj = upisano.filter { it.first == paket }.joinToString("") { it.second }
                InsertService.PoljeUzivo(polje, sadrzaj, sadrzaj.isEmpty(), false, false) { deo, sme ->
                    !prvi && sme() && upisano.add(paket to deo)
                }
            }
        }
        fun korak() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250))
        kreni("soniox", TokServer(false), TokServer(true, TokVeza.POTVRDI_U_TOKU))
        postavi()
        if (prePrveReci) cekaj("prvo polje") { korak(); videno.isNotEmpty() }
        else cekaj("upis") { korak(); upisano.joinToString("") { it.second } == "jedan dva" }
        val pre = upisano.toList()
        if (prePrveReci) assertEquals("prelazak mora pre prve reči", emptyList<Any>(), pre)
        ispred.set("com.example.mail")
        cekaj("prekid") { korak(); redovi.any { "zastoj=" in it } }
        cekaj("prikaz") { korak(); prikaz == "jedan dva" && mikrofon.dao > 12 * 3200 }
        assertTrue("snimanje se nastavlja", DictationService.isRecording)
        repeat(3) { korak() }
        assertEquals("Recording…", okvir())
        assertEquals(pre, upisano.toList())
        if (povratak) {
            ispred.set("com.example.chat")
            cekaj("povratak") { korak(); upisano.joinToString("") { it.second } == "jedan dva" }
        }
        komanda(DictationService.ACTION_STOP)
        cekaj("istorija") { korak(); cfg.history() == listOf("jedan dva tri") }
        jos()
        if (!povratak) assertEquals(pre, upisano.toList())
        assertTrue(upisano.all { it.first == "com.example.chat" })
        assertEquals(listOf("jedan dva tri"), cfg.history())
        assertEquals(listOf("upis zastoj=promena_aplikacije") +
            if (povratak) listOf("upis nastavak=promena_aplikacije") else emptyList(),
            redovi.filter { it.startsWith("upis") })
        assertEquals(emptyList<String>(), clipboard.toList())
    }

    @Test fun prelazakPrePrveReciIStopUDrugojAplikaciji() = prelazak(prePrveReci = true, povratak = false)
    @Test fun prelazakPosleUpisaIStopUDrugojAplikaciji() = prelazak(prePrveReci = false, povratak = false)
    @Test fun povratakNastavljaUpis() = prelazak(prePrveReci = false, povratak = true)
    @Test fun povratakUpisujeIzgovorenoUDrugojAplikaciji() = prelazak(prePrveReci = true, povratak = true)

    /** 1.133: pocetak bez polja, dodir na polje, pa Send. Mereno od praznjenja do gasenja mikrofona. */
    private fun kasnoPoljePaSlanje(dugme: Boolean, rucno: Boolean, usluga: String = "soniox") {
        cfg.typeWhileSpeaking = true
        kreni(usluga, TokServer(false), TokServer(true, TokVeza.POTVRDI_U_TOKU))
        val polje = android.view.accessibility.AccessibilityNodeInfo.obtain().apply { packageName = "com.example.chat" }
        val tekst = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val klik = java.util.concurrent.atomic.AtomicBoolean(false)
        val s = servis.get()
        s.prednjaAplikacija = { if (tekst.get() == null) "com.example.home" else "com.example.chat" }
        s.izabranoPolje = { IzborPolja.Izabrano(it, 1, "") }
        s.otvoriPolje = {
            tekst.get()?.let { sada ->
                InsertService.PoljeUzivo(polje, sada, sada.isEmpty(), klik.get(), false) { deo, sme ->
                    if (rucno || !sme()) false else { tekst.set(sada + deo); true }
                }
            }
        }
        fun korak(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
        cekaj("prepis bez polja") { korak(250); prikaz == "jedan dva" }
        assertTrue(DictationService.isRecording)
        val pre = if (rucno) "typed by hand" else "jedan dva"
        tekst.set(if (rucno) pre else "")
        cekaj("ceo tekst u polju") { korak(250); tekst.get() == pre }
        repeat(3) { korak(250); Thread.sleep(20) }
        klik.set(dugme)
        tekst.set("")
        DictationService.proveriSlanje!!.invoke()
        val od = android.os.SystemClock.elapsedRealtime()
        cekaj("Send") { korak(5); !DictationService.isRecording }
        val trajalo = android.os.SystemClock.elapsedRealtime() - od
        println("MERENJE Send dugme=$dugme rucno=$rucno ms=$trajalo")
        assertTrue("potvrda $trajalo ms", trajalo in (if (dugme) 80L..140L else 180L..240L))
        assertTrue(mikrofon.pusten)
        assertNull("okvir nestaje istog trena", okvirIliNista())
        // Nov diktat krece odmah, dok se prethodni dovrsava.
        komanda(DictationService.ACTION_START)
        assertTrue(DictationService.isRecording)
        cekaj("istorija prvog") { korak(50); "jedan dva tri" in cfg.history() }
        assertTrue("kraj prvog ne gasi drugi", DictationService.isRecording)
        assertEquals("", tekst.get())
        komanda(DictationService.ACTION_RESET)
        cekaj("oba reda") { redovi.count { "ishod=" in it } == 2 }
    }

    @Test fun slanjeDugmetomUKasnoDodirnutomPolju() = kasnoPoljePaSlanje(dugme = true, rucno = false)
    @Test fun slanjeTasteromUKasnoDodirnutomPolju() = kasnoPoljePaSlanje(dugme = false, rucno = false)
    @Test fun slanjeRucnogTekstaDugmetom() = kasnoPoljePaSlanje(dugme = true, rucno = true)

    @Test fun oznakaSeVracaKadSistemSkineProzor() {
        cfg.typeWhileSpeaking = true
        kreni("soniox", TokServer(false), TokServer(true))
        fun korak() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        servis.get().prednjaAplikacija = { "com.example.a" }
        servis.get().otvoriPolje = { null }
        korak()
        servis.get().prednjaAplikacija = { "com.example.home" }
        cekaj("mala oznaka") { korak(); okvirIliNista() == "Recording…" }
        val p = DictationService::class.java.getDeclaredField("pilula").apply { isAccessible = true }.get(servis.get())
        val prozor = Pilula::class.java.getDeclaredField("pill").apply { isAccessible = true }
        val stari = prozor.get(p) as android.view.View
        app.getSystemService(android.view.WindowManager::class.java).removeViewImmediate(stari)
        cekaj("nov prozor") { korak(); (prozor.get(p) as android.view.View?).let { it !== stari && it?.isAttachedToWindow == true } }
        assertEquals("Recording…", okvirIliNista())
        komanda(DictationService.ACTION_RESET)
        assertNull(okvirIliNista())
        cekaj("red") { redovi.any { "ishod=" in it } }
    }

    private fun okvirIliNista(): String? {
        val p = DictationService::class.java.getDeclaredField("pilula").apply { isAccessible = true }.get(servis.get())
        val t = Pilula::class.java.getDeclaredField("preview").apply { isAccessible = true }.get(p)
        return (t as android.widget.TextView?)?.text?.toString()
    }

    private fun okvir(): String {
        val p = DictationService::class.java.getDeclaredField("pilula").apply { isAccessible = true }.get(servis.get())
        val t = Pilula::class.java.getDeclaredField("preview").apply { isAccessible = true }.get(p)
        return (t as android.widget.TextView).text.toString()
    }

    @Test fun iskljucenaOpcijaNePratiAplikaciju() {
        kreni("soniox", TokServer(false), TokServer(true))
        val pitanja = java.util.concurrent.atomic.AtomicInteger()
        servis.get().prednjaAplikacija = { "com.example.app${pitanja.incrementAndGet()}" }
        servis.get().otvoriPolje = { pitanja.incrementAndGet(); null }
        cekaj("prikaz") {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250))
            prikaz == "jedan dva"
        }
        komanda(DictationService.ACTION_STOP)
        cekaj("istorija") { cfg.history() == listOf("jedan dva tri") }
        assertEquals(0, pitanja.get())
        assertTrue(redovi.none { "zastoj=" in it })
    }

    private fun padPreStopa(usluga: String) {
        // Gemini se obnavlja sam; kad i obnova padne, ceo zvuk ide drugim putem.
        val lose = Array(4) { if (it == 0) TokVeza.PADNE_U_TOKU else TokVeza.ODBIJA }
        if (usluga == "soniox") kreni(usluga, TokServer(false), TokServer(true, *lose))
        else kreni(usluga, TokServer(false, *lose), TokServer(true))
        val moj = if (usluga == "soniox") soniox else gemini
        cekaj("pad") { moj.zvuk.size == (if (usluga == "soniox") 1 else 4) && mikrofon.dao > 40 * 3200 }
        assertTrue("mikrofon ne staje na padu", DictationService.isRecording)
        komanda(DictationService.ACTION_STOP)
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        assertEquals("greska", red(0)["ishod"])
        assertEquals(1, redovi.count { "vrsta=rezerva" in it })
        assertEquals("ceo zvuk ide u rezervu", mikrofon.dao.toString(), red(1)["pcm"])
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test fun padPreStopaGemini() = padPreStopa("gemini_live")
    @Test fun padPreStopaSoniox() = padPreStopa("soniox")

    @Test
    fun prolazanPadGeminiSeObnoviBezRezerve() {
        kreni("gemini_live", TokServer(false, TokVeza.PADNE_U_TOKU), TokServer(true))
        cekaj("obnova") { gemini.zvuk.size == 2 && gemini.zvuk[1] > 8 * 3200 }
        komanda(DictationService.ACTION_STOP)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        assertEquals(1, redovi.size)
        assertEquals(listOf("ok", "2"), listOf("ishod", "veza").map { red(0)[it] })
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test
    fun padNaStopGemini() {
        kreni("gemini_live", TokServer(false, TokVeza.PADNE_NA_KRAJU), TokServer(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        // Stvaran pad posle Stop-a: obnova je dovoljna, rezerva ne treba.
        assertEquals(listOf("2", "ok"), listOf("veza", "ishod").map { red(0)[it] })
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals(listOf("jedan dva tri"), cfg.history())
    }

    @Test
    fun padNaStopSoniox() {
        kreni("soniox", TokServer(false), TokServer(true, TokVeza.PADNE_NA_KRAJU))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        assertEquals("greska", red(0)["ishod"])
        assertEquals(1, gemini.zvuk.size)
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals("jedan dva tri", cfg.history().first())
    }

    /** 1.122: rezervni prepis koji Soniox prekine nije ceo; ide sledeci put. */
    private fun prekinutaRezerva(kako: TokVeza) {
        kreni("gemini_live", TokServer(false, TokVeza.PADNE_U_TOKU, TokVeza.ODBIJA, TokVeza.ODBIJA, TokVeza.ODBIJA),
            TokServer(true, kako))
        cekaj("pad") { gemini.zvuk.size == 4 && mikrofon.dao > 30 * 3200 }
        komanda(DictationService.ACTION_STOP)
        cekaj("rezerva") { redovi.count { "vrsta=rezerva" in it } == 2 }
        jos()
        // Red glavne sesije ume da stigne i posle prvog reda rezerve.
        val rezerva = redovi.indices.filter { "vrsta=rezerva" in redovi[it] }.map(::red)
        assertEquals(listOf("soniox" to "greska", "gemini_live" to "ok"),
            rezerva.map { it["servis"] to it["ishod"] })
        assertEquals("ceo zvuk i drugi put", rezerva[0]["pcm"], rezerva[1]["pcm"])
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals("jedan dva tri", cfg.history().first())
    }

    @Test fun rezervaPrekinutaUToku() = prekinutaRezerva(TokVeza.PADNE_U_TOKU)
    @Test fun rezervaPrekinutaNaKraju() = prekinutaRezerva(TokVeza.PADNE_NA_KRAJU)
    @Test fun rezervaPrekinutaPosleKraja() = prekinutaRezerva(TokVeza.DEO_PA_CLOSE)

    @Test
    fun vezaKojaStojiPosleStopaSePrekidaIIdeURezervu() {
        DictationService.krajRokMs = 30_000L
        kreni("soniox", TokServer(false), TokServer(true, TokVeza.CUTI))
        cekaj("zvuk") { mikrofon.dao > 12 * 3200 }
        komanda(DictationService.ACTION_STOP)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(31))
        cekaj("rezerva") { redovi.any { "vrsta=rezerva" in it } }
        jos()
        // Nista nije bilo na traci, pa je ovo jedini primerak teksta.
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals(listOf("jedan dva tri"), cfg.history())
    }

    private fun otkaz(usluga: String) {
        kreni(usluga, TokServer(false), TokServer(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_RESET)
        cekaj("red") { redovi.isNotEmpty() }
        jos()
        assertEquals(1, redovi.size)
        assertEquals(listOf("otkazano", "1"), listOf("ishod", "veza").map { red(0)[it] })
        assertEquals(1, gemini.zvuk.size + soniox.zvuk.size)
        assertEquals(emptyList<String>(), clipboard.toList())
        assertEquals(listOf("jedan dva"), cfg.history())
    }

    @Test fun otkazGemini() = otkaz("gemini_live")
    @Test fun otkazSoniox() = otkaz("soniox")

    @Test
    fun novDiktatOdmahPosleStopaImaSvojuVezu() {
        kreni("soniox", TokServer(false), TokServer(true))
        cekaj("prikaz") { prikaz == "jedan dva" }
        komanda(DictationService.ACTION_STOP)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        komanda(DictationService.ACTION_START)
        assertTrue(DictationService.isRecording)
        cekaj("prvi gotov") { redovi.isNotEmpty() }
        cekaj("drugi prikaz") { prikaz == "jedan dva" }
        assertTrue("kraj prvog ne gasi drugi", DictationService.isRecording && !mikrofon.pusten)
        komanda(DictationService.ACTION_STOP)
        cekaj("drugi gotov") { redovi.size == 2 }
        jos()
        assertEquals(2, soniox.zvuk.size)
        assertEquals(0, gemini.zvuk.size)
        assertTrue(redovi.all { "ishod=ok" in it && "veza=1" in it })
        assertEquals(emptyList<String>(), clipboard.toList())
    }
}
