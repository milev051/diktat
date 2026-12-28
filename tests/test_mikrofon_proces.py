"""1.112: `Pa_StopStream` koji se nikad ne vrati ne sme da zaustavi Diktat.

Klasa `Zaglavljen` radi i nad kodom pre 1.112 (tamo lazni `sounddevice` ide u
isti proces) i na njemu pada; tako je potvrdjeno da hvata prijavljen kvar.
"""

import sys
import threading
import time
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).parent))
import lazni_zvuk  # noqa: E402

from dictate import audio, snimanje  # noqa: E402
from dictate.app import DictateApp, State  # noqa: E402

try:
    from dictate import mikrofon
except ImportError:                       # kod pre 1.112
    mikrofon = None

LAZNI = str(Path(__file__).with_name("lazni_zvuk.py"))


def sacekaj(uslov, rok=5.0):
    kraj = time.monotonic() + rok
    while time.monotonic() < kraj:
        if uslov():
            return True
        time.sleep(0.01)
    return bool(uslov())


class _Upis:
    def __init__(self):
        self.istorija, self.polje, self.predato = [], [], []
        self.tiket = 0

    def zapamti(self, tekst, sesija=None):
        self.istorija.append((sesija, tekst))
        return True

    def novi_tiket(self, _sesija):
        self.tiket += 1
        return self.tiket

    def predaj_deo(self, _tiket, tekst, _sesija):
        self.polje.append(tekst)

    def predaj(self, _tiket, tekst, sesija):
        self.predato.append(sesija)
        if tekst:
            self.polje.append(tekst)

    def na_cekanju(self):
        return 0


class _Tisina:
    def pocni(self, _cfg):
        pass

    def vrati(self):
        pass


def aplikacija():
    app = DictateApp.__new__(DictateApp)
    app.cfg = {"tail_seconds": 0.05, "sample_rate": 16000, "rezervni_snimak": False,
               "transcription_provider": "gemini_live"}
    app.state = State()
    app._session_lock = threading.Lock()
    app._recorder = None
    app._starting = 0
    app._stop_requested = False
    app._session_seq = 0
    app._debug_sessions = {}
    app.tisina, app.upis = _Tisina(), _Upis()
    app.ceka_obradu = type("C", (), {"radi": lambda self: False})()
    app._add_recorded_seconds = lambda s: None

    def prepisi(rec):
        for _ in app._tracked(rec):
            rec.live_text = f"tekst {rec.session}"
        return rec.live_text
    app._transcribe = prepisi
    return app


class _Osnova(unittest.TestCase):
    def nacini(self, *nacini):
        """Zadaj kvar redom po pomocnom procesu; poslednji se ponavlja."""
        red = list(nacini)
        self.pokrenuti = []

        def komanda():
            return [sys.executable, LAZNI, red.pop(0) if len(red) > 1 else red[0]]

        if mikrofon is None:
            zakrpe = [patch.object(audio, "sd", lazni_zvuk.napravi(nacini))]
        else:
            pravi = mikrofon.Veza

            def veza():
                v = pravi()
                self.pokrenuti.append(v)
                return v
            mikrofon.ugasi_spreman()
            zakrpe = [patch.object(mikrofon, "komanda", komanda),
                      patch.object(mikrofon, "Veza", veza),
                      patch.object(mikrofon, "ROK_GASENJA", 0.5)]
        zakrpe.append(patch.object(snimanje, "STOP_ROK", 0.8))
        for z in zakrpe:
            z.start()
        self.addCleanup(self.pocisti, zakrpe)

    def pocisti(self, zakrpe):
        if mikrofon is not None:
            sacekaj(lambda: not any(t.name == "diktat-mikrofon-gasenje"
                                    for t in threading.enumerate()))
            mikrofon.ugasi_spreman()
            for v in self.pokrenuti:
                if v.ziv:
                    v.proces.kill()
                v.proces.wait(2)
                for tok in (v.proces.stdin, v.proces.stdout):
                    try:
                        tok.close()
                    except OSError:
                        pass
        for z in zakrpe:
            z.stop()

    def start(self, app, rok=6.0):
        """Start u svojoj niti: nad starim kodom ume da ostane da visi."""
        ishod = []
        threading.Thread(target=lambda: ishod.append(app._on_start()), daemon=True).start()
        self.assertTrue(sacekaj(lambda: ishod, rok), "start se nije vratio")
        return ishod[0]


