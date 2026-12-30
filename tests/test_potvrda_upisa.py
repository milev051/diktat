"""Provera da li je polje primilo tekst (1.117), bez pravog AX-a i clipboard-a."""

import threading
import types
import unittest
from unittest import mock

from dictate import dnevnik, insert, upis

TEKST = "izmišljena rečenica za probu "


class Polje:
    """Zamena za tekstualno polje, clipboard i taster Cmd+V."""

    def __init__(self, pre="", prima=True, posle=None):
        self.vrednost, self.prima, self.posle = pre, prima, posle
        self.promena = 0
        self.clipboard, self.lepljenja, self.tajmer = "korisnikovo", 0, None

    # pasteboard
    def pasteboardItems(self):
        stavka = mock.Mock()
        stavka.types.return_value = ["tekst"]
        stavka.dataForType_.return_value = self.clipboard
        return [stavka]

    def changeCount(self):
        return self.promena

    def clearContents(self):
        self.promena += 1
        self.clipboard = None

    def setString_forType_(self, tekst, _vrsta):
        self.promena += 1
        self.clipboard = tekst

    def writeObjects_(self, stavke):
        self.promena += 1
        self.clipboard = stavke[0].podatak

    # taster
    def cmd_v(self):
        self.lepljenja += 1
        if self.prima:
            self.vrednost += self.clipboard
        if self.posle:
            self.tajmer = threading.Timer(0.1, self.posle, [self])
            self.tajmer.start()


class Stavka:
    @classmethod
    def alloc(cls):
        return cls()

    def init(self):
        return self

    def setData_forType_(self, podatak, _vrsta):
        self.podatak = podatak


def enter(polje):
    polje.vrednost = ""


class PotvrdaUpisa(unittest.TestCase):
    def _radi(self, polje, tekst=TEKST):
        self.neuspesi, self.zapisi = [], []
        appkit = types.SimpleNamespace(
            NSPasteboard=mock.Mock(generalPasteboard=lambda: polje),
            NSPasteboardItem=Stavka, NSPasteboardTypeString="tekst",
            NSWorkspace=mock.Mock())
        appkit.NSWorkspace.sharedWorkspace().frontmostApplication() \
            .bundleIdentifier.return_value = "local.agent-desk.launcher"
        red = upis.RedUpisa(
            upisi=lambda t: insert.insert(t), upisi_deo=None, ceka_celinu=lambda: False,
            za_obradu=None, posle=lambda: None, neuspeh=self.neuspesi.append)
        with mock.patch.object(insert, "AppKit", appkit), \
             mock.patch.object(insert, "_input_snapshot",
                               lambda: (polje, polje.vrednost)), \
             mock.patch.object(insert, "_ax_value", lambda p: p.vrednost), \
             mock.patch.object(insert, "_send_cmd_v", polje.cmd_v), \
             mock.patch.object(dnevnik, "zapisi",
                               lambda d, **p: self.zapisi.append((d, p))):
            red._upisi_sa_rezervom(red._upisi, tekst)
        if polje.tajmer:
            polje.tajmer.join()

    def test_enter_odmah_posle_lepljenja_nije_neuspeh(self):
        # 29.12.2026: svih 22 prijava; poruka je vec bila poslata.
        for pre in ("", "raniji nacrt "):
            polje = Polje(pre, posle=enter)
            self._radi(polje)
            self.assertEqual(self.neuspesi, [])
            self.assertEqual(polje.lepljenja, 1)
            self.assertEqual(polje.clipboard, "korisnikovo")
            self.assertEqual(polje.vrednost, "")

    def test_vracanje_ne_prepisuje_novu_korisnikovu_kopiju(self):
        polje = Polje(posle=lambda p: p.setString_forType_("nova korisnikova kopija", "tekst"))
        self._radi(polje)
        self.assertEqual(polje.clipboard, "nova korisnikova kopija")
        self.assertEqual(polje.lepljenja, 1)

    def test_dokucan_tekst_posle_lepljenja_nije_neuspeh(self):
        polje = Polje("a ")
        pravi = polje.cmd_v

        def cmd_v():
            pravi()
            polje.vrednost += "još"
        polje.cmd_v = cmd_v
        self._radi(polje)
        self.assertEqual(self.neuspesi, [])

    def test_polje_koje_ne_primi_je_neuspeh_bez_drugog_lepljenja(self):
        polje = Polje("nacrt", prima=False)
        self._radi(polje)
        self.assertEqual(self.neuspesi, [TEKST])
        self.assertEqual(polje.lepljenja, 1)

    def test_ispraznjeno_polje_bez_teksta_i_dalje_je_neuspeh(self):
        # Tekst nikad nije vidjen: ne sme da se proglasi uspehom.
        polje = Polje("nacrt", prima=False, posle=enter)
        self._radi(polje)
        self.assertEqual(self.neuspesi, [TEKST])
        self.assertEqual(self.zapisi[0][1]["posle"], "prazno")

    def test_isti_tekst_vec_u_polju_nije_potvrda(self):
        polje = Polje(TEKST, prima=False)
        self._radi(polje)
        self.assertEqual(self.neuspesi, [TEKST])

    def test_zapis_je_bez_sadrzaja(self):
        self._radi(Polje("tajni nacrt "))
        (dogadjaj, polja), = self.zapisi
        self.assertEqual(dogadjaj, "upis")
        self.assertEqual((polja["ishod"], polja["nacin"], polja["znakova"]),
                         ("potvrdjen", "lepljenje", len(TEKST)))
        self.assertEqual(polja["app"], "local.agent-desk.launcher")
        self.assertNotIn("izmišljena", str(polja))
        self.assertNotIn("tajni", str(polja))


if __name__ == "__main__":
    unittest.main()
