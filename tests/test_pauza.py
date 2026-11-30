"""1.104: pauza diktata. Zvuk za vreme pauze se ne snima i ne salje."""
import threading
import time
import unittest

from dictate import audio, snimanje


class RecorderPauza(unittest.TestCase):
    def test_callback_odbacuje_zvuk_za_vreme_pauze(self):
        r = audio.Recorder()
        r._callback(b"\x01\x02" * 8, 8, None, None)
        self.assertTrue(r.postavi_pauzu(True))
        self.assertFalse(r.postavi_pauzu(True))
        r._callback(b"\x05\x06" * 8, 8, None, None)
        self.assertEqual(r.level, 0.0)
        r.postavi_pauzu(False)
        r._callback(b"\x03\x04" * 8, 8, None, None)
        r._finish()
        self.assertEqual(list(r.chunks()), [b"\x01\x02" * 8, b"\x03\x04" * 8])
        self.assertEqual(r.captured, 32)

    def test_pauza_ne_trosi_granicu_snimanja(self):
        r = audio.Recorder(max_seconds=0.3)
        r.postavi_pauzu(True)
        r._pauza_od -= 10          # kao da pauza traje 10 s
        pocetak = time.monotonic()
        threading.Timer(0.6, r._finish).start()
        list(r.chunks())
        self.assertFalse(r.hit_limit)
        self.assertGreater(time.monotonic() - pocetak, 0.5)


class LaznaAplikacija(snimanje.Snimanje):
    def __init__(self, recorder):
        self._session_lock = threading.Lock()
        self._recorder = recorder
        self._live_pauza = False
        self._live_text_dirty = False


class PrebaciPauzu(unittest.TestCase):
    def test_prebacuje_i_osvezava_okvir(self):
        r = audio.Recorder()
        app = LaznaAplikacija(r)
        app._prebaci_pauzu()
        self.assertTrue(r.pauza)
        self.assertTrue(app._live_pauza)
        self.assertTrue(app._live_text_dirty)
        app._prebaci_pauzu()
        self.assertFalse(r.pauza)
        self.assertFalse(app._live_pauza)

    def test_posle_stopa_nema_pauze(self):
        r = audio.Recorder()
        r.zaustavljen = True
        app = LaznaAplikacija(r)
        app._prebaci_pauzu()
        self.assertFalse(r.pauza)

    def test_bez_snimanja_nista(self):
        app = LaznaAplikacija(None)
        app._prebaci_pauzu()
        self.assertFalse(app._live_pauza)
