"""Kompresija zvuka (1.116): Opus ka Sonioxu i povratak na PCM, bez mreze."""

import hashlib
import struct
import unittest
from unittest import mock

from dictate import config, flac, geministt, opus, settings_window, sonioxstt
from dictate.tok_google import GoogleTok
from tests.test_soniox import LazniWS

GOVOR = struct.pack("<1600h", *([8000, -8000] * 800))      # 100 ms, glasno
CFG = {"soniox_api_key": "x", "sample_rate": 16000}


def tok(tekst, od, do, konacan=True):
    return {"text": tekst, "start_ms": od, "end_ms": do, "is_final": konacan}


class Server:
    """Redom vraca veze; svaka je funkcija (ws, broj binarnih) -> odgovori."""

    def __init__(self, *ponasanja):
        self.ponasanja, self.veze = list(ponasanja), []

    def __call__(self, url, timeout):
        server, ponasanje = self, self.ponasanja[len(self.veze)]

        class WS(LazniWS):
            def send_bytes(self, data):
                super().send_bytes(data)
                n = sum(v == "bin" for v, _ in self.poslato)
                self.odgovori += ponasanje.get(n, [])

            def send_text(self, tekst):
                self.poslato.append(("text", tekst))
                self.odgovori += ponasanje.get("kraj", [{"tokens": [], "finished": True}])

        self.veze.append(WS(url, timeout))
        return server.veze[-1]

    def zvuk(self, i):
        return b"".join(d for v, d in self.veze[i].poslato if v == "bin")

    def format(self, i):
        return self.veze[i].poslato[0][1]["audio_format"]


KRAJ = {"kraj": [{"tokens": [tok(" gotovo", 0, 100)], "finished": True}]}


class SonioxKompresija(unittest.TestCase):
    def setUp(self):
        p = mock.patch.object(sonioxstt, "_kompresija_radi", True)
        p.start()
        self.addCleanup(p.stop)

    def _radi(self, server, komada=20, **cfg):
        import time

        def komadi():
            for _ in range(komada):
                yield GOVOR
                time.sleep(0.002)
        self.prikaz = []
        return sonioxstt.recognize_live_stream(
            komadi(), {**CFG, **cfg}, on_update=self.prikaz.append, _ws_factory=server)

    def test_podrazumevano_ogg_opus_i_manje_podataka(self):
        s = Server(KRAJ)
        self.assertEqual(self._radi(s), "gotovo")
        self.assertEqual(s.format(0), "ogg")
        self.assertNotIn("sample_rate", s.veze[0].poslato[0][1])
        self.assertTrue(s.zvuk(0).startswith(b"OggS"))
        self.assertLess(len(s.zvuk(0)), 20 * len(GOVOR) / 4)
        # Stop: posle poslednjeg zvuka ide prazna poruka, i to poslednja.
        self.assertEqual(s.veze[0].poslato[-1], ("text", ""))

    def test_ceo_zvuk_stigne_do_kraja_toka(self):
        s = Server(KRAJ)
        self._radi(s, komada=7)
        granule = 0
        ogg = s.zvuk(0)
        i = 0
        while i < len(ogg):
            self.assertEqual(ogg[i:i + 4], b"OggS")
            granule = struct.unpack("<q", ogg[i + 6:i + 14])[0]
            n = ogg[i + 26]
            i += 27 + n + sum(ogg[i + 27:i + 27 + n])
        self.assertGreaterEqual(granule, 7 * 4800)      # 700 ms na 48 kHz

    def test_iskljuceno_salje_isti_pcm_kao_ranije(self):
        s = Server(KRAJ)
        self._radi(s, compress_audio=False)
        self.assertEqual(s.format(0), "pcm_s16le")
        self.assertEqual(s.zvuk(0), GOVOR * 20)

    def test_bez_kodera_odmah_pcm(self):
        s = Server(KRAJ)
        with mock.patch.object(opus, "Tok", side_effect=opus.OpusGreska("nema")):
            self.assertEqual(self._radi(s), "gotovo")
        self.assertEqual(s.format(0), "pcm_s16le")
        self.assertEqual(s.zvuk(0), GOVOR * 20)

    def test_odbijen_format_nastavlja_pcm_od_pocetka(self):
        s = Server({1: [{"error_code": 400, "error_message": "bad audio"}]}, KRAJ, KRAJ)
        self.assertEqual(self._radi(s), "gotovo")
        self.assertEqual(s.format(1), "pcm_s16le")
        self.assertEqual(s.zvuk(1), GOVOR * 20)
        # Sledeci diktat ne proba ponovo ono sto ne radi.
        self._radi(s)
        self.assertEqual(s.format(2), "pcm_s16le")

    def test_koder_stane_usred_diktata_bez_gubitka(self):
        class Koder:
            def __init__(self, rate):
                self.n = 0

            def koduj(self, pcm):
                self.n += 1
                if self.n > 15:
                    raise opus.OpusGreska("stao")
                return [b"x" * 40] * 5

            def zatvori(self):
                pass

        # Do 1000 ms je potvrdjeno „Dobar dan" i pocetak reci „svi|ma".
        s = Server({12: [{"tokens": [tok("Dobar", 0, 300), tok(" dan", 300, 700),
                                     tok(" svi", 800, 1000)]}]},
                   {"kraj": [{"tokens": [tok("svima", 100, 400)], "finished": True}]})
        pravi = opus.Tok
        with mock.patch.object(opus, "Tok", lambda rate: pravi(rate, Koder)):
            self.assertEqual(self._radi(s), "Dobar dan svima")
        # Poslednja rec ide cela iznova: od 700 ms do kraja, bez rupe.
        self.assertEqual(s.zvuk(1), GOVOR * 13)
        self.assertEqual(self.prikaz[-1], "Dobar dan svima")

    def test_zatvoren_segment_nastavlja_iza_njega(self):
        t = [tok("Jedan", 0, 300), tok("<end>", 0, 0)]        # tako ga Soniox stvarno salje
        self.assertEqual(sonioxstt._granica(t), (2, 300))
        self.assertEqual(sonioxstt._granica([]), (0, 0))
        self.assertEqual(sonioxstt._granica([tok("Jed", 0, 300)]), (0, 0))

    def test_prazan_prepis_govora_proba_pcm_a_tisina_ne(self):
        s = Server({}, KRAJ)
        self.assertEqual(self._radi(s), "gotovo")
        self.assertEqual(s.format(1), "pcm_s16le")
        s = Server({})
        with mock.patch.object(sonioxstt, "_kompresija_radi", True):
            self.assertEqual(sonioxstt.recognize_live_stream(
                [bytes(3200)] * 20, CFG, _ws_factory=s), "")
        self.assertEqual(len(s.veze), 1)

    def test_los_kljuc_nije_greska_kompresije(self):
        s = Server({1: [{"error_code": 401, "error_message": "key"}]})
        with self.assertRaises(sonioxstt.SonioxError):
            self._radi(s)
        self.assertEqual(len(s.veze), 1)
        self.assertTrue(sonioxstt._kompresija_radi)


