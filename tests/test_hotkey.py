"""Prekidač za diktat: izabrani modifikator i taster `§`."""

import unittest
from unittest import mock

from pynput import keyboard

from dictate import hotkey

class TasterSekcije(unittest.TestCase):
    """`§` kao drugi prekidač: prepoznaje se po `vk`, guta se samo bez modifikatora."""

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.35}
        cfg.update(kw)
        return hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: None, on_cancel=lambda *a: None
        )

    def test_prepoznaje_se_po_vk(self):
        self.assertTrue(hotkey.is_section_key(keyboard.KeyCode.from_vk(hotkey.SECTION_VK)))
        self.assertFalse(hotkey.is_section_key(keyboard.KeyCode.from_char("a")))

    def test_pokrece_snimanje(self):
        sluzba = self._listener()
        sluzba._on_press(keyboard.KeyCode.from_vk(hotkey.SECTION_VK))
        self.assertTrue(sluzba._active)

    def test_uz_modifikator_nije_prekidac(self):
        # Shift+§ daje „±"; taj znak korisnik i dalje sme da otkuca.
        sluzba = self._listener()
        sluzba._on_press(keyboard.Key.shift)
        sluzba._on_press(keyboard.KeyCode.from_vk(hotkey.SECTION_VK))
        self.assertFalse(sluzba._active)

    def test_iskljucen_prekidac_ne_reaguje(self):
        sluzba = self._listener(hotkey_section=False)
        sluzba._on_press(keyboard.KeyCode.from_vk(hotkey.SECTION_VK))
        self.assertFalse(sluzba._active)

    def test_izabrani_modifikator_i_dalje_radi(self):
        sluzba = self._listener(hotkey_section=False)
        sluzba._on_press(keyboard.Key.alt_r)
        self.assertTrue(sluzba._active)


class TasterGrave(unittest.TestCase):
    """`` ` `` kao treci prekidac: podrazumevano iskljucen, nezavisan od `§`."""

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.35}
        cfg.update(kw)
        return hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: None, on_cancel=lambda *a: None
        )

    def _grave(self):
        return keyboard.KeyCode.from_vk(hotkey.GRAVE_VK)

    def test_podrazumevano_ne_reaguje(self):
        sluzba = self._listener()
        sluzba._on_press(self._grave())
        self.assertFalse(sluzba._active)

    def test_ukljucen_pokrece_i_zaustavlja(self):
        sluzba = self._listener(hotkey_grave=True, hotkey_section=False)
        sluzba._on_press(self._grave())
        self.assertTrue(sluzba._active)
        sluzba._on_release(self._grave())
        sluzba._on_press(self._grave())
        self.assertFalse(sluzba._active)

    def test_uz_shift_nije_prekidac(self):
        # Shift+` daje „~"; taj znak korisnik i dalje sme da otkuca.
        sluzba = self._listener(hotkey_grave=True)
        sluzba._on_press(keyboard.Key.shift)
        sluzba._on_press(self._grave())
        self.assertFalse(sluzba._active)

    def test_guta_se_samo_izabrano(self):
        self.assertEqual(self._listener().znak_tasteri(), {hotkey.SECTION_VK})
        self.assertEqual(
            self._listener(hotkey_grave=True, hotkey_section=False).znak_tasteri(),
            {hotkey.GRAVE_VK},
        )
        self.assertEqual(self._listener(hotkey_section=False).znak_tasteri(), set())


