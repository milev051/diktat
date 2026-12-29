"""Red `zvuk` u dnevniku (1.118): brojevi se porede sa onim što je server primio."""

import base64
import hashlib
import json
import socket
import struct
import threading
import time
import unittest
import urllib.error
from types import SimpleNamespace
from unittest.mock import MagicMock, Mock, patch

from dictate import (dnevnik, flac, geministt, openai, potrosnja, prepis_sacuvanog,
                     sonioxstt, webstt, wsock)
from dictate.app import DictateApp

GOVOR = struct.pack("<1600h", *([8000, -8000] * 800))      # 100 ms


class Server:
    """Pravi WebSocket server na ovom računaru; broji svaki primljen bajt."""

    def __init__(self, *ponasanja):
        self.ponasanja, self.primljeno, self.zvuk, self.broj = ponasanja, 0, [], 0
        self.uho = socket.create_server(("127.0.0.1", 0))
        self.url = f"ws://127.0.0.1:{self.uho.getsockname()[1]}/"
        self.nit = threading.Thread(target=self._radi, daemon=True)
        self.nit.start()

    def _radi(self):
        for p in self.ponasanja:
            s, _ = self.uho.accept()
            self.broj += 1
            self.zvuk.append(0)
            try:
                with s:
                    self._posluzi(s, p)
            except (OSError, ValueError):
                pass
        self.uho.close()            # sledeća veza se odmah odbija, ne visi

    def _tacno(self, s, n):
        d = b""
        while len(d) < n:
            k = s.recv(n - len(d))
            if not k:
                raise OSError("kraj")
            d += k
        self.primljeno += n
        return d

    def _posluzi(self, s, ponasanje):
        glava = b""
        while not glava.endswith(b"\r\n\r\n"):
            glava += self._tacno(s, 1)
        kljuc = glava.split(b"Sec-WebSocket-Key: ")[1].split(b"\r\n")[0].decode()
        prihvati = base64.b64encode(hashlib.sha1((kljuc + wsock.GUID).encode()).digest())
        s.sendall(b"HTTP/1.1 101 OK\r\nSec-WebSocket-Accept: " + prihvati + b"\r\n\r\n")

        def posalji(poruka):
            d = json.dumps(poruka).encode()
            s.sendall(b"\x81\x7e" + struct.pack("!H", len(d)) + d)
        self.uredno = lambda: s.sendall(b"\x88\x02\x03\xe8")
        n = 0
        while True:
            h = self._tacno(s, 2)
            duzina = h[1] & 0x7F
            if duzina == 126:
                duzina = struct.unpack("!H", self._tacno(s, 2))[0]
            maska = self._tacno(s, 4)
            d = self._tacno(s, duzina)
            d = bytes(b ^ maska[i % 4] for i, b in enumerate(d))
            if h[0] & 0x0F == wsock.OP_CLOSE:
                return
            if h[0] & 0x0F == wsock.OP_BINARY:
                self.zvuk[-1] += len(d)
                n += 1
            if ponasanje(d, n, posalji, self) is False:
                return


def gemini(d, _n, posalji, server, padne_posle=None):
    poruka = json.loads(d)
    if "realtimeInput" not in poruka:
        posalji({"setupComplete": {}})
    elif "audio" in poruka["realtimeInput"]:
        server.zvuk[-1] += len(base64.b64decode(poruka["realtimeInput"]["audio"]["data"]))
        if padne_posle and server.zvuk[-1] >= padne_posle:
            return False
    else:
        posalji({"serverContent": {"inputTranscription": {"text": "gotovo"},
                                   "turnComplete": True}})
        server.uredno()


def soniox(d, n, posalji, _server, greska_na=None, kod=400):
    if greska_na and n == greska_na:
        posalji({"error_code": kod, "error_message": "x"})
        return False
    if not d:
        posalji({"tokens": [{"text": "gotovo", "start_ms": 0, "end_ms": 100,
                             "is_final": True}], "finished": True})


