"""Okvir uzivo mora da prikaze i poslednji red, onaj koji se upravo izgovara."""
import unittest

import AppKit
import Quartz

from dictate import overlay


class LiveOkvirVisina(unittest.TestCase):
    def test_polje_je_dovoljno_visoko_za_sve_redove(self):
        AppKit.NSApplication.sharedApplication()
        panel = overlay.LivePanel()
        panel._build()
        reci = ("danas sam razgovarao sa klijentom o novom projektu i dogovorili "
                "smo se da sledece nedelje pocnemo sa radom na titlovima za "
                "emisiju koja ide utorkom uvece pa treba sve da bude spremno "
                "do ponedeljka a ja cu da proverim imena gostiju").split()
        tekst = ""
        try:
            for rec in reci:
                tekst = (tekst + " " + rec).strip()
                panel.set_text(tekst)
                visina = panel._panel.frame().size.height
                redovi = panel._view.redovi()
                dno = redovi[-1][0].origin.y + panel._view.visina_reda
                # Poslednji red (onaj koji se izgovara) mora da stane u prozor.
                self.assertGreaterEqual(visina, dno + 2 * overlay.TITL_PAD_Y, tekst)
                # Kutija je fiksne sirine, bez obzira na duzinu teksta.
                self.assertEqual(panel._panel.frame().size.width, panel._width())
                self.assertEqual(sum(o.length for _, o in redovi),
                                 panel._view.lm.numberOfGlyphs())
        finally:
            panel.hide()


if __name__ == "__main__":
    unittest.main()


class LiveOkvirRast(unittest.TestCase):
    """1.104: okvir raste red po red do 5 redova, posle toga se pomera nagore."""

    def test_raste_do_pet_redova_pa_pomera(self):
        AppKit.NSApplication.sharedApplication()
        panel = overlay.LivePanel()
        panel._build()
        panel._width = lambda: 320.0
        tekst, visine = "", []
        for i in range(120):
            tekst = (tekst + f" rec{i}").strip()
            panel.set_text(tekst)
            visine.append(panel._panel.frame().size.height)
        granica = overlay.visina_za_redove(
            overlay.LIVE_REDOVA, panel._view.visina_reda, overlay.TITL_RAZMAK, overlay.TITL_PAD_Y)
        self.assertEqual(visine, sorted(visine))           # samo raste
        self.assertLess(visine[0], granica)                  # pocinje od jednog reda
        self.assertLessEqual(max(visine), granica)
        self.assertGreater(len(set(visine)), 3)              # red po red, ne skokom
        self.assertGreater(panel._view.pomak, 0)             # visak ide nagore
        panel.hide()


class LiveOkvirPlaceholder(unittest.TestCase):
    """1.105: „Listening…” i jedan red teksta imaju istu visinu, „g” se ne sece."""

    def test_placeholder_iste_visine_i_bez_secenja(self):
        AppKit.NSApplication.sharedApplication()
        panel = overlay.LivePanel()
        panel._build()
        try:
            visine = []
            for tekst in (overlay.PLACEHOLDER, "gjpyq gore"):
                panel.set_text(tekst)
                v = panel._view
                b = v.bounds()
                visine.append(b.size.height)
                rep = v.bitmapImageRepForCachingDisplayInRect_(b)
                v.cacheDisplayInRect_toBitmapImageRep_(b, rep)
                sc = rep.pixelsHigh() / b.size.height
                isecak = (b.size.height - overlay.TITL_PAD_Y) * sc
                # Red piksela tik iznad donje ivice isecka mora biti prazan:
                # inace su repovi slova (g, j, p, y) odseceni.
                y = int(isecak) - 1
                svetlo = [x for x in range(0, min(rep.pixelsWide(), 800))
                          if rep.colorAtX_y_(x, y).redComponent() > 0.1]
                self.assertEqual(svetlo, [], tekst)
            self.assertEqual(visine[0], visine[1])
        finally:
            panel.hide()


def _slika(v):
    b = v.bounds()
    rep = v.bitmapImageRepForCachingDisplayInRect_(b)
    v.cacheDisplayInRect_toBitmapImageRep_(b, rep)
    return rep


def _boja(rep, x, y):
    # Bez konverzije: colorAtX_y_ oznaci boju kao Generic RGB i kad je slika u
    # prostoru ekrana, pa bi prevodjenje u sRGB dalo pogresno svetliju boju.
    c = rep.colorAtX_y_(x, y)
    return c.redComponent(), c.greenComponent(), c.blueComponent(), c.alphaComponent()


