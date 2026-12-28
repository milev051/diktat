"""Veza sa pomocnim procesom koji drzi mikrofon (od 1.112).

Zasto proces: `Pa_StopStream` ume da zapne zauvek (devet puta od 24. do 28.12.2026,
stek u `dnevnik.log`). Nit se tada ne moze prekinuti, a PortAudio u istom
procesu ostaje u nepoznatom stanju. Proces se ugasi, macOS sam oslobodi
mikrofon, a sledece snimanje krece iz cistog procesa.

Jedan proces sluzi za jedno snimanje. Sledeci se pokrene unapred i ceka bez
otvorenog mikrofona, da start ne ceka podizanje Pythona.
"""

import json
import struct
import subprocess
import sys
import threading
from pathlib import Path

from . import dnevnik

# Uredno zatvaranje traje 0,11-0,19 s. Sto traje duze od ovoga, gasi se silom.
ROK_GASENJA = 1.0

_koren = Path(__file__).resolve().parent.parent
_lock = threading.Lock()
_spreman = None


def komanda() -> list[str]:
    return [sys.executable, "-m", "dictate.mikrofon_proces"]


class Veza:
    """Jedan pomocni proces, od pokretanja do gasenja."""

    def __init__(self):
        self.otvoren = threading.Event()
        self.greska = ""
        self.kraj = False           # proces je zatvorio izlaz
        self._zatvara = False
        self._na_zvuk = self._na_prekid = None
        self._pisanje = threading.Lock()
        self.proces = subprocess.Popen(
            komanda(), stdin=subprocess.PIPE, stdout=subprocess.PIPE, cwd=_koren)

    @property
    def ziv(self) -> bool:
        return self.proces.poll() is None

    def _posalji(self, **poruka):
        with self._pisanje:
            self.proces.stdin.write(json.dumps(poruka).encode() + b"\n")
            self.proces.stdin.flush()

    def snimaj(self, rate, blok, uredjaj, na_zvuk, na_prekid):
        """`na_zvuk(veza, pcm)` po bloku; `na_prekid(veza)` ako proces padne sam."""
        self._na_zvuk, self._na_prekid = na_zvuk, na_prekid
        threading.Thread(target=self._citaj, name="diktat-mikrofon-veza", daemon=True).start()
        self._posalji(radi="snimaj", rate=rate, blok=blok, uredjaj=uredjaj)

    def _citaj(self):
        izlaz = self.proces.stdout
        try:
            while True:
                zaglavlje = izlaz.read(5)
                if len(zaglavlje) < 5:
                    break
                vrsta, duzina = zaglavlje[:1], struct.unpack(">I", zaglavlje[1:])[0]
                podaci = izlaz.read(duzina)
                if vrsta == b"A":
                    self._na_zvuk(self, podaci)
                elif vrsta == b"O":
                    self.otvoren.set()
                elif vrsta == b"E":
                    self.greska = podaci.decode("utf-8", "replace")
        except (OSError, ValueError):
            pass
        izlaz.close()
        self.kraj = True
        if not self._zatvara:
            self._na_prekid(self)

    def zatvori(self):
        """Odmah se vraca; proces je ugasen najkasnije posle roka."""
        if self._zatvara:
            return
        self._zatvara = True
        # Daemon sme: gasenje Diktata zatvara ulaz, pa proces izlazi sam.
        threading.Thread(target=self._ugasi, name="diktat-mikrofon-gasenje", daemon=True).start()

    def _ugasi(self):
        try:
            # Slanje ide van ove niti: pun ulaz zaglavljenog procesa ne sme da
            # odlozi gasenje.
            threading.Thread(target=self._stani, daemon=True).start()
            try:
                self.proces.wait(ROK_GASENJA)
            except subprocess.TimeoutExpired:
                self._ugasi_silom()
            try:
                self.proces.stdin.close()
            except OSError:
                pass
        finally:
            zagrej()

    def _stani(self):
        try:
            self._posalji(radi="stani")
        except (OSError, ValueError):
            pass

    def _ugasi_silom(self):
        pid = self.proces.pid
        self.proces.kill()
        try:
            self.proces.wait(2.0)
            ishod = "ugasen"
        except subprocess.TimeoutExpired:
            ishod = "jos_postoji"
        dnevnik.zapisi("mikrofon_silom", pid=pid, ishod=ishod)
        print(f"[diktat] mikrofon nije stao za {ROK_GASENJA:.0f}s, proces {pid} {ishod}",
              flush=True)


def uzmi() -> Veza:
    """Zagrejan proces ako postoji, inace nov."""
    global _spreman
    with _lock:
        veza, _spreman = _spreman, None
    if veza is not None and veza.ziv:
        return veza
    return Veza()


def zagrej():
    """Pripremi proces za sledece snimanje. Mikrofon ostaje zatvoren."""
    global _spreman
    try:
        with _lock:
            if _spreman is None or not _spreman.ziv:
                _spreman = Veza()
    except OSError as exc:
        print(f"[diktat] pomocni proces mikrofona nije pokrenut: {exc}", flush=True)


def ugasi_spreman():
    global _spreman
    with _lock:
        veza, _spreman = _spreman, None
    if veza is not None:
        veza.proces.kill()
        veza.proces.wait(2.0)
        veza.proces.stdin.close()
        veza.proces.stdout.close()
