"""Soniox prekine vezu bez `finished` (1.120, Mac): nepotpun prepis nije uspeh.

Do 1.119 je čitač tada samo izašao, a tekst koji je dotad stigao vraćen je kao
gotov diktat, bez greške. Ovde diktat ide kroz `_run_session` i pravi
WebSocket ka lokalnom serveru, sa podešavanjima koja aplikacija stvarno ima
(`desktop_policy`): do 1.121 ona nisu davala nikakav zvuk za rezervni prepis.
"""

import json
import tempfile
import threading
import time
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

from dictate import config, dnevnik, geministt, potrosnja, rezerva, sonioxstt
from dictate.app import DictateApp
from dictate.upis import RedUpisa
from tests.test_potrosnja import GOVOR, Server


def token(tekst, konacan):
    return {"tokens": [{"text": tekst, "start_ms": 0, "end_ms": 100, "is_final": konacan}]}


def soniox(ponasanje):
    """„radi“ je izmeren redosled pravog servera: ostatak, `finished`, CLOSE 1000."""
    def odgovori(d, n, posalji, server):
        if d.startswith(b"{"):
            return None                         # podešavanje
        if n == 5 and d:
            posalji(token("jedan dva", False))
        if ponasanje == "pad_u_toku" and n == 12:
            return False
        if ponasanje == "close_u_toku" and n == 12:
            server.uredno()
            return False
        if d:
            return None
        if ponasanje == "pad_na_kraju":
            return False
        if ponasanje == "close_na_kraju":
            posalji(token("jedan dva tri", True))
            server.uredno()
            return False
        if ponasanje == "cuti":
            return None
        time.sleep(0.1)
        posalji(token("jedan dva tri četiri", True))
        posalji({"tokens": [], "finished": True})
        server.uredno()
        return False
    return odgovori


