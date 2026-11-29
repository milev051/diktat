"""Osvežavanje istorije ne sme da ugasi mikrofon novog diktata."""

import unittest
from unittest.mock import patch

from dictate import audio


class Strim:
    def __init__(self, callback, daje_zvuk=True, **kwargs):
        self.callback = callback
        self.daje_zvuk = daje_zvuk
        self.active = False

    def start(self):
        self.active = True
        if self.daje_zvuk:
            self.callback(b"\x00\x00" * 1600, 1600, None, None)

    def stop(self):
        self.active = False

    def close(self):
        self.active = False


class ZivotniCiklus(unittest.TestCase):
    def test_brzi_novi_diktat_prezivi_osvezavanje_prethodne_istorije(self):
        with patch.object(audio.sd, "RawInputStream", side_effect=Strim), \
                patch.object(audio.sd, "_terminate") as terminate, \
                patch.object(audio.sd, "_initialize"):
            stari, novi = audio.Recorder(), audio.Recorder()
            try:
                stari.start()
                stari.stop()
                stari.close()
                novi.start()
                self.assertFalse(audio.refresh_devices())
                terminate.assert_not_called()
                self.assertTrue(novi._stream.active)
                pre = novi.captured
                novi._stream.callback(b"\x01\x00" * 1600, 1600, None, None)
                self.assertGreater(novi.captured, pre)
            finally:
                stari.close()
                novi.close()
            self.assertTrue(audio.refresh_devices())
            terminate.assert_called_once()

    def test_otvoren_mikrofon_bez_zvuka_se_ponovo_otvara(self):
        strimovi = []

        def napravi(**kw):
            strim = Strim(daje_zvuk=bool(strimovi), **kw)
            strimovi.append(strim)
            return strim

        with patch.object(audio.sd, "RawInputStream", side_effect=napravi), \
                patch.object(audio.sd, "_terminate"), \
                patch.object(audio.sd, "_initialize"), \
                patch.object(audio, "START_ROK", 0.001):
            snimac = audio.Recorder()
            try:
                snimac.start()
                self.assertEqual(len(strimovi), 2)
                self.assertFalse(strimovi[0].active)
                self.assertTrue(strimovi[1].active)
                self.assertGreater(snimac.captured, 0)
            finally:
                snimac.close()

    def test_neuspeo_mikrofon_se_ne_prijavljuje_kao_snima(self):
        with patch.object(audio.sd, "RawInputStream", side_effect=lambda **kw: Strim(daje_zvuk=False, **kw)), \
                patch.object(audio.sd, "_terminate"), \
                patch.object(audio.sd, "_initialize"), \
                patch.object(audio, "START_ROK", 0.001):
            snimac = audio.Recorder()
            with self.assertRaisesRegex(RuntimeError, "ne šalje zvuk"):
                snimac.start()
            self.assertIsNone(snimac._stream)
            self.assertNotIn(snimac, audio._active_recorders)


class ZaglavljenoZatvaranje(unittest.TestCase):
    """1.96: CoreAudio stop() koji visi ne sme da blokira sledeci diktat."""

    def test_novi_diktat_krece_dok_stari_strim_visi_u_stop(self):
        import threading
        import time
        pusti = threading.Event()

        class Visi(Strim):
            def stop(self):
                pusti.wait(10)
                super().stop()

        strimovi = []

        def napravi(**kw):
            s = (Visi if not strimovi else Strim)(**kw)
            strimovi.append(s)
            return s

        with patch.object(audio.sd, "RawInputStream", side_effect=napravi), \
                patch.object(audio.sd, "_terminate"), \
                patch.object(audio.sd, "_initialize"):
            stari, novi = audio.Recorder(), audio.Recorder()
            try:
                stari.start()
                stari.stop()
                threading.Thread(target=stari.close, daemon=True).start()
                time.sleep(0.05)
                t = time.monotonic()
                self.assertFalse(audio.refresh_devices())   # stari jos aktivan: bez terminate
                novi.start()
                self.assertLess(time.monotonic() - t, 1.0)
                self.assertTrue(novi._stream.active)
            finally:
                pusti.set()
                novi.close()
                stari.close()

    def test_zauzeta_brava_daje_gresku_umesto_cekanja_zauvek(self):
        import time
        with patch.object(audio, "OTVORI_ROK", 0.1), patch.object(audio, "OSVEZI_ROK", 0.05), \
                patch.object(audio.sd, "RawInputStream", side_effect=Strim):
            audio._pa_lock.acquire()
            try:
                t = time.monotonic()
                self.assertFalse(audio.refresh_devices())
                with self.assertRaises(audio.MikrofonZauzet):
                    audio.Recorder().start()
                self.assertLess(time.monotonic() - t, 1.0)
            finally:
                audio._pa_lock.release()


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
