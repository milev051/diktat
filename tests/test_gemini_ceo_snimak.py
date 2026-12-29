"""Gemini prepis celog snimka (1.122): tišina je kraj, prekid veze nije.

Ovim putem ide rezervni prepis posle pada Sonioxa, a posle uspeha se zvuk
oslobađa. Do 1.121 je svaki prekid posle prve celine prolazio kao kraj.
"""

import json
import unittest
from unittest.mock import Mock, patch

from dictate import geministt, sonioxstt
from dictate.app import DictateApp
from tests.test_potrosnja import GOVOR, Server


def server(*ponasanja):
    def napravi(kako):
        def odgovori(d, _n, posalji, _s):
            ulaz = json.loads(d).get("realtimeInput")
            if ulaz is None:
                posalji({"setupComplete": {}})
            elif "audioStreamEnd" in ulaz:
                if kako == "pad_na_kraju":
                    return False
                posalji({"serverContent": {"inputTranscription": {"text": "jedan dva"}}})
                if kako == "pad":
                    return False
                posalji({"serverContent": {"inputTranscription": {"text": "tri"}}})
            return None
        return odgovori
    return Server(*map(napravi, ponasanja))


class CeoSnimak(unittest.TestCase):
    CFG = {"polish_api_key": "x", "sample_rate": 16000}

    def setUp(self):
        for p in (patch.object(geministt, "RETRY_WAIT", 0.01),
                  patch.object(geministt, "LIVE_QUIET_SECONDS", 0.3)):
            p.start()
            self.addCleanup(p.stop)

    def _prepis(self, *ponasanja):
        self.server = server(*ponasanja)
        with patch.object(geministt, "WS_ENDPOINT", self.server.url):
            return geministt.recognize(GOVOR * 10, self.CFG)

    def test_uspeh_je_jedna_veza(self):
        self.assertEqual(self._prepis("radi"), "jedan dva tri")
        self.assertEqual(self.server.broj, 1)

    def test_prekid_posle_dela_teksta_se_ponavlja(self):
        for kako in ("pad", "pad_na_kraju"):
            with self.subTest(kako=kako):
                self.assertEqual(self._prepis(kako, "radi"), "jedan dva tri")
                self.assertEqual(self.server.broj, 2)

    def test_stalan_prekid_je_greska_sa_delom_teksta(self):
        with self.assertRaises(geministt.GeminiSttError) as greska:
            self._prepis(*["pad"] * geministt.MAX_RETRIES)
        self.assertEqual(greska.exception.delimicno, "jedan dva")

    def test_neuspela_rezerva_cuva_prepoznat_deo(self):
        app = DictateApp.__new__(DictateApp)
        app.cfg = {**self.CFG, "transcription_provider": "soniox", "lowercase": True,
                   "abbreviations": False}
        app.upis, app._javi_posle = Mock(), Mock()
        snimak = Mock(na_disku=False, procitaj=lambda: GOVOR * 10)
        s = server(*["pad"] * geministt.MAX_RETRIES)
        with patch.object(geministt, "WS_ENDPOINT", s.url), \
                patch.object(sonioxstt, "recognize", side_effect=RuntimeError("nema mreže")), \
                patch("dictate.snimanje.traceback.print_exc"), \
                patch("dictate.snimanje.insert.set_clipboard") as clip:
            app._rezervni_prepis(Mock(session=3), snimak, "jedan")
        app.upis.zapamti.assert_called_once_with("jedan dva", sesija=3)
        clip.assert_not_called()
        self.assertIn("nije uspeo", app._javi_posle.call_args.args[0])


if __name__ == "__main__":
    unittest.main()