class IzgledKartice(unittest.TestCase):
    """1.115: kartica po uzoru na Agent Desk; od 1.126 je podloga 85 %."""

    def setUp(self):
        AppKit.NSApplication.sharedApplication()
        self.panel = overlay.LivePanel()
        self.panel._width = lambda: 400.0
        self.panel.set_text("jedan red teksta")
        self.addCleanup(self.panel.hide)

    def _proveri_boju(self, x, y, ocekivano, neprovidnost=1.0):
        rep = _slika(self.panel._panel.contentView())
        # Slika je u prostoru ekrana, pa se i sRGB boja prevodi u njega.
        c = AppKit.NSColor.colorWithSRGBRed_green_blue_alpha_(*ocekivano, 1.0)
        c = c.colorUsingColorSpace_(rep.colorSpace())
        cilj = c.redComponent(), c.greenComponent(), c.blueComponent()
        for a, b in zip(_boja(rep, x, y), (*cilj, neprovidnost)):
            self.assertAlmostEqual(a, b, delta=0.03)

    def test_povrsina_85_posto_uglovi_providni(self):
        rep = _slika(self.panel._panel.contentView())
        w, h = rep.pixelsWide(), rep.pixelsHigh()
        for x, y in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
            self.assertEqual(_boja(rep, x, y)[3], 0.0)
        self._proveri_boju(w - 20, h // 2, overlay.POVRSINA, 0.85)
        self._proveri_boju(w // 2, 0, overlay.IVICA)      # ivica ostaje puna
        self.assertFalse(self.panel._panel.hasShadow())
        self.assertTrue(self.panel._panel.ignoresMouseEvents())
        self.assertEqual(self.panel._panel.alphaValue(), 1.0)

    def test_stanja_menjaju_boju_a_ne_velicinu(self):
        p = self.panel
        okvir = p._panel.frame()
        rep = _slika(p._panel.contentView())
        x, y = rep.pixelsWide() - 20, rep.pixelsHigh() // 2
        p.set_delayed(True)
        self._proveri_boju(x, y, overlay.ZUTA_POVRSINA, 0.85)
        self._proveri_boju(x // 2, 1, overlay.ZUTO)
        p.set_error(True)                       # greska je jaca od kasnjenja
        self._proveri_boju(x, y, overlay.CRVENA_POVRSINA, 0.85)
        p.set_error(False)
        self._proveri_boju(x, y, overlay.ZUTA_POVRSINA, 0.85)
        p.set_delayed(False)
        self._proveri_boju(x, y, overlay.POVRSINA, 0.85)
        p.set_bez_polja(True)                   # samo ivica, povrsina ista
        self._proveri_boju(x, y, overlay.POVRSINA, 0.85)
        self._proveri_boju(x // 2, 1, overlay.ZUTO)
        p.set_bez_polja(False)
        self._proveri_boju(x // 2, 0, overlay.IVICA)
        self.assertEqual(p._panel.frame(), okvir)

    def test_povrsina_prati_visinu(self):
        self.panel.set_text("rec " * 60)
        spolja = self.panel._kartica.pogled.bounds().size
        unutra = Quartz.CGPathGetBoundingBox(self.panel._kartica._povrsina.path()).size
        self.assertEqual(spolja.height, self.panel._panel.frame().size.height)
        self.assertAlmostEqual(unutra.width, spolja.width - 2, places=3)
        self.assertAlmostEqual(unutra.height, spolja.height - 2, places=3)

    def test_oznaka_bez_polja_je_zuta_a_prepis_nije(self):
        p = self.panel
        p.set_bez_polja(True)
        self.assertEqual(p._boja_teksta(), overlay._nscolor(overlay.TEKST))
        for oznaka in ("", overlay.KOPIRANO):
            p.set_text(oznaka)
            self.assertEqual(p._boja_teksta(), overlay._nscolor(overlay.ZUTO))
        p.hide()
        self.assertFalse(p._bez_polja)

    def test_kontrast_preko_svake_pozadine(self):
        """Bela je najgora pozadina za svetao tekst; crna i sarene su tamnije."""
        def lum(c):
            l = [v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in c]
            return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2]

        def kontrast(tekst, podloga, iza):
            n = overlay.NEPROVIDNOST
            mesano = [n * a + (1 - n) * b for a, b in zip(podloga, iza)]
            a, b = sorted((lum(tekst), lum(mesano)), reverse=True)
            return (a + 0.05) / (b + 0.05)

        o = overlay
        parovi = [(o.TEKST, o.POVRSINA), (o.PRIGUSENO, o.POVRSINA), (o.ZUTO, o.POVRSINA), (o.ZELENO, o.POVRSINA),
                  (o.TEKST, o.ZUTA_POVRSINA), (o.PRIGUSENO, o.ZUTA_POVRSINA),
                  (o.TEKST, o.CRVENA_POVRSINA), (o.CRVEN_TEKST, o.CRVENA_POVRSINA)]
        for iza in ((1, 1, 1), (0, 0, 0), (1, 1, 0), (0, 1, 1), (1, 0, 0.5)):
            for tekst, podloga in parovi:
                self.assertGreaterEqual(kontrast(tekst, podloga, iza), 4.5, (tekst, podloga, iza))

    def test_mala_kartica_ne_sece_tekst(self):
        h = overlay.Overlay()
        h._build()
        for tekst, mono in ((overlay.MONO_TEMPLATE, True), ("obrada", False), ("Nema mreže", False)):
            h._label.setStringValue_(tekst)
            h._layout(tekst, mono)
            self.assertGreaterEqual(h._label.frame().size.width, h._label.cell().cellSize().width, tekst)
