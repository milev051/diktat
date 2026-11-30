"""Okvir uzivo mora da prikaze i poslednji red, onaj koji se upravo izgovara."""
import unittest

import AppKit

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

    def test_pauza_oznaka(self):
        AppKit.NSApplication.sharedApplication()
        panel = overlay.LivePanel()
        panel._build()
        panel.set_paused(True)
        panel.show("nesto")
        self.assertTrue(str(panel._view.storage.string()).startswith(overlay.PAUZA_OZNAKA))
        panel.set_paused(False)
        self.assertEqual(str(panel._view.storage.string()), "nesto")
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
