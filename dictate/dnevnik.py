"""Kratak dnevnik prelaza stanja diktata (od 1.96).

Jedan red po dogadjaju: start, stop, oslobadjanje mikrofona, osigurac, greska.
Bez teksta prepisa, zvuka i kljuceva. Fajl se rotira (do ~512 KB, jedna
rezervna kopija) u `~/Library/Application Support/Diktat/dnevnik.log`, da se
zaglavljivanje moze naci i kad Diktat.log ne kaze nista.
"""

import logging
import logging.handlers
import os
import sys
import threading
import traceback
from pathlib import Path

# Testovi pisu u svoj fajl (run.sh), da se u pravom dnevniku vide samo diktati.
PUTANJA = Path(os.environ.get("DIKTAT_DNEVNIK") or (
    Path.home() / "Library" / "Application Support" / "Diktat" / "dnevnik.log"))
VELICINA = 512 * 1024

_log = None
_lock = threading.Lock()


def _logger():
    global _log
    with _lock:
        if _log is None:
            log = logging.getLogger("diktat.dnevnik")
            log.propagate = False
            log.setLevel(logging.INFO)
            try:
                PUTANJA.parent.mkdir(parents=True, exist_ok=True)
                h = logging.handlers.RotatingFileHandler(
                    PUTANJA, maxBytes=VELICINA, backupCount=1, encoding="utf-8")
                h.setFormatter(logging.Formatter("%(asctime)s %(threadName)s %(message)s"))
                log.addHandler(h)
            except OSError:
                log.addHandler(logging.NullHandler())
            _log = log
        return _log


def zapisi(dogadjaj: str, **polja):
    """Upis ne sme nikad da obori diktat."""
    try:
        dodatak = " ".join(f"{k}={v}" for k, v in polja.items())
        _logger().info(f"{dogadjaj} {dodatak}".rstrip())
    except Exception:  # noqa: BLE001
        pass


def stek_svih_niti(razlog: str):
    """Python stek svake niti, da se vidi gde je diktat stao."""
    try:
        imena = {t.ident: t.name for t in threading.enumerate()}
        zapisi("stek", razlog=razlog)
        for tid, frame in sys._current_frames().items():
            zapisi(f"  nit {imena.get(tid, '?')}:")
            for red in "".join(traceback.format_stack(frame)).splitlines():
                zapisi("    " + red)
        print(f"[diktat] stek svih niti ({razlog}) je u {PUTANJA}", flush=True)
    except Exception:  # noqa: BLE001
        pass