class Potrosnja(unittest.TestCase):
    def setUp(self):
        self.redovi = []
        for p in (patch.object(dnevnik, "zapisi",
                               lambda d, **p: self.redovi.append((d, p))),
                  patch.object(sonioxstt, "_kompresija_radi", True),
                  patch("dictate.snimanje.traceback.print_exc")):
            p.start()
            self.addCleanup(p.stop)

    def _sesija(self, servis, url, komada=10, otkazi=False, **cfg):
        app = DictateApp.__new__(DictateApp)
        for ime in ("upis", "state", "_release_recorder", "_add_recorded_seconds",
                    "_settle_phase", "_zapamti_problem", "_live_preview",
                    "_sacuvaj_prepis"):
            setattr(app, ime, Mock())
        app.cfg = {"sample_rate": 16000, "transcription_provider": servis,
                   "polish_api_key": "x", "soniox_api_key": "x", "live_diagnostics": False,
                   **cfg}
        app._recorder, app._dump, app._debug_sessions = None, None, {}
        rec = SimpleNamespace(session=7, ticket=5, captured=komada * len(GOVOR),
                              cancelled=False, zaustavljen=True, snimak=None, live_text="",
                              prikaz_u_polju="", stop=Mock())

        def komadi(_recorder):
            for _ in range(komada):
                yield GOVOR
                time.sleep(0.005)
            rec.cancelled = otkazi
        app._tracked = komadi
        with patch.object(geministt, "WS_ENDPOINT", url), \
             patch.object(sonioxstt, "WS_ENDPOINT", url), \
             patch.object(geministt, "RETRY_WAIT", 0.01):
            app._run_session(rec)
        redovi = [p for d, p in self.redovi if d == "zvuk"]
        self.assertEqual(len(redovi), 1)
        return redovi[0]

    def test_gemini(self):
        s = Server(gemini)
        r = self._sesija("gemini_live", s.url)
        s.nit.join(3)
        self.assertEqual((r["sesija"], r["servis"], r["vrsta"], r["ishod"], r["format"]),
                         (7, "gemini_live", "diktat", "ok", "pcm"))
        self.assertEqual((r["trajanje"], r["pcm"]), ("1.0s", 32000))
        self.assertEqual(r["kodirano"], s.zvuk[0])
        # Base64 i JSON: bar trećina više od samog zvuka.
        self.assertGreater(r["poslato"], r["kodirano"] * 4 / 3)
        # Server ne pročita CLOSE okvir (8 bajtova), ostalo mora da se složi.
        self.assertIn(r["poslato"] - s.primljeno, (0, 8))

    def test_gemini_nova_veza_se_sabira(self):
        s = Server(lambda *a: gemini(*a, padne_posle=9600), gemini)
        r = self._sesija("gemini_live", s.url)
        s.nit.join(3)
        self.assertEqual((r["veza"], r["ishod"]), (2, "ok"))
        self.assertGreaterEqual(r["kodirano"], sum(s.zvuk))
        self.assertGreater(r["kodirano"], r["pcm"])

    def test_soniox_opus(self):
        s = Server(soniox)
        r = self._sesija("soniox", s.url)
        s.nit.join(3)
        self.assertEqual((r["format"], r["ishod"], r["pad"], r["veza"]),
                         ("ogg-opus", "ok", 0, 1))
        self.assertEqual(r["kodirano"], s.zvuk[0])
        self.assertLess(r["kodirano"], r["pcm"] / 4)
        self.assertEqual(r["poslato"], s.primljeno)

    def test_soniox_pad_na_pcm(self):
        s = Server(lambda *a: soniox(*a, greska_na=2), soniox)
        r = self._sesija("soniox", s.url)
        s.nit.join(3)
        self.assertEqual((r["format"], r["pad"], r["veza"], r["ishod"]),
                         ("ogg-opus+pcm", 1, 2, "ok"))
        self.assertGreaterEqual(r["kodirano"], sum(s.zvuk))
        self.assertEqual(s.zvuk[1], 32000)

    def test_soniox_greska(self):
        s = Server(lambda *a: soniox(*a, greska_na=2, kod=401))
        r = self._sesija("soniox", s.url, rezervni_prepis=False)
        self.assertEqual((r["ishod"], r["servis"], r["veza"]), ("greska", "soniox", 1))
        self.assertGreater(r["poslato"], 0)

    def test_bez_mreze_i_dalje_ima_red(self):
        with socket.create_server(("127.0.0.1", 0)) as u:
            url = f"ws://127.0.0.1:{u.getsockname()[1]}/"
        r = self._sesija("soniox", url)
        self.assertEqual((r["ishod"], r["format"], r["kodirano"], r["poslato"]),
                         ("greska", "-", 0, 0))

    def test_otkazano(self):
        s = Server(soniox)
        self.assertEqual(self._sesija("soniox", s.url, otkazi=True)["ishod"], "otkazano")

    def _http(self, ishodi):
        def urlopen(request, timeout):
            i = ishodi.pop(0)
            if isinstance(i, Exception):
                raise i
            return MagicMock(read=lambda: i)
        return patch("urllib.request.urlopen", urlopen)

    def test_google_ponavljanje_i_flac(self):
        odgovor = b'{"result":[{"alternative":[{"transcript":"da","confidence":1}]}]}'
        greska = urllib.error.HTTPError("u", 503, "x", {}, None)
        with self._http([greska, urllib.error.URLError("nema"), odgovor]), \
             patch.object(flac, "encode", return_value=b"f" * 100), \
             patch.object(webstt, "RETRY_WAIT", 0):
            r = self._sesija("google", "", continuous=False)
        # Zahtev bez veze (URLError) nije stigao do servera i ne broji se.
        self.assertEqual((r["format"], r["kodirano"], r["poslato"], r["veza"]),
                         ("flac", 200, 200, 2))

    def test_google_delovi_u_drugim_nitima(self):
        b = potrosnja.Brojac(3, "google")
        app = DictateApp.__new__(DictateApp)
        rec = SimpleNamespace(google_delovi=[], google_niti=[])
        app._google_preview = Mock()

        def prepoznaj(pcm):
            time.sleep(0.05)
            potrosnja.http("flac", 10, 10)
            return "da"
        app._recognize_or_keep = prepoznaj
        with potrosnja.uz(b):
            app._ship_segment(GOVOR, rec)
            app._ship_segment(GOVOR, rec)
        b.zavrsi("ok", 6400)
        self.assertEqual(self.redovi, [])       # čeka se poslednji deo
        for nit in rec.google_niti:
            nit.join()
        self.assertEqual(len(self.redovi), 1)
        self.assertEqual(self.redovi[0][1]["poslato"], 20)

    def test_openai_ukupno_nosi_i_omot(self):
        b = potrosnja.Brojac(1, "openai")
        with self._http([b'{"text":"da"}']), potrosnja.uz(b), \
             patch.object(flac, "encode", return_value=None):
            openai.recognize(GOVOR * 5, {"openai_api_key": "x"})
        self.assertEqual((b.formati, b.kodirano), (["wav"], 16044))
        self.assertGreater(b.ukupno, b.kodirano)

    def test_rezervni_prepis_ima_svoj_red_po_servisu(self):
        app = DictateApp.__new__(DictateApp)
        app.cfg = {"transcription_provider": "gemini_live", "sample_rate": 16000}
        with patch.object(sonioxstt, "recognize", side_effect=RuntimeError), \
             patch.object(geministt, "recognize", return_value="da"):
            self.assertEqual(app._prepisi_drugim_putem(GOVOR, 9), "da")
        self.assertEqual([(p["sesija"], p["vrsta"], p["servis"], p["ishod"])
                          for _, p in self.redovi],
                         [(9, "rezerva", "soniox", "greska"),
                          (9, "rezerva", "gemini_live", "ok")])

    def test_sacuvan_snimak_ima_red(self):
        self.assertEqual(potrosnja.izmeri(None, "google", "sacuvan", GOVOR, 16000,
                                          lambda: "da"), "da")
        self.assertEqual((self.redovi[0][1]["sesija"], self.redovi[0][1]["vrsta"]),
                         ("-", "sacuvan"))
        self.assertTrue(hasattr(prepis_sacuvanog, "potrosnja"))

    def test_samo_brojevi_i_nazivi(self):
        r = self._sesija("soniox", Server(soniox).url)
        self.assertEqual(set(r), {"sesija", "vrsta", "servis", "ishod", "trajanje",
                                  "format", "pcm", "kodirano", "poslato", "veza", "pad"})
        self.assertNotIn("gotovo", str(r))

    def test_pokvaren_dnevnik_ne_obara_diktat(self):
        with patch.object(dnevnik, "zapisi", side_effect=OSError):
            potrosnja.Brojac(1, "soniox").zavrsi("ok", 10)
        potrosnja.zvuk("pcm", 1)                # bez sesije: ništa
        potrosnja.pad()


if __name__ == "__main__":
    unittest.main()