class OggOmot(unittest.TestCase):
    def test_isti_bajtovi_kao_android(self):
        o = opus.Ogg()
        d = o.zaglavlje() + o.strana([bytes(range(10)), b"\1" * 300]) + o.strana([b"\2" * 255])
        self.assertEqual(hashlib.sha256(d).hexdigest(),
                         "c37eb26032de626e94f3b83562a30c6d14f74829ebe46d4f9a0f005f981ff29c")

    def test_koder_koji_cuti_je_greska(self):
        class Nem:
            def __init__(self, rate):
                pass

            def koduj(self, pcm):
                return []
        t = opus.Tok(koder=Nem)
        with self.assertRaises(opus.OpusGreska):
            for _ in range(6):
                t.dodaj(GOVOR)


class Podesavanje(unittest.TestCase):
    def test_podrazumevano_ukljuceno_i_izbor_prezivi(self):
        self.assertTrue(config.DEFAULTS["compress_audio"])
        cfg = config.desktop_policy({"compact_desktop_v1": True, "compress_audio": False,
                                     "transcription_provider": "soniox"})
        self.assertFalse(cfg["compress_audio"])

    def test_napomena_kad_servis_ne_podrzava(self):
        n = settings_window.kompresija_napomena
        self.assertIn("Gemini", n({"transcription_provider": "gemini_live"}))
        self.assertEqual(n({"transcription_provider": "soniox"}), "")
        with mock.patch.object(flac, "available", return_value=False):
            self.assertIn("ffmpeg", n({"transcription_provider": "google"}))
        with mock.patch.object(flac, "available", return_value=True):
            self.assertEqual(n({"transcription_provider": "google"}), "")

    def test_gemini_uvek_salje_pcm(self):
        poslato = []

        class WS(LazniWS):
            def __init__(self, *a, **k):
                super().__init__("")
                self.odgovori = [{"setupComplete": {}},
                                 {"serverContent": {"inputTranscription": {"text": "da"}}}]

            def send_json(self, poruka):
                poslato.append(poruka)

            def set_timeout(self, s):
                pass
        with mock.patch.object(geministt, "WebSocket", WS):
            geministt.recognize_live(GOVOR, {"polish_api_key": "x", "compress_audio": True})
        zvuk = [p["realtimeInput"]["audio"]["mimeType"] for p in poslato
                if "audio" in p.get("realtimeInput", {})]
        self.assertEqual(set(zvuk), {"audio/pcm;rate=16000"})

    def test_google_postuje_prekidac(self):
        for ukljuceno in (True, False):
            app = GoogleTok()
            app.cfg = {"sample_rate": 16000, "compress_audio": ukljuceno}
            with mock.patch("dictate.tok_google.webstt.recognize_full",
                            return_value=("", 0.0)) as f:
                app._recognize_google(b"x")
            self.assertIs(f.call_args.kwargs["compress"], ukljuceno)


if __name__ == "__main__":
    unittest.main()
