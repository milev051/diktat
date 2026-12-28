"""Osvezavanje spiska uredjaja i dnevnik; mikrofon je u test_mikrofon_proces.py."""

import time
import unittest
from unittest.mock import patch

from dictate import audio


class Osvezavanje(unittest.TestCase):
    def test_zauzeta_brava_ne_blokira_prozor(self):
        with patch.object(audio, "OSVEZI_ROK", 0.05), \
                patch.object(audio.sd, "_terminate") as terminate:
            with audio._pa_lock:
                t = time.monotonic()
                self.assertFalse(audio.refresh_devices())
                self.assertLess(time.monotonic() - t, 1.0)
            terminate.assert_not_called()


class Dnevnik(unittest.TestCase):
    def test_upis_i_stek_bez_pada(self):
        import tempfile
        from pathlib import Path
        from dictate import dnevnik
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "dnevnik.log"
            with patch.object(dnevnik, "PUTANJA", p), patch.object(dnevnik, "_log", None):
                dnevnik.zapisi("start", sesija=1)
                dnevnik.stek_svih_niti("test")
                for h in dnevnik._log.handlers:
                    h.flush()
                tekst = p.read_text()
                dnevnik._log.handlers.clear()
            self.assertIn("start sesija=1", tekst)
            self.assertIn("stek razlog=test", tekst)
            self.assertIn("test_upis_i_stek_bez_pada", tekst)