class Zaglavljen(_Osnova):
    def test_stop_zavrsava_sesiju_cuva_tekst_i_sledeci_start_radi(self):
        self.nacini("visi_stop")
        app = aplikacija()
        for sesija in (1, 2, 3):
            self.assertIs(self.start(app), True)
            self.assertTrue(sacekaj(lambda: app._recorder.live_text))
            t = time.monotonic()
            app._on_stop()
            self.assertTrue(sacekaj(lambda: sesija in app.upis.predato, 3),
                            f"sesija {sesija} se nije zavrsila")
            self.assertLess(time.monotonic() - t, 0.6)      # pre osiguraca
            self.assertIsNone(app._recorder)
            self.assertIn((sesija, f"tekst {sesija}"), app.upis.istorija)
            self.assertIn(f"tekst {sesija} ", app.upis.polje)

    def test_stop_tokom_pauze(self):
        self.nacini("visi_stop")
        app = aplikacija()
        self.assertIs(self.start(app), True)
        self.assertTrue(sacekaj(lambda: app._recorder.live_text))
        app._prebaci_pauzu()
        self.assertTrue(app._recorder.pauza)
        app._on_stop()
        self.assertTrue(sacekaj(lambda: 1 in app.upis.predato, 3), "sesija visi")
        self.assertIn((1, "tekst 1"), app.upis.istorija)
        self.assertIs(self.start(app), True)
        self.assertFalse(app._recorder.pauza)
        app._on_stop()
        self.assertTrue(sacekaj(lambda: 2 in app.upis.predato, 3))


@unittest.skipIf(mikrofon is None, "kod pre 1.112")
class Proces(_Osnova):
    def test_zapeo_proces_je_stvarno_ugasen(self):
        self.nacini("visi_stop")
        r = audio.Recorder()
        r.start()
        veza = r._veza
        t = time.monotonic()
        r.close()
        self.assertLess(time.monotonic() - t, 0.1)
        self.assertTrue(sacekaj(lambda: not veza.ziv, 3))
        self.assertEqual(veza.proces.returncode, -9)

    def test_uredan_proces_izlazi_sam(self):
        self.nacini("ok")
        r = audio.Recorder()
        r.start()
        veza = r._veza
        self.assertGreater(r.captured, 0)
        r.close()
        self.assertTrue(sacekaj(lambda: not veza.ziv, 3))
        self.assertEqual(veza.proces.returncode, 0)

    def test_sledeci_proces_se_zagreje_i_iskoristi(self):
        self.nacini("ok")
        r = audio.Recorder()
        r.start()
        r.close()
        self.assertTrue(sacekaj(lambda: mikrofon._spreman is not None))
        spreman = mikrofon._spreman
        drugi = audio.Recorder()
        drugi.start()
        self.assertIs(drugi._veza, spreman)
        drugi.close()

    def test_otvaranje_koje_visi_se_ponavlja_u_novom_procesu(self):
        self.nacini("visi_open", "ok")
        with patch.object(audio, "OTVORI_ROK", 0.5):
            r = audio.Recorder()
            r.start()
        self.assertGreater(r.captured, 0)
        self.assertFalse(r.pukao)
        r.close()
        self.assertTrue(sacekaj(lambda: not self.pokrenuti[0].ziv, 3))

    def test_mikrofon_bez_zvuka_se_ponovo_otvara(self):
        self.nacini("nema_zvuka", "ok")
        with patch.object(audio, "START_ROK", 0.2):
            r = audio.Recorder()
            r.start()
        self.assertGreater(r.captured, 0)
        r.close()

    def test_greska_uredjaja_stize_do_poruke(self):
        self.nacini("greska")
        r = audio.Recorder()
        with self.assertRaisesRegex(RuntimeError, "lazna greska uredjaja"):
            r.start()
        self.assertIsNone(r._veza)

    def test_kraj_ulaza_gasi_proces_i_kad_zvuk_visi(self):
        # Diktat je ubijen: ne sme da ostane proces sa otvorenim mikrofonom.
        self.nacini("visi_stop")
        r = audio.Recorder()
        r.start()
        veza = r._veza
        r._stop.set()
        veza._stani()
        time.sleep(0.2)
        self.assertTrue(veza.ziv)
        veza.proces.stdin.close()
        self.assertTrue(sacekaj(lambda: not veza.ziv, 2))
        self.assertEqual(veza.proces.returncode, 0)

    def test_pad_procesa_usred_diktata_cuva_tekst(self):
        self.nacini("padne", "ok")
        app = aplikacija()
        self.assertIs(self.start(app), True)
        self.assertTrue(sacekaj(lambda: 1 in app.upis.predato, 3))
        self.assertIn("tekst 1 ", app.upis.polje)
        self.assertEqual(app.state.phase, "error")
        self.assertIsNone(app._recorder)
        self.assertIs(self.start(app), True)
        app._on_stop()
        self.assertTrue(sacekaj(lambda: 2 in app.upis.predato, 3))