class NoviPritisakUTokuRepa(unittest.TestCase):
    """Stop, pa odmah nov diktat dok rep prethodnog jos traje.

    Oslobadjanje prethodnog snimanja zove `reset`. Ranije je brisalo i nov
    pritisak, pa sledeci nije mogao da zaustavi snimanje do granice od 120s.
    """

    def _listener(self):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.35}
        return hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: None, on_cancel=lambda *a: None
        )

    def test_nov_pritisak_prezivi_oslobadjanje_starog(self):
        sluzba = self._listener()
        sluzba._on_press(keyboard.Key.alt_r)        # START prvog diktata
        pokrenuto_prvo = sluzba._pressed_at + 0.01  # mikrofon se otvori posle pritiska
        sluzba._on_press(keyboard.Key.alt_r)        # STOP, rep traje
        sluzba._pressed_at = pokrenuto_prvo + 0.3
        sluzba._active = True                       # START drugog, u toku repa
        sluzba.reset(pokrenuto=pokrenuto_prvo)      # prvi se tek sad oslobadja
        self.assertTrue(sluzba._active)
        sluzba._on_press(keyboard.Key.alt_r)        # mora da bude STOP
        self.assertFalse(sluzba._active)

    def test_granica_i_dalje_vraca_u_mirovanje(self):
        sluzba = self._listener()
        sluzba._on_press(keyboard.Key.alt_r)
        sluzba.reset(pokrenuto=sluzba._pressed_at + 0.01)
        self.assertFalse(sluzba._active)

    def test_bez_trenutka_uvek_vraca(self):
        # Zaustavljanje misem nema snimanje sa kojim bi se poredilo.
        sluzba = self._listener()
        sluzba._on_press(keyboard.Key.alt_r)
        sluzba.reset()
        self.assertFalse(sluzba._active)


if __name__ == "__main__":
    unittest.main()


class DugmeMisa(unittest.TestCase):
    """Snimljeno dugme miša radi kao prekidač i guta se; ostala dugmad prolaze."""

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.0}
        cfg.update(kw)
        self.dogadjaji = []
        return hotkey.HotkeyListener(
            cfg, on_start=lambda: self.dogadjaji.append("start"),
            on_stop=lambda: self.dogadjaji.append("stop"),
            on_cancel=lambda *a: self.dogadjaji.append("cancel"),
        )

    def _pritisni(self, sluzba, broj, tip):
        stari = hotkey.CGEventGetIntegerValueField
        hotkey.CGEventGetIntegerValueField = lambda _e, _f: broj
        try:
            return sluzba._mis_dogadjaj(None, tip, "dogadjaj", None)
        finally:
            hotkey.CGEventGetIntegerValueField = stari

    def test_nevazeci_broj_je_iskljuceno(self):
        self.assertIsNone(self._listener(mouse_button=0).mouse_button)
        self.assertIsNone(self._listener(mouse_button="3").mouse_button)
        self.assertEqual(self._listener(mouse_button=3).mouse_button, 3)

    def test_snimanje_pamti_i_guta_dugme(self):
        sluzba = self._listener()
        sluzba._pokreni_mis = lambda: None
        snimljeno = []
        sluzba.snimi_dugme(lambda *a: snimljeno.append(a))
        self.assertIsNone(self._pritisni(sluzba, 3, hotkey.kCGEventOtherMouseDown))
        self.assertIsNone(self._pritisni(sluzba, 3, hotkey.kCGEventOtherMouseUp))
        self.assertEqual(sluzba.mouse_button, 3)
        self.assertFalse(sluzba._active)   # snimanje ne pokreće diktat

    def test_izabrano_dugme_je_prekidac(self):
        sluzba = self._listener(mouse_button=2)
        self.assertIsNone(self._pritisni(sluzba, 2, hotkey.kCGEventOtherMouseDown))
        self.assertTrue(sluzba._active)
        self._pritisni(sluzba, 2, hotkey.kCGEventOtherMouseUp)
        self.assertTrue(sluzba._active)    # prekidač: puštanje ne zaustavlja
        self._pritisni(sluzba, 2, hotkey.kCGEventOtherMouseDown)
        self.assertFalse(sluzba._active)

    def test_drzi_taster_zaustavlja_na_pustanje(self):
        sluzba = self._listener(mouse_button=3, mode="hold")
        self._pritisni(sluzba, 3, hotkey.kCGEventOtherMouseDown)
        self.assertTrue(sluzba._active)
        self._pritisni(sluzba, 3, hotkey.kCGEventOtherMouseUp)
        self.assertFalse(sluzba._active)

    def test_drugo_dugme_prolazi(self):
        sluzba = self._listener(mouse_button=3)
        self.assertEqual(self._pritisni(sluzba, 2, hotkey.kCGEventOtherMouseDown), "dogadjaj")
        self.assertFalse(sluzba._active)


