"""1.101: posle Stop-a nista ne stize u polje sa zakasnjenjem."""

import tempfile
import threading
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

from dictate.app import DictateApp
from dictate.istorija import Arhiva
from dictate.upis import RedUpisa


class StopBezKasnjenja(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.upisano = []
        self.gotovo = threading.Event()
        self.red = RedUpisa(self.upisano.append, self.upisano.append, lambda: False,
                            lambda s, t: None, self.gotovo.set,
                            arhiva=Arhiva(Path(self.temp.name)))
        self.red.pokreni()

    def app(self, provider):
        app = DictateApp.__new__(DictateApp)
        app.upis = self.red
        app._recorder = None
        app.cfg = {"sample_rate": 16000, "transcription_provider": provider}
        app._release_recorder = Mock()
        app._add_recorded_seconds = Mock()
        app._settle_phase = Mock()
        app._deferred = Mock(return_value=False)
        app._debug_sessions = {}
        app.state = Mock()
        return app

    def recorder(self, prikaz_u_polju, live_text):
        return SimpleNamespace(session=1, ticket=self.red.novi_tiket(1), captured=0,
                               cancelled=False, snimak=None, live_text=live_text,
                               prikaz_u_polju=prikaz_u_polju)

    def zavrsi(self, app, recorder, konacan):
        app._transcribe = Mock(return_value=konacan)
        with patch("dictate.snimanje.sonioxstt.enabled", return_value=app.cfg["transcription_provider"] == "soniox"), \
             patch("dictate.snimanje.geministt.enabled", return_value=False):
            app._run_session(recorder)
        self.assertTrue(self.gotovo.wait(1))

    def test_zakasneli_rep_posle_stopa_se_ne_upisuje(self):
        app = self.app("soniox")
        # Na Stop je u polje otisao vidljiv tekst; Soniox posle vrati duzi.
        rec = self.recorder("prvi deo", "prvi deo")
        self.red.predaj_deo(rec.ticket, "prvi deo ", 1)
        self.zavrsi(app, rec, "prvi deo i zakasneli nastavak")
        self.assertEqual(self.upisano, ["prvi deo "])
        self.assertIn("zakasneli nastavak", self.red.istorija()[0])

    def test_soniox_bez_teksta_na_stop_ne_upisuje_nista(self):
        app = self.app("soniox")
        rec = self.recorder("", "")
        self.zavrsi(app, rec, "tekst koji je stigao posle Stop-a")
        self.assertEqual(self.upisano, [])
        self.assertEqual(self.red.istorija(), ["tekst koji je stigao posle Stop-a"])

    def test_google_sa_okvirom_ne_dopisuje_rep(self):
        app = self.app("google")
        rec = self.recorder("deo sa okvira", "deo sa okvira")
        self.red.predaj_deo(rec.ticket, "deo sa okvira ", 1)
        self.zavrsi(app, rec, "deo sa okvira i rep")
        self.assertEqual(self.upisano, ["deo sa okvira "])

    def test_google_bez_okvira_upisuje_rezultat(self):
        # Kratak Google diktat nema okvir; bez ovoga se ne bi upisalo nista.
        app = self.app("google")
        rec = self.recorder("", "")
        self.zavrsi(app, rec, "kratak diktat")
        self.assertEqual(self.upisano, ["kratak diktat "])


if __name__ == "__main__":
    unittest.main()
