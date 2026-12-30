"""Izgovoren tekst se nikad ne gubi (12.12.2026, sesija 20 na Macu).

Prikaz je imao 346 znakova, pa je posle obnove Gemini veze pao na 8: Gemini
Transcribe Live 1 je slao samo međurezultat, a obnova ga je bacala. Ovde:
zastoj bez zatvaranja veze, obnova posle samog međurezultata, prikaz koji
samo raste, neuspelo lepljenje i rezervni prepis snimka.
"""

import queue
import tempfile
import threading
import time
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

from dictate import geministt, nastavak, rezerva
from dictate.app import DictateApp
from dictate.upis import RedUpisa

CFG = {"sample_rate": 16000, "polish_api_key": "kljuc"}
GOVOR = b"\x00\x10" * 1600          # 100 ms, vrh 0.125 (govor)


def ws(poruke_posle_prvog=(), zatvori_posle=None, cuti=False):
    """Lažna Live veza. Posle prvog zvuka pošalje `poruke_posle_prvog`;
    `zatvori_posle` komada kasnije se zatvori; `cuti` = posle toga ćuti
    zauvek, bez zatvaranja (zastoj)."""
    red = queue.Queue()

    class Ws:
        close_code = close_reason = None
        poslato = 0

        def __enter__(self_): return self_
        def __exit__(self_, *a): return False
        def set_timeout(self_, s): pass
        def set_read_poll_timeout(self_, s): pass

        def wait_readable(self_, s):
            if not red.empty():
                return True
            time.sleep(min(s, 0.01))
            return not red.empty()

        def send_json(self_, poruka):
            if "audio" not in (poruka.get("realtimeInput") or {}):
                return
            self_.poslato += 1
            if self_.poslato == 1:
                for p in poruke_posle_prvog:
                    red.put(p)
            elif not cuti and not self_.close_code:
                # Živ server javlja se dok stiže govor (prazne poruke).
                red.put({"serverContent": {}})
            if zatvori_posle and self_.poslato == zatvori_posle:
                self_.close_code = 1011
                self_.close_reason = "high demand"
                red.put(None)

        def recv_json(self_):
            if not hasattr(self_, "setup"):
                self_.setup = True
                return {"setupComplete": {}}
            try:
                return red.get(timeout=0.01)
            except queue.Empty as exc:
                raise geministt.WebSocketTimeout("tišina") from exc

    return Ws()


def medju(t):
    return {"serverContent": {"interimInputTranscription": {"text": t}}}


def final(t):
    return {"serverContent": {"inputTranscription": {"text": t}}}


class Osnova(unittest.TestCase):
    def setUp(self):
        imena = ("WebSocket", "LIVE_QUIET_SECONDS", "LIVE_IDLE_SECONDS", "LIVE_FIRST_SECONDS",
                 "LIVE_OBNOVA_PAUZA", "LIVE_ZASTOJ", "LIVE_ZASTOJ_GLAS")
        staro = {i: getattr(geministt, i) for i in imena}
        self.addCleanup(lambda: [setattr(geministt, i, v) for i, v in staro.items()])
        geministt.LIVE_QUIET_SECONDS = 0.05
        geministt.LIVE_IDLE_SECONDS = 0.1
        geministt.LIVE_FIRST_SECONDS = 0.3
        geministt.LIVE_OBNOVA_PAUZA = 0
        geministt.LIVE_ZASTOJ = 0.3
        geministt.LIVE_ZASTOJ_GLAS = 0.2

    def pokreni(self, veze, komada, pauza=0.0):
        redom = iter(veze)
        geministt.WebSocket = lambda *a, **k: next(redom)
        prikazi = []

        def komadi():
            for _ in range(komada):
                time.sleep(pauza)
                yield GOVOR

        tekst = geministt.recognize_live_stream(komadi(), CFG, on_update=prikazi.append)
        return tekst, prikazi

    def assertSamoRaste(self, prikazi):
        for staro, novo in zip(prikazi, prikazi[1:]):
            self.assertTrue(novo.startswith(staro[:max(0, len(staro) - 15)]),
                            f"prikaz se smanjio: {staro!r} -> {novo!r}")