class Raspored(unittest.TestCase):
    """pynput posle prvog pokretanja ne sme sam da čita raspored tastature."""

    def test_raspored_je_zapamcen(self):
        from pynput.keyboard import _darwin as keyboard_darwin
        hotkey._zakucaj_raspored()
        self.assertTrue(getattr(keyboard_darwin, "_diktat_raspored", False))
        with keyboard_darwin.keycode_context() as raspored:
            self.assertEqual(len(raspored), 2)

    def test_iskljuci_dugme_ne_guta_vise(self):
        sluzba = hotkey.HotkeyListener(
            {"hotkey": "alt_r", "mouse_button": 3},
            on_start=lambda: True, on_stop=lambda: None, on_cancel=lambda *a: None,
        )
        sluzba.iskljuci_dugme()
        self.assertIsNone(sluzba.mouse_button)


class SnimljenTaster(unittest.TestCase):
    """Logi Options+ bočno dugme šalje kao taster (F18); snima se i on."""

    F18 = keyboard.KeyCode.from_vk(79)

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.0}
        cfg.update(kw)
        return hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: None, on_cancel=lambda *a: None
        )

    def test_snimanje_pamti_f18(self):
        sluzba = self._listener(mouse_button=2)
        sluzba._pokreni_mis = lambda: None
        sluzba.snimi_dugme(lambda *a: None)
        sluzba._on_press(self.F18)
        sluzba._on_release(self.F18)
        self.assertEqual(sluzba.taster_vk, 79)
        self.assertIsNone(sluzba.mouse_button)
        self.assertFalse(sluzba._active)   # snimanje ne pokreće diktat

    def test_esc_otkazuje(self):
        sluzba = self._listener()
        sluzba._pokreni_mis = lambda: None
        sluzba.snimi_dugme(lambda *a: None)
        sluzba._on_press(keyboard.KeyCode.from_vk(hotkey.ESCAPE_VK))
        self.assertIsNone(sluzba.taster_vk)
        self.assertIsNone(sluzba._ucenje)

    def test_modifikator_se_ne_snima(self):
        sluzba = self._listener()
        sluzba._pokreni_mis = lambda: None
        sluzba.snimi_dugme(lambda *a: None)
        sluzba._on_press(keyboard.Key.shift)
        self.assertIsNotNone(sluzba._ucenje)

    def test_snimljen_taster_je_prekidac_bez_auto_repeat(self):
        sluzba = self._listener(mouse_key_vk=79)
        sluzba._on_press(self.F18)
        sluzba._on_press(self.F18)         # auto-repeat ne gasi
        self.assertTrue(sluzba._active)
        sluzba._on_release(self.F18)
        sluzba._on_press(self.F18)
        self.assertFalse(sluzba._active)

    def test_naziv(self):
        self.assertEqual(hotkey.naziv_prekidaca({"mouse_key_vk": 79}), "taster F18")
        self.assertEqual(hotkey.naziv_prekidaca({"mouse_button": 2}), "srednje dugme miša")


class LogiSwipe(unittest.TestCase):
    """Logi Back/Forward stižu kao swipe; snimaju se i rade kao prekidač."""

    def setUp(self):
        self.dogadjaji = []
        self.poslato = []
        self._stari = (hotkey.HotkeyListener.logi_swipe, hotkey.CGEventCreateCopy,
                       hotkey.CGEventTapPostEvent)
        hotkey.HotkeyListener.logi_swipe = staticmethod(lambda e: e)
        hotkey.CGEventCreateCopy = lambda e: ("kopija", e)
        hotkey.CGEventTapPostEvent = lambda _p, e: self.poslato.append(e)

    def tearDown(self):
        (logi, hotkey.CGEventCreateCopy, hotkey.CGEventTapPostEvent) = self._stari
        hotkey.HotkeyListener.logi_swipe = logi

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "hold", "min_seconds": 0.0}
        cfg.update(kw)
        sluzba = hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: self.dogadjaji.append("stop"),
            on_cancel=lambda *a: None,
        )
        sluzba._start = lambda: self.dogadjaji.append("start")
        sluzba._pokreni_mis = lambda: None
        return sluzba

    def _swipe(self, sluzba, smer):
        pocetak = sluzba._swipe_dogadjaj(None, (hotkey.NSEventPhaseBegan, None))
        kraj = sluzba._swipe_dogadjaj(None, (8, smer))
        return pocetak, kraj

    def test_snimanje_pamti_smer(self):
        sluzba = self._listener()
        sluzba.snimi_dugme(lambda *a: None)
        self.assertEqual(self._swipe(sluzba, "back"), (None, None))
        self.assertEqual(sluzba.swipe, "back")
        self.assertEqual(self.poslato, [])

    def test_snimljen_smer_je_prekidac_i_u_rezimu_drzi(self):
        sluzba = self._listener(mouse_swipe="forward")
        self._swipe(sluzba, "forward")
        self.assertTrue(sluzba._active)
        self._swipe(sluzba, "forward")
        self.assertFalse(sluzba._active)

    def test_drugi_smer_prolazi_sa_pocetkom(self):
        sluzba = self._listener(mouse_swipe="forward")
        pocetak, kraj = self._swipe(sluzba, "back")
        self.assertIsNone(pocetak)                 # zadržan dok se ne zna smer
        self.assertEqual(kraj, (8, "back"))
        self.assertEqual(len(self.poslato), 1)     # pa poslat dalje
        self.assertFalse(sluzba._active)

    def test_bez_podesavanja_ne_dira_nista(self):
        sluzba = self._listener()
        pocetak = (hotkey.NSEventPhaseBegan, None)
        self.assertEqual(sluzba._swipe_dogadjaj(None, pocetak), pocetak)

    def test_naziv(self):
        self.assertEqual(hotkey.naziv_prekidaca({"mouse_swipe": "back"}), "bočno dugme Back")


