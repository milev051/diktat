"""Boja okvira kad polje nije izabrano (1.126), bez stvarnog fokusa i ekrana."""

import threading
import time
import unittest
from unittest.mock import patch

from dictate import insert
from dictate.boja_cilja import BojaCilja


class Presuda(unittest.TestCase):
    def test_dve_iste_provere_i_povratak(self):
        b = BojaCilja()
        ishod = []
        for cilj in ("bez_polja", "polje", "bez_polja", "bez_polja", "polje", "polje"):
            b.primi(cilj)
            ishod.append(b.bez_polja)
        self.assertEqual(ishod, [False, False, False, True, True, False])

    def test_nejasan_fokus_je_obicna_boja(self):
        b = BojaCilja()
        for cilj in ("nesigurno", "nesigurno", "polje", "nesigurno"):
            b.primi(cilj)
            self.assertFalse(b.bez_polja)

    def _cilj(self, uloga, podvrsta=None, prednja="com.example.app"):
        vrednosti = {insert.AX.kAXFocusedApplicationAttribute: "app",
                     insert.AX.kAXFocusedUIElementAttribute: "element",
                     insert.AX.kAXRoleAttribute: uloga, insert.AX.kAXSubroleAttribute: podvrsta}
        rokovi = []
        with patch.object(insert, "_ax_attr", side_effect=lambda e, n: vrednosti[n]), \
             patch.object(insert, "_uloga", "sa Stop-a"), patch.object(insert, "AppKit") as kit, \
             patch.object(insert.AX, "AXUIElementSetMessagingTimeout", side_effect=lambda e, r: rokovi.append(e)):
            kit.NSWorkspace.sharedWorkspace().frontmostApplication().bundleIdentifier.return_value = prednja
            cilj = insert.cilj_za_boju()
            self.assertEqual(insert._uloga, "sa Stop-a")       # dnevnik upisa netaknut
        # Rok na sistemskom elementu bi vazio za ceo proces, pa i za Stop.
        self.assertEqual(rokovi, ["app", "element"])
        return cilj

    def test_isto_pravilo_kao_na_stop(self):
        self.assertEqual(self._cilj("AXTextArea"), "polje")
        self.assertEqual(self._cilj("AXTextField", "AXSecureTextField"), "bez_polja")
        self.assertEqual(self._cilj("AXDesktop"), "bez_polja")
        self.assertEqual(self._cilj("AXGroup"), "nesigurno")
        self.assertEqual(self._cilj("AXWindow"), "nesigurno")
        self.assertEqual(self._cilj("AXWindow", prednja="com.apple.finder"), "bez_polja")
        self.assertEqual(self._cilj(None), "nesigurno")


class Nit(unittest.TestCase):
    def test_radi_samo_dok_diktat_traje(self):
        traje, pozivi = [True], []
        def provera():
            pozivi.append(threading.current_thread() is threading.main_thread())
            return "bez_polja"
        b = BojaCilja(provera, razmak=0.01, aktivno=lambda: traje[0])
        b.pokreni()
        rok = time.monotonic() + 2
        while not b.bez_polja and time.monotonic() < rok:
            time.sleep(0.005)
        self.assertTrue(b.bez_polja)
        self.assertFalse(any(pozivi))                # nikad glavna nit
        traje[0] = False                             # kraj bez Stop-a
        time.sleep(0.05)
        n = len(pozivi)
        time.sleep(0.05)
        self.assertEqual(len(pozivi), n)
        self.assertTrue(b.bez_polja)                 # boja ostaje za „Copied”

    def test_zakasnela_provera_starog_diktata_ne_menja_novi(self):
        pusti, ceka = threading.Event(), threading.Event()
        ishodi = iter(["bez_polja"])
        def provera():
            cilj = next(ishodi, "polje")
            if cilj == "bez_polja":
                ceka.set()
                pusti.wait(2)
            return cilj
        b = BojaCilja(provera, razmak=0.01)
        b.pokreni()
        self.assertTrue(ceka.wait(2))
        b.pokreni()
        b._prethodni = True
        pusti.set()
        time.sleep(0.05)
        self.assertFalse(b.bez_polja)
        b.stani()


if __name__ == "__main__":
    unittest.main()