@unittest.skipIf(mikrofon is None, "kod pre 1.112")
class BrziPritisci(_Osnova):
    def pokreni(self, app):
        ishod = []
        nit = threading.Thread(target=lambda: ishod.append(app._on_start()), daemon=True)
        nit.start()
        self.assertTrue(sacekaj(lambda: app._starting and self.pokrenuti))
        return nit, ishod

    def test_stop_i_otkaz_dok_se_mikrofon_otvara(self):
        for radnja in ("_on_stop", "_on_cancel"):
            with self.subTest(radnja):
                self.nacini("visi_open", "ok")
                app = aplikacija()
                nit, ishod = self.pokreni(app)
                t = time.monotonic()
                getattr(app, radnja)()
                nit.join(2)
                self.assertLess(time.monotonic() - t, 0.5)
                self.assertEqual(ishod, [None])
                self.assertIsNone(app._recorder)
                self.assertFalse(app._stop_requested)
                self.assertEqual(app.upis.predato, [])
                self.assertIs(self.start(app), True)
                app._on_stop()
                self.assertTrue(sacekaj(lambda: 1 in app.upis.predato, 3))

    def test_start_stop_start_dok_se_mikrofon_otvara(self):
        self.nacini("visi_open", "ok")
        app = aplikacija()
        nit, ishod = self.pokreni(app)
        app._on_stop()
        self.assertIs(self.start(app), True)
        nit.join(2)
        self.assertEqual(ishod, [None])
        self.assertEqual(app._recorder.session, 1)
        app._on_stop()
        self.assertTrue(sacekaj(lambda: 1 in app.upis.predato, 3))

    def test_otkaz_novog_starta_ne_brise_prethodni_diktat(self):
        self.nacini("ok")
        app = aplikacija()
        app.cfg["tail_seconds"] = 0.4
        self.start(app)
        self.assertTrue(sacekaj(lambda: app._recorder.live_text))
        prvi = app._recorder
        app._on_stop()
        nit, ishod = self.pokreni(app)
        app._on_cancel("meni")
        nit.join(3)
        self.assertEqual(ishod, [None])
        self.assertFalse(prvi.cancelled)
        self.assertIn("tekst 1 ", app.upis.polje)

    def test_niz_brzih_diktata(self):
        self.nacini("ok", "visi_stop", "ok", "visi_stop")
        app = aplikacija()
        for sesija in range(1, 7):
            self.assertIs(self.start(app), True)
            app._on_stop()
        self.assertTrue(sacekaj(lambda: app.upis.predato == list(range(1, 7)), 4),
                        app.upis.predato)
        self.assertIsNone(app._recorder)
        self.assertTrue(sacekaj(lambda: sum(v.ziv for v in self.pokrenuti) <= 1, 4))


if __name__ == "__main__":
    unittest.main()