class Zastoj(Osnova):
    def test_server_cuti_bez_zatvaranja_pa_se_veza_obnavlja(self):
        prva = ws([final("Prvi deo.")], cuti=True)
        druga = ws([final("Drugi deo.")])
        tekst, prikazi = self.pokreni([prva, druga], komada=12, pauza=0.05)
        self.assertEqual(tekst, "Prvi deo. Drugi deo.")
        self.assertGreater(druga.poslato, 0)
        self.assertSamoRaste(prikazi)

    def test_tisina_nije_zastoj(self):
        geministt.LIVE_ZASTOJ_GLAS = 100     # nema dovoljno govora
        prva = ws([final("Jedini deo.")])
        redom = iter([prva])
        geministt.WebSocket = lambda *a, **k: next(redom)
        tekst = geministt.recognize_live_stream(
            (b"\x00\x00" * 1600 for _ in range(8)), CFG, on_update=lambda t: None)
        self.assertEqual(tekst, "Jedini deo.")


class ObnovaBezGubitka(Osnova):
    def test_medjurezultat_bez_finala_ostaje_posle_obnove(self):
        # Sesija 20: 346 znakova samo kao međurezultat, pa prekid veze.
        dugo = "ovo je dugačak tekst koji je stigao samo kao međurezultat bez kraja"
        prva = ws([medju(dugo)], zatvori_posle=3)
        druga = ws([final("bez kraja a ovo je nastavak")])
        tekst, prikazi = self.pokreni([prva, druga], komada=6, pauza=0.03)
        self.assertEqual(tekst, dugo + " a ovo je nastavak")
        self.assertSamoRaste(prikazi)
        self.assertNotIn("bez kraja a ovo je nastavak", prikazi)

    def test_neuspela_obnova_nosi_sav_tekst(self):
        prva = ws([medju("tekst pre pada")], zatvori_posle=2)
        ostale = [ws([], zatvori_posle=1) for _ in range(geministt.LIVE_MAX_OBNOVA)]
        with self.assertRaises(geministt.GeminiSttError) as g:
            self.pokreni([prva, *ostale], komada=8, pauza=0.03)
        self.assertEqual(g.exception.delimicno, "tekst pre pada")


class PrikazSamoRaste(unittest.TestCase):
    def test_nova_sesija_ide_iza_starog_teksta(self):
        p = nastavak.Prikaz()
        p.dodaj("prvi deo diktata koji je dugačak više od četrdeset znakova")
        self.assertEqual(p.dodaj("drugi"), "prvi deo diktata koji je dugačak više od četrdeset znakova drugi")

    def test_ispravka_kraja_nije_nova_sesija(self):
        p = nastavak.Prikaz()
        p.dodaj("dobar dan svima")
        self.assertEqual(p.dodaj("dobar dan svim ljudima"), "dobar dan svim ljudima")

    def test_ispravka_sredine_ne_ponavlja_tekst(self):
        # 15.12.2026: LLM prepis ubaci pa izbaci tekst usred diktata; svaka
        # takva ispravka je ranije dopisivala ceo tekst ponovo (X, X+Y, ...).
        p = nastavak.Prikaz()
        x = "sto se tice walking groups dela i dalje bih zablurovao jos uvek ovu sekciju"
        p.dodaj(x)
        p.dodaj(x + " draft 1 mental outline intro acknowledge the user's request")
        p.dodaj(x + " to jest pozadinu te slike zato sto delo je previse tesko za citanje")
        kraj = p.dodaj(x.replace("zablurovao", "blurovao") + " to jest pozadinu te slike zato sto deluje previse tesko za citanje ovih slova")
        self.assertEqual(kraj.count("walking groups"), 1)
        self.assertNotIn("mental outline", kraj)
        self.assertTrue(kraj.endswith("ovih slova"))

    def test_nova_veza_sa_drugim_pocetkom_i_dalje_ide_iza(self):
        p = nastavak.Prikaz()
        p.dodaj("prvi deo diktata koji je dugačak više od četrdeset znakova")
        self.assertEqual(p.dodaj("sasvim nov pocetak posle obnove veze koji je takodje dugacak"),
                         "prvi deo diktata koji je dugačak više od četrdeset znakova "
                         "sasvim nov pocetak posle obnove veze koji je takodje dugacak")

    def test_spoj_skida_ponovljene_reci(self):
        self.assertEqual(nastavak.spoji("idem kući sutra", "Sutra ujutru"), "idem kući sutra ujutru")

    def test_ostatak_posle_kraja_prikaza(self):
        self.assertEqual(nastavak.ostatak("rekao sam da dolazim", "Rekao sam da dolazim, ali kasnije."),
                         "ali kasnije.")
        self.assertEqual(nastavak.ostatak("nešto sasvim drugo", "ceo tekst"), "ceo tekst")


