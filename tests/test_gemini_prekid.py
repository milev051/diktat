"""Gemini Live veza pukne usred diktata: tekst ostaje, veza se obnavlja.

12.12.2026, sesija 32 na Macu: server je posle 9 s zatvorio vezu porukom
„This model is currently experiencing high demand". Prepoznat tekst je otišao
samo u istoriju, okvir je nestao i u polju nije bilo ničega.
"""

import queue
import threading
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

from dictate import geministt
from dictate.app import DictateApp

CFG = {"sample_rate": 16000, "polish_api_key": "kljuc"}
KOMAD = b"\x01\x02" * 1600          # 100 ms


def lazni_ws(final, zatvori_posle=None, odbij=False, kod=1011,
             razlog="This model is currently experiencing high demand."):
    """Veza koja posle prvog zvuka vrati `final`, a posle `zatvori_posle`
    poslatih komada se zatvori kao server pod opterećenjem."""
    poruke = queue.Queue()

    class Ws:
        close_code = close_reason = None
        poslato = 0

        def __enter__(self_): return self_
        def __exit__(self_, *a): return False
        def set_timeout(self_, s): pass
        def set_read_poll_timeout(self_, s): pass
        def wait_readable(self_, s): return not poruke.empty()

        def send_json(self_, poruka):
            if "audio" not in (poruka.get("realtimeInput") or {}):
                return
            self_.poslato += 1
            if self_.poslato == 1 and final:
                poruke.put({"serverContent": {"inputTranscription": {"text": final}}})
            if zatvori_posle and self_.poslato == zatvori_posle:
                self_.close_code = kod
                self_.close_reason = razlog
                poruke.put(None)

        def recv_json(self_):
            if not hasattr(self_, "setup"):
                self_.setup = True
                if odbij:
                    self_.close_code = 1011
                    self_.close_reason = "high demand"
                    return None
                return {"setupComplete": {}}
            try:
                return poruke.get(timeout=0.01)
            except queue.Empty as exc:
                raise geministt.WebSocketTimeout("tišina") from exc

    return Ws()


class ObnovaVeze(unittest.TestCase):
    def setUp(self):
        stari = (geministt.WebSocket, geministt.LIVE_QUIET_SECONDS,
                 geministt.LIVE_OBNOVA_PAUZA, geministt.LIVE_FIRST_SECONDS)
        geministt.LIVE_QUIET_SECONDS = 0.05
        geministt.LIVE_FIRST_SECONDS = 0.3
        geministt.LIVE_OBNOVA_PAUZA = 0

        def vrati():
            (geministt.WebSocket, geministt.LIVE_QUIET_SECONDS,
             geministt.LIVE_OBNOVA_PAUZA, geministt.LIVE_FIRST_SECONDS) = stari
        self.addCleanup(vrati)

    def pokreni(self, veze, komada=6, cekaj_prvi=True):
        redom = iter(veze)
        geministt.WebSocket = lambda *a, **k: next(redom)
        prikazi = []
        prvi = threading.Event()

        def on_update(t):
            prikazi.append(t)
            prvi.set()

        def komadi():
            yield KOMAD
            if cekaj_prvi:
                self.assertTrue(prvi.wait(1))
            for _ in range(komada - 1):
                yield KOMAD

        return prikazi, (lambda: geministt.recognize_live_stream(
            komadi(), CFG, on_update=on_update))

    def test_prekid_usred_diktata_cuva_tekst_i_nastavlja_novom_vezom(self):
        prva = lazni_ws("Prvi deo.", zatvori_posle=2)
        druga = lazni_ws("Drugi deo.")
        prikazi, posao = self.pokreni([prva, druga])
        self.assertEqual(posao(), "Prvi deo. Drugi deo.")
        # Okvir posle obnove pokazuje i stari tekst, ne počinje od nule.
        self.assertIn("Prvi deo. Drugi deo.", prikazi)
        self.assertNotIn("Drugi deo.", prikazi)
        # Zvuk koji pala veza nije primila ide u novu vezu.
        self.assertGreaterEqual(druga.poslato, 3)

    def test_prekid_posle_poslednjeg_komada_ponovo_salje_nepotvrdjen_zvuk(self):
        # Mikrofon je već stao kad čitač vidi prekid: obnova i dalje ima šta
        # da pošalje, jer server nije potvrdio zvuk posle „Prvi deo.".
        prva = lazni_ws("Prvi deo.", zatvori_posle=3)
        druga = lazni_ws("Drugi deo.")
        _, posao = self.pokreni([prva, druga], komada=3)
        self.assertEqual(posao(), "Prvi deo. Drugi deo.")
        self.assertGreaterEqual(druga.poslato, 2)

    def test_server_koji_stalno_odbija_daje_gresku_sa_tekstom(self):
        veze = [lazni_ws("Prvi deo.", zatvori_posle=2)] + [
            lazni_ws("", odbij=True) for _ in range(geministt.LIVE_MAX_OBNOVA)]
        _, posao = self.pokreni(veze)
        with self.assertRaises(geministt.GeminiSttError) as greska:
            posao()
        self.assertEqual(greska.exception.delimicno, "Prvi deo.")
        self.assertIn("high demand", str(greska.exception))

    def test_trajna_greska_se_ne_obnavlja(self):
        prva = lazni_ws("Prvi deo.", zatvori_posle=2, kod=1007,
                        razlog="API key not valid")
        _, posao = self.pokreni([prva])     # druga veza bi bacila StopIteration
        with self.assertRaises(geministt.GeminiSttError) as greska:
            posao()
        self.assertFalse(greska.exception.retryable)
        self.assertEqual(greska.exception.delimicno, "Prvi deo.")


class GreskaPreStopa(unittest.TestCase):
    def app(self, live_text):
        app = DictateApp.__new__(DictateApp)
        app.upis = Mock()
        app.upis.zapamti.return_value = True
        app.cfg = {"sample_rate": 16000, "transcription_provider": "gemini_live"}
        app._recorder = None
        app._release_recorder = Mock()
        app._add_recorded_seconds = Mock()
        app._settle_phase = Mock()
        app._zapamti_problem = Mock()
        app.state = Mock()
        rec = SimpleNamespace(session=7, ticket=5, captured=32000, cancelled=False,
                              zaustavljen=False, snimak=None, live_text=live_text,
                              _release_lock=threading.Lock())
        app._transcribe = Mock(side_effect=geministt.GeminiSttError(
            "Gemini Transcribe Live: high demand", True, delimicno=live_text))
        return app, rec

    def test_prikazan_tekst_ide_u_polje_i_greska_se_javlja(self):
        app, rec = self.app("prepoznat tekst pre prekida")
        with patch("dictate.snimanje.traceback.print_exc"):
            app._run_session(rec)
        app.upis.predaj_deo.assert_called_once_with(5, "prepoznat tekst pre prekida ", 7)
        faza = app.state.set.call_args.kwargs
        self.assertEqual(faza["phase"], "error")
        self.assertIn("was inserted", faza["message"])

    def test_bez_teksta_samo_greska(self):
        app, rec = self.app("")
        with patch("dictate.snimanje.traceback.print_exc"):
            app._run_session(rec)
        app.upis.predaj_deo.assert_not_called()
        self.assertEqual(app.state.set.call_args.kwargs["phase"], "error")


if __name__ == "__main__":
    unittest.main()
