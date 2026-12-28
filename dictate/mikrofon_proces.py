"""Pomocni proces koji jedini otvara mikrofon (od 1.112).

Pokrece ga `mikrofon.py`, jedan proces po snimanju. PortAudio na macOS-u ume
da zapne u `Pa_StopStream` i vise se ne vrati; nit u tom pozivu ne moze da se
prekine, a proces moze da se ugasi. Zato ovde nema nicega osim zvuka.

Ulaz (stdin), po jedan JSON u redu:
  {"radi": "snimaj", "rate": 16000, "blok": 1600, "uredjaj": null}
  {"radi": "stani"}
Kraj ulaza znaci da je Diktat ugasen: proces izlazi odmah, i kad zvuk visi.

Izlaz (stdout): 1 bajt vrste, 4 bajta duzine (big endian), pa sadrzaj.
  O  strim je otvoren     A  PCM blok     E  tekst greske
"""

import json
import os
import queue
import struct
import sys
import threading


def main():
    # Biblioteka koja nesto ispise na stdout ne sme da pokvari tok zvuka.
    izlaz = os.fdopen(os.dup(1), "wb")
    os.dup2(2, 1)
    komande: queue.Queue = queue.Queue()
    za_slanje: queue.SimpleQueue = queue.SimpleQueue()

    def citaj():
        try:
            for red in sys.stdin.buffer:
                komande.put(json.loads(red))
        finally:
            os._exit(0)

    def pisi():
        try:
            while True:
                stavka = za_slanje.get()
                if stavka is None:
                    return
                vrsta, podaci = stavka
                izlaz.write(vrsta + struct.pack(">I", len(podaci)) + podaci)
                izlaz.flush()
        except OSError:
            os._exit(0)

    threading.Thread(target=citaj, daemon=True).start()
    pisac = threading.Thread(target=pisi, daemon=True)
    pisac.start()

    kod = 0
    try:
        # Uvoz inicijalizuje PortAudio; proces ceka zagrejan, pa ovo ne kasni start.
        import sounddevice as sd

        zahtev = komande.get()
        if zahtev.get("radi") == "snimaj":
            _snimaj(sd, zahtev, komande, za_slanje)
    except Exception as exc:  # noqa: BLE001 - razlog ide Diktatu, ne u stek
        kod = 1
        za_slanje.put((b"E", str(exc).encode("utf-8", "replace")))
    za_slanje.put(None)
    pisac.join(1.0)
    # Bez `atexit`: sounddevice tada zove Pa_Terminate, koji ume da zapne.
    os._exit(kod)


def _snimaj(sd, zahtev, komande, za_slanje):
    # Zagrejan proces je mozda stariji od poslednje promene slusalica, a
    # PortAudio pamti uredjaje od inicijalizacije (~2 ms za novu).
    try:
        sd._terminate()
    except Exception:  # noqa: BLE001
        pass
    sd._initialize()

    uredjaj = zahtev.get("uredjaj")
    if uredjaj:
        # Pamti se ime, ne indeks; ako ga nema, ide sistemski mikrofon.
        try:
            sd.query_devices(uredjaj, "input")
        except Exception:  # noqa: BLE001
            print(f"[diktat] mikrofon {uredjaj!r} nije nadjen, koristim sistemski",
                  file=sys.stderr, flush=True)
            uredjaj = None

    strim = sd.RawInputStream(
        samplerate=zahtev["rate"], blocksize=zahtev["blok"], device=uredjaj or None,
        channels=1, dtype="int16",
        callback=lambda ulaz, *_: za_slanje.put((b"A", bytes(ulaz))),
    )
    strim.start()
    za_slanje.put((b"O", b""))
    komande.get()          # bilo koja sledeca komanda je „stani"
    strim.stop()           # ovde ume da zapne; Diktat tada gasi ceo proces
    strim.close()


if __name__ == "__main__":
    main()