class NeuspeloLepljenje(unittest.TestCase):
    def test_tekst_ide_u_clipboard_i_kad_je_cuvanje_iskljuceno(self):
        uradjeno = threading.Event()
        neuspeli = []
        red = RedUpisa(lambda t: False, lambda t: False, lambda: False,
                       lambda s, t: None, uradjeno.set,
                       clipboard=lambda t: None, neuspeh=neuspeli.append)
        red.pokreni()
        tiket = red.novi_tiket(1)
        red.predaj_deo(tiket, "deo koji nije nalepljen ", 1)
        red.predaj(tiket, "kraj ", 1)
        self.assertTrue(uradjeno.wait(1))
        time.sleep(0.05)
        self.assertEqual(neuspeli, ["deo koji nije nalepljen ", "kraj "])
        self.assertIn("kraj", red.istorija()[0])

    def test_app_stavlja_tekst_u_clipboard_i_javlja(self):
        app = DictateApp.__new__(DictateApp)
        app._session_lock = threading.Lock()
        app._recorder = None
        app._starting = 0
        app.state = Mock()
        with patch("dictate.snimanje.insert.set_clipboard") as clip:
            app._lepljenje_nije_uspelo("tekst")
        clip.assert_called_once_with("tekst")
        self.assertIn("clipboard", app.state.set.call_args.kwargs["message"])


class RezervniPrepis(unittest.TestCase):
    def test_dopuna_iz_snimka_ide_u_clipboard_i_istoriju(self):
        folder = Path(tempfile.mkdtemp())
        snimak = rezerva.Snimak.novi(16000, folder)
        snimak.upisi(GOVOR * 10)
        snimak.zatvori()
        app = DictateApp.__new__(DictateApp)
        app._session_lock = threading.Lock()
        app._recorder = None
        app._starting = 0
        app.state = Mock()
        app.upis = Mock()
        app.cfg = {"sample_rate": 16000, "transcription_provider": "gemini_live",
                   "lowercase": True, "abbreviations": False}
        app._prepisi_drugim_putem = Mock(return_value="rekao sam da dolazim ali kasnije")
        rec = SimpleNamespace(session=3)
        with patch("dictate.snimanje.insert.set_clipboard") as clip:
            app._rezervni_prepis(rec, snimak, "rekao sam da dolazim")
        clip.assert_called_once_with("ali kasnije")
        app.upis.zapamti.assert_called_once_with("rekao sam da dolazim ali kasnije", sesija=3)
        self.assertFalse(snimak.putanja.exists())

    def test_neuspeo_rezervni_prepis_cuva_snimak(self):
        folder = Path(tempfile.mkdtemp())
        snimak = rezerva.Snimak.novi(16000, folder)
        snimak.upisi(GOVOR * 10)
        snimak.zatvori()
        app = DictateApp.__new__(DictateApp)
        app._session_lock = threading.Lock()
        app._recorder = None
        app._starting = 0
        app.state = Mock()
        app.cfg = {"sample_rate": 16000}
        app._prepisi_drugim_putem = Mock(side_effect=RuntimeError("nema mreže"))
        with patch("dictate.snimanje.traceback.print_exc"):
            app._rezervni_prepis(SimpleNamespace(session=4), snimak, "tekst")
        self.assertTrue(snimak.putanja.exists())
        self.assertIn("recording saved", app.state.set.call_args.kwargs["message"])


if __name__ == "__main__":
    unittest.main()