class DugiPritisak(unittest.TestCase):
    """Drzanje prekidaca 0,5 s otkazuje upravo pokrenut diktat i otvara meni."""

    def _listener(self, **kw):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.35}
        cfg.update(kw)
        self.dogadjaji = []
        sluzba = hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: self.dogadjaji.append("stop"),
            on_cancel=lambda *a: self.dogadjaji.append(("cancel",) + a),
            on_menu=lambda: self.dogadjaji.append("meni"),
        )
        # Tajmer se ne pokrece; test sam zove `_dugi_pritisak` kao da je istekao.
        sluzba._fire = lambda fn, *a: fn(*a)
        sluzba._start = lambda: None
        hotkey.threading.Timer = _LazniTajmer
        return sluzba

    def tearDown(self):
        hotkey.threading.Timer = _PRAVI_TAJMER

    def test_drzanje_otvara_meni(self):
        s = self._listener()
        s._on_press(keyboard.Key.alt_r)
        self.assertTrue(s._active)
        s._dugi_pritisak(s._dugi_br)
        self.assertFalse(s._active)
        self.assertEqual(self.dogadjaji, [("cancel", "meni"), "meni"])
        s._on_release(keyboard.Key.alt_r)
        self.assertEqual(self.dogadjaji, [("cancel", "meni"), "meni"])

    def test_kratak_pritisak_radi_kao_pre(self):
        s = self._listener()
        s._on_press(keyboard.Key.alt_r)
        s._on_release(keyboard.Key.alt_r)
        s._dugi_pritisak(s._dugi_br)          # tajmer istekne posle pustanja
        self.assertTrue(s._active)
        self.assertEqual(self.dogadjaji, [])
        s._on_press(keyboard.Key.alt_r)
        self.assertFalse(s._active)
        self.assertEqual(self.dogadjaji, ["stop"])

    def test_auto_repeat_nije_nov_pritisak(self):
        s = self._listener(hotkey_section=True)
        sek = keyboard.KeyCode.from_vk(hotkey.SECTION_VK)
        s._on_press(sek)
        s._on_press(sek)
        s._on_press(sek)
        self.assertTrue(s._active)

    def test_precica_nije_dugi_pritisak(self):
        s = self._listener()
        s._on_press(keyboard.Key.alt_r)
        s._on_press(keyboard.KeyCode.from_char("a"))
        s._dugi_pritisak(s._dugi_br)
        self.assertTrue(s._active)
        self.assertNotIn("meni", self.dogadjaji)


