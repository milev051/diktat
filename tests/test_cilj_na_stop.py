"""Usmeravanje prepisa pri Stop-u bez stvarnog fokusiranja, lepljenja i kucanja."""

import unittest
from unittest.mock import patch

from dictate import insert
from dictate.snimanje import Snimanje


class CiljNaStop(unittest.TestCase):
    def setUp(self):
        self.app = Snimanje()
        self.app.cfg = {"insert_method": "paste"}

    def test_razlikuje_polje_odsustvo_i_nejasan_fokus(self):
        with patch.object(insert, "_input_snapshot", return_value=(object(), "")):
            self.assertEqual(insert.cilj_na_stop(), "polje")
        for uloga, cilj in (("AXDesktop", "bez_polja"), ("AXGroup", "nesigurno"), ("", "nesigurno")):
            with patch.object(insert, "_input_snapshot", return_value=None), patch.object(insert, "_uloga", uloga):
                self.assertEqual(insert.cilj_na_stop(), cilj)

    def test_bez_polja_ceo_tekst_bez_lepljenja_i_kucanja(self):
        with patch.object(insert, "set_clipboard") as copy, patch.object(insert, "_paste") as paste, \
             patch.object(insert, "_type_unicode") as type_text, patch.object(insert, "_zapisi_upis") as log:
            self.app._upisi_na_stop("Ceo tekst.", "bez_polja", False)
        copy.assert_called_once_with("Ceo tekst.")
        paste.assert_not_called()
        type_text.assert_not_called()
        self.assertEqual(log.call_args.args[0], "kopirano_bez_polja")
        self.assertGreater(self.app._kopirano_do, 0)

    def test_prazan_tekst_ne_dira_clipboard(self):
        with patch.object(insert, "set_clipboard") as copy:
            for cilj in ("bez_polja", "nesigurno"):
                self.app._upisi_na_stop("   ", cilj, False)
        copy.assert_not_called()

    def test_nesiguran_live_upis_zadrzava_tekst(self):
        with patch.object(insert, "_agent_desk_active", return_value=True), \
             patch.object(insert, "_input_snapshot", return_value=None), \
             patch.object(insert, "_paste") as paste, patch.object(insert, "set_clipboard") as copy:
            self.app._upisi_na_stop("Tekst ", "nesigurno", True)
        paste.assert_called_once_with("Tekst ", restore_clipboard=False)
        copy.assert_called_once_with("Tekst")
        self.assertGreater(self.app._kopirano_do, 0)

    def test_nesiguran_gotov_upis_zadrzava_tekst(self):
        with patch.object(insert, "insert") as upisi:
            self.app._upisi_na_stop("Tekst", "nesigurno", False)
        self.assertEqual(upisi.call_args.args, ("Tekst",))
        self.assertEqual(upisi.call_args.kwargs["method"], "paste")
        self.assertFalse(upisi.call_args.kwargs["restore_clipboard"])
        self.assertFalse(hasattr(self.app, "_kopirano_do"))

    def test_nesiguran_fokus_uz_potvrdjen_upis_nema_poruku(self):
        with patch.object(insert, "_input_snapshot", return_value=(object(), "")), \
             patch.object(insert, "_stiglo", return_value=True), \
             patch.object(insert, "_paste") as paste:
            self.app._upisi_na_stop("Tekst", "nesigurno", False)
        paste.assert_called_once_with("Tekst", restore_clipboard=False)
        self.assertFalse(hasattr(self.app, "_kopirano_do"))

    def test_nesiguran_gotov_upis_bez_potvrde_ostavlja_novi_clipboard(self):
        stanje = ["prethodna kopija"]
        with patch.object(insert, "_input_snapshot", return_value=None), \
             patch.object(insert, "kuca_se", return_value=True), \
             patch.object(insert, "_type_unicode"), \
             patch.object(insert, "set_clipboard", side_effect=lambda t: stanje.append(t)):
            self.app._upisi_na_stop("Tekst", "nesigurno", False)
        self.assertEqual(stanje, ["prethodna kopija", "Tekst"])
        self.assertGreater(self.app._kopirano_do, 0)
