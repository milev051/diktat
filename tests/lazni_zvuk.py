"""Lazni `sounddevice`: isti pozivi, bez mikrofona, sa zadatim kvarom.

Pokrenut kao program glumi pomocni proces:  python lazni_zvuk.py <nacin>
Nacini: ok, visi_stop, visi_open, nema_zvuka, greska, padne
"""

import os
import sys
import threading
import time
import types
from pathlib import Path


def napravi(nacini):
    """Modul ciji n-ti strim ima n-ti nacin (poslednji se ponavlja)."""
    nacini = list(nacini)
    modul = types.ModuleType("sounddevice")

    class RawInputStream:
        def __init__(self, callback, blocksize, **_):
            self.nacin = nacini.pop(0) if len(nacini) > 1 else nacini[0]
            if self.nacin == "visi_open":
                threading.Event().wait()
            if self.nacin == "greska":
                raise RuntimeError("lazna greska uredjaja")
            self.callback, self.blok = callback, b"\x01\x00" * blocksize
            self.radi = False

        def start(self):
            self.radi = True
            if self.nacin != "nema_zvuka":
                threading.Thread(target=self._salji, daemon=True).start()

        def _salji(self):
            for i in range(10 ** 6):
                if not self.radi:
                    return
                if self.nacin == "padne" and i == 5:
                    os._exit(9)
                self.callback(self.blok, len(self.blok) // 2, None, None)
                time.sleep(0.02)

        def stop(self):
            if self.nacin == "visi_stop":
                threading.Event().wait()     # kao Pa_StopStream: nikad se ne vrati
            self.radi = False

        def close(self):
            self.radi = False

    modul.RawInputStream = RawInputStream
    modul._terminate = modul._initialize = lambda: None
    modul.query_devices = lambda *a, **k: {"name": "lazni", "max_input_channels": 1}
    return modul


if __name__ == "__main__":
    sys.path[0] = str(Path(__file__).resolve().parent.parent)
    sys.modules["sounddevice"] = napravi([sys.argv[1]])
    from dictate.mikrofon_proces import main
    main()