class StopTasterom(unittest.TestCase):
    """1.114: dok snima, svaki pritisak je Stop, ma koliko trajao."""

    def _listener(self, **cfg):
        cfg = {"hotkey": "alt_r", "mode": "toggle", "min_seconds": 0.35, **cfg}
        self.dogadjaji = []
        s = hotkey.HotkeyListener(
            cfg, on_start=lambda: True, on_stop=lambda: self.dogadjaji.append("stop"),
            on_cancel=lambda *a: self.dogadjaji.append(("cancel",) + a),
            on_menu=lambda: self.dogadjaji.append("meni"),
        )
        s._fire = lambda fn, *a: fn(*a)
        s._start = lambda: self.dogadjaji.append("start")
        # Tajmeri se pamte, a test ih okida sam: bez cekanja i zavisnosti od
        # opterecenja racunara. Okidaju se i zastareli, kao da su svi istekli.
        self.tajmeri = []

        def tajmer(_rok, posao, args=()):
            self.tajmeri.append(lambda: posao(*args))
            return _LazniTajmer()

        zamena = mock.patch.object(hotkey.threading, "Timer", tajmer)
        zamena.start()
        self.addCleanup(zamena.stop)
        return s

    def _istekni(self):
        for okini in list(self.tajmeri):
            okini()

    def _proveri(self, s, dole, gore, drzi):
        dole(); gore()
        self._istekni()
        self.assertEqual(self.dogadjaji, ["start"])
        dole()
        self.assertEqual(self.dogadjaji, ["start", "stop"])   # vec na pritisak
        if drzi:
            self._istekni()
        gore()
        self._istekni()
        self.assertEqual(self.dogadjaji, ["start", "stop"])
        self.assertFalse(s._active)
        # Sledeci pritisak je obican start.
        dole(); gore()
        self.assertEqual(self.dogadjaji, ["start", "stop", "start"])

    def test_prag_za_meni_je_0_2_s(self):
        self.assertEqual(hotkey.DUGI_PRITISAK, 0.2)

    def test_kratak_i_dug_pritisak_modifikatora(self):
        k = keyboard.Key.alt_r
        for drzi in (False, True):
            with self.subTest(drzi=drzi):
                s = self._listener()
                self._proveri(s, lambda: s._on_press(k), lambda: s._on_release(k), drzi)

    def test_kratak_i_dug_pritisak_dugmeta_misa(self):
        for drzi in (False, True):
            with self.subTest(drzi=drzi):
                s = self._listener()

                def dole():
                    with s._lock:
                        s._pritisak()

                def gore():
                    with s._lock:
                        s._pustanje()
                self._proveri(s, dole, gore, drzi)

    def _drzi_sa_ponavljanjem(self, s, taster, sekundi):
        """Auto-repeat na 0,1 s, uz lazni sat."""
        sat = [1000.0]
        with mock.patch.object(hotkey.time, "monotonic", lambda: sat[0]):
            s._on_press(taster); s._on_release(taster)
            sat[0] += 2
            for _ in range(int(sekundi * 10)):
                s._on_press(taster)
                sat[0] += 0.1
                self._istekni()
            s._on_release(taster)

    def test_dugo_drzanje_sa_auto_repeatom_ne_pokrece_novo(self):
        for ime, cfg, vk in (("paragraf", {"hotkey_section": True}, hotkey.SECTION_VK),
                             ("taster misa", {"mouse_key_vk": 79}, 79)):
            with self.subTest(ime):
                s = self._listener(**cfg)
                self._drzi_sa_ponavljanjem(s, keyboard.KeyCode.from_vk(vk), 12)
                self.assertEqual(self.dogadjaji, ["start", "stop"])

    def test_stop_odmah_posle_starta_ponistava_meni(self):
        s = self._listener()
        with s._lock:
            s._pritisak()              # pokrece i zakazuje dugi pritisak
            s._prekidac()              # Stop drugim prekidacem pre isteka
        self._istekni()
        self.assertEqual(self.dogadjaji, ["start", "stop"])

    def test_drzanje_dok_ne_snima_otvara_meni(self):
        s = self._listener()
        s._on_press(keyboard.Key.alt_r)
        self._istekni()
        s._on_release(keyboard.Key.alt_r)
        self.assertEqual(self.dogadjaji, ["start", ("cancel", "meni"), "meni"])
        self.assertFalse(s._active)


class _LazniTajmer:
    def __init__(self, *a, **kw):
        self.daemon = True

    def start(self):
        pass


_PRAVI_TAJMER = hotkey.threading.Timer