class SonioxPrekid(unittest.TestCase):
    def setUp(self):
        self.redovi, self.clipboard, self.polje = [], [], []
        self.folder = Path(tempfile.mkdtemp())
        self.gemini = Mock(return_value="jedan dva tri četiri")
        for p in (patch.object(rezerva, "FOLDER", self.folder),
                  patch.object(dnevnik, "zapisi", lambda d, **p: self.redovi.append((d, p))),
                  patch.object(sonioxstt, "_kompresija_radi", True),
                  patch.object(geministt, "recognize", self.gemini),
                  patch("dictate.snimanje.insert.set_clipboard", self.clipboard.append),
                  patch("dictate.snimanje.traceback.print_exc")):
            p.start()
            self.addCleanup(p.stop)

    def _diktat(self, ponasanje, kompresija=True, stop_posle=20):
        """Diktat od `stop_posle` komada; Stop kao u `_on_stop`."""
        server = self.server = Server(soniox(ponasanje))
        app = self.app = DictateApp.__new__(DictateApp)
        for ime in ("_add_recorded_seconds", "_settle_phase", "_zapamti_problem"):
            setattr(app, ime, Mock())
        app.state = Mock()
        app.cfg = config.desktop_policy(dict(
            config.DEFAULTS, compact_desktop_v1=True, transcription_provider="soniox",
            soniox_api_key="x", polish_api_key="x", lowercase=True,
            abbreviations=False, compress_audio=kompresija))
        app._session_lock, app._starting, app._dump = threading.RLock(), 0, None
        app._debug_sessions = {}
        # Bez arhive: istorija je samo u memoriji testa.
        app.upis = RedUpisa(self.polje.append, self.polje.append, lambda: False,
                            Mock(), lambda: None)
        app.upis.pokreni()
        snimak = self.snimak = app._novi_snimak()
        rec = SimpleNamespace(session=7, ticket=0, captured=0, cancelled=False,
                              zaustavljen=False, snimak=snimak, live_text="", prikaz=None,
                              prikaz_u_polju="", stop=Mock(), _release_lock=threading.RLock())
        app._recorder = rec

        def chunks():
            for _ in range(stop_posle):
                rec.captured += len(GOVOR)
                yield GOVOR
                time.sleep(0.02)
            self.na_stopu = rec.live_text
            rec.zaustavljen = True
            app._unesi_vidljivi_prepis(rec)
        rec.chunks = chunks

        def pusti(r):
            if not r.ticket:
                r.ticket = app.upis.novi_tiket(r.session)
            app._recorder = None
        app._release_recorder = pusti
        with patch.object(sonioxstt, "WS_ENDPOINT", server.url):
            app._run_session(rec)
            for nit in threading.enumerate():
                if nit.name == "diktat-rezervni-prepis":
                    nit.join(10)
        time.sleep(0.1)
        self.zvuk = [p for d, p in self.redovi if d == "zvuk"]

    def _pad(self, ponasanje, **k):
        self._diktat(ponasanje, **k)
        self.assertEqual([(r["vrsta"], r["servis"], r["ishod"]) for r in self.zvuk],
                         [("diktat", "soniox", "greska"), ("rezerva", "gemini_live", "ok")])
        self.assertEqual(self.zvuk[0]["veza"], 1)
        # U polje samo ono što je bilo na okviru u trenutku Stop-a (1.101).
        self.assertEqual("".join(self.polje).strip(), "jedan dva")
        self.assertEqual(self.gemini.call_args.args[0], GOVOR * 20)   # ceo zvuk
        self.assertEqual(self.app.upis.istorija()[0].strip(), "jedan dva tri četiri")
        self.assertFalse(self.snimak.postoji)               # memorija je puštena
        self.assertEqual(list(self.folder.glob("*")), [])   # ništa na disku

    def test_obican_stop_je_jedna_veza_bez_rezerve(self):
        self._diktat("radi")
        self.assertEqual([(r["vrsta"], r["ishod"], r["veza"], r["pad"]) for r in self.zvuk],
                         [("diktat", "ok", 1, 0)])
        self.gemini.assert_not_called()
        self.assertFalse(self.snimak.postoji)
        self.assertEqual(self.clipboard, [])
        self.assertEqual("".join(self.polje).strip(), "jedan dva")
        self.assertEqual(self.app.upis.istorija()[0].strip(), "jedan dva tri četiri")

    def test_pad_pre_stopa(self):
        self._pad("pad_u_toku")
        self.assertEqual(self.clipboard, ["tri četiri"])

    def test_uredno_zatvaranje_pre_stopa_bez_finished(self):
        self._pad("close_u_toku")
        self.assertEqual(self.clipboard, ["tri četiri"])

    def test_pad_na_stopu(self):
        self._pad("pad_na_kraju")
        self.assertEqual(self.clipboard, ["tri četiri"])

    def test_zatvaranje_posle_stopa_sa_delom_teksta(self):
        # Server je poslao deo ostatka pa zatvorio: kod 1000, bez `finished`.
        for kompresija in (True, False):
            with self.subTest(kompresija=kompresija):
                self.redovi.clear(), self.clipboard.clear(), self.polje.clear()
                self._pad("close_na_kraju", kompresija=kompresija)
                self.assertEqual(self.clipboard, ["tri četiri"])

    def test_veza_koja_stoji_posle_stopa(self):
        with patch.object(sonioxstt, "KRAJ_ROK", 0.5):
            self._pad("cuti")

    def test_kad_i_rezerva_padne_tekst_ostaje_u_istoriji(self):
        self.gemini.side_effect = RuntimeError("nema mreže")
        self._diktat("close_na_kraju")      # i Soniox iz rezerve nema server
        self.assertIn("tekst je u istoriji", self.app.state.set.call_args.kwargs["message"])
        self.assertFalse(self.snimak.postoji)
        self.assertEqual(self.app.upis.istorija()[0].strip(), "jedan dva tri")
        self.assertEqual(self.clipboard, [])

    def test_zvuk_za_rezervu_postoji_uz_podesavanja_aplikacije(self):
        app = DictateApp.__new__(DictateApp)
        for servis, ocekivano in (("soniox", True), ("gemini_live", True), ("google", False)):
            app.cfg = config.desktop_policy(dict(
                config.DEFAULTS, compact_desktop_v1=True, transcription_provider=servis,
                soniox_api_key="x", polish_api_key="x"))
            snimak = app._novi_snimak()
            self.assertEqual(snimak is not None, ocekivano, servis)
            if snimak is not None:
                self.assertFalse(snimak.na_disku)

    def test_prepis_snimka_ne_vraca_nepotpun_tekst(self):
        # Pozivalac posle uspeha briše snimak, pa deo teksta nije uspeh.
        server = Server(soniox("close_na_kraju"))
        with patch.object(sonioxstt, "WS_ENDPOINT", server.url), \
                self.assertRaises(sonioxstt.SonioxError) as greska:
            sonioxstt.recognize(GOVOR * 20, {"soniox_api_key": "x"})
        self.assertEqual(greska.exception.delimicno, "jedan dva tri")


if __name__ == "__main__":
    unittest.main()
