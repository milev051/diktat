"""Dijagnostika razdvaja zastoj slanja, odgovor servera i red upisa."""

import tempfile
import time
import unittest
from pathlib import Path

from dictate import openai, webstt, wsock
from dictate.dijagnostika import LiveTrace, objasni


class Trace(unittest.TestCase):
    def test_zastoj_slanja_i_citanja_bez_sadrzaja_govora(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "live.log"
            trace = LiveTrace(7, path)
            trace.mark("send_start")
            trace.sending_since = time.monotonic() - 2
            self.assertIn("Audio sending stalled", trace.snapshot())
            trace.mark("send_done", 3200)
            trace.first_audio = time.monotonic() - 4
            self.assertIn("no new transcript from Gemini", trace.snapshot())
            trace.mark("interim", 14)
            trace.mark("field_skip", "the field does not allow Accessibility input")
            self.assertIn("Typing into the field skipped", path.read_text())
            self.assertNotIn("izgovorene reči", path.read_text())

    def test_opis_greske_prati_engleske_poruke(self):
        """Odluka se donosi po tekstu poruke, pa prevod mora da ide zajedno."""
        for poruka, opis in (
            ("Previous recording is releasing the microphone. Try again.", "new dictation did not start"),
            ("Microphone: The microphone is open but sends no audio.", "check the device"),
            ("The microphone stopped working", "check the device"),
            ("Soniox API key is missing.", "API key is missing or was rejected"),
            (openai._http_message(401), "API key is missing or was rejected"),
            (openai._http_message(429), "quota limit"),
            (webstt._explain_http(429), "quota limit"),
            (str(wsock.WebSocketTimeout("Timed out waiting for a response")), "dropped or timed out"),
            ("Connection lost: reset", "dropped or timed out"),
            ("Soniox: The connection is closed (1006)", "dropped or timed out"),
            ("Soniox closed the connection before the transcript ended (1000)", "dropped or timed out"),
            ("Gemini Transcribe Live: connection closed (1011)", "dropped or timed out"),
            ("Sending failed: broken pipe", "dropped or timed out"),
            ("Gemini Transcribe Live returned no transcript.", "no final transcript"),
            ("something else", "Recognition failed"),
        ):
            with self.subTest(poruka):
                self.assertIn(opis, objasni(poruka))


if __name__ == "__main__":
    unittest.main()
