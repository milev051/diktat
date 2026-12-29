"""Koliko je zvuka stvarno poslato po diktatu (1.118).

Na kraju svake sesije u `dnevnik.log` ide jedan red `zvuk …`, i kad se sesija
završi greškom ili otkazom. Samo brojevi i nazivi: bez teksta, zvuka i ključeva.

Brojač se vezuje za nit sesije (`uz`), a pune ga utičnica i HTTP slanje, pa
servisi ne moraju da ga prosleđuju kroz sve funkcije. Bez brojača (test, provera
ključa) pozivi ne rade ništa. Polja su opisana u `docs/potrosnja-zvuka.md`.

Isto na telefonu: `Potrosnja.kt`.
"""

import contextlib
import threading

from . import dnevnik

_nit = threading.local()


class Brojac:
    """Zbir svih pokušaja jedne sesije. Red se upiše jednom, kad svi završe."""

    def __init__(self, sesija, servis, vrsta="diktat", rate=16000):
        self.sesija, self.servis, self.vrsta, self.rate = sesija, servis, vrsta, rate
        self.pcm = self.kodirano = self.ukupno = self.veza = self.padova = 0
        self.formati, self.ishod = [], "ok"
        self._drze = 1              # sama sesija; delovi (Google) dodaju svoje
        self._lock = threading.Lock()

    def zvuk(self, format, bajtova):
        """Zvuk u obliku u kom ide servisu, pre base64 i omota poruke."""
        with self._lock:
            self.kodirano += bajtova
            if bajtova and format not in self.formati:
                self.formati.append(format)

    def poslato(self, bajtova):
        with self._lock:
            self.ukupno += bajtova

    def nova_veza(self):
        with self._lock:
            self.veza += 1

    def pad(self):
        with self._lock:
            self.padova += 1

    def zadrzi(self):
        with self._lock:
            self._drze += 1

    def pusti(self):
        with self._lock:
            self._drze -= 1
            if self._drze != 0:
                return
        self._zapisi()

    def zavrsi(self, ishod, pcm):
        """Kraj sesije; `pcm` je broj bajtova koje je dao mikrofon."""
        self.ishod, self.pcm = ishod, pcm
        self.pusti()

    def _zapisi(self):
        try:
            dnevnik.zapisi(
                "zvuk", sesija="-" if self.sesija is None else self.sesija,
                vrsta=self.vrsta, servis=self.servis, ishod=self.ishod,
                trajanje=f"{self.pcm / 2 / self.rate:.1f}s",
                format="+".join(self.formati) or "-", pcm=self.pcm,
                kodirano=self.kodirano, poslato=self.ukupno, veza=self.veza,
                pad=self.padova)
        except Exception:  # noqa: BLE001 - merenje ne sme da obori diktat
            pass


def tekuci():
    return getattr(_nit, "brojac", None)


@contextlib.contextmanager
def uz(brojac):
    """Sve što ova nit pošalje broji se u `brojac`."""
    pre = tekuci()
    _nit.brojac = brojac
    try:
        yield brojac
    finally:
        _nit.brojac = pre


def izmeri(sesija, servis, vrsta, pcm, rate, posao):
    """Prepis gotovog snimka kao zaseban red (rezervni i sačuvan snimak)."""
    b = Brojac(sesija, servis, vrsta, rate)
    ishod = "greska"
    try:
        with uz(b):
            rezultat = posao()
        ishod = "ok"
        return rezultat
    finally:
        b.zavrsi(ishod, len(pcm))


def zvuk(format, bajtova):
    b = tekuci()
    if b is not None:
        b.zvuk(format, bajtova)


def pad():
    b = tekuci()
    if b is not None:
        b.pad()


def http(format, zvuka, telo):
    """Jedan HTTP zahtev koji je stigao do servisa."""
    b = tekuci()
    if b is not None:
        b.nova_veza()
        b.zvuk(format, zvuka)
        b.poslato(telo)


def servis(cfg) -> str:
    return str(cfg.get("transcription_provider") or "google").lower()
