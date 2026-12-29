"""Merenje: PCM naspram kompresije, pravim pozivima i kodom aplikacije.

    .venv/bin/python alati/meri_kompresiju.py snimak.pcm referenca.txt [ponavljanja] [servisi]

`snimak.pcm` je 16 kHz mono s16le probni govor (npr. `say -v Lana`), nikad
snimak korisnika. Spora veza je lokalni posrednik samo za ove pozive; mreza
racunara se ne menja. Kljucevi se ne ispisuju.
"""

import json
import os
import queue
import re
import socket
import statistics
import sys
import threading
import time

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from dictate import geministt, sonioxstt, webstt, wsock  # noqa: E402

CFG = os.path.expanduser("~/Library/Application Support/Diktat/app/config.json")
# ime -> (bita/s ka serveru, dodatno kasnjenje u jednom smeru, s)
MREZE = {"normalna": (None, 0.0), "1 Mb/s": (1_000_000, 0.04), "200 kb/s": (200_000, 0.1)}
_nit = threading.local()
_pravo = socket.create_connection


def _cev(ulaz, izlaz, brzina, kasni, brojac):
    red = queue.Queue(maxsize=24)          # ~35 KB, kao bafer modema

    def salji():
        while True:
            kad, data = red.get()
            time.sleep(max(0, kad - time.monotonic()))
            if data is None:
                break
            try:
                izlaz.sendall(data)
            except OSError:
                break
        try:
            izlaz.shutdown(socket.SHUT_WR)
        except OSError:
            pass

    threading.Thread(target=salji, daemon=True).start()
    slobodno = 0.0
    while True:
        try:
            data = ulaz.recv(1460)
        except OSError:
            data = b""
        slobodno = max(slobodno, time.monotonic())
        if data and brzina:
            slobodno += len(data) * 8 / brzina
        brojac[0] += len(data)
        red.put((slobodno + kasni, data or None))
        if not data:
            return


def _veza(adresa, timeout=None, *_, **__):
    mreza = getattr(_nit, "mreza", None)
    if mreza is None:
        return _pravo(adresa, timeout)
    brzina, kasni = mreza
    server = _pravo(adresa, 10)
    server.settimeout(None)
    server.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    # Prava TCP veza na ovom racunaru, sa malim baferima da slanje stvarno ceka.
    with socket.socket() as uho:
        uho.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 8192)
        uho.bind(("127.0.0.1", 0))
        uho.listen(1)
        a = socket.socket()
        a.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 8192)
        a.connect(uho.getsockname())
        b, _od = uho.accept()
    threading.Thread(target=_cev, args=(b, server, brzina, kasni, _nit.gore), daemon=True).start()
    threading.Thread(target=_cev, args=(server, b, None, kasni, [0]), daemon=True).start()
    a.settimeout(timeout)
    return a


class _Socket:
    """Modul `socket` za wsock, samo sa zamenjenim otvaranjem veze."""
    create_connection = staticmethod(_veza)

    def __getattr__(self, ime):
        return getattr(socket, ime)


wsock.socket = _Socket()


def reci(t):
    t = geministt.openai_mod.to_latin(t).lower().replace("deset", "10")
    return re.findall(r"\w+", t)


def greske(ref, hip):
    a, b = reci(ref), reci(hip)
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        pre, d[0] = d[0], i
        for j, y in enumerate(b, 1):
            pre, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, pre + (x != y))
    return d[-1], len(a)


def jedan(servis, kompresija, mreza, pcm, ref, cfg):
    cfg = dict(cfg, compress_audio=kompresija)
    _nit.mreza, _nit.gore = MREZE[mreza], [0]
    t0 = time.monotonic()
    ishod = {"prvi": None, "poslednji": None, "stop": None}

    def komadi():
        for n, i in enumerate(range(0, len(pcm), 3200), 1):
            time.sleep(max(0, t0 + n * 0.1 - time.monotonic()))
            yield pcm[i:i + 3200]
        ishod["stop"] = t0 + len(pcm) / 32000

    def tekst(t):
        if t:
            ishod["prvi"] = ishod["prvi"] or time.monotonic()
            if t != ishod.get("t"):
                ishod["t"], ishod["poslednji"] = t, time.monotonic()

    put = sonioxstt if servis == "soniox" else geministt
    konacno = put.recognize_live_stream(komadi(), cfg, timeout=30, on_update=tekst)
    kraj = time.monotonic()
    g, n = greske(ref, konacno)
    return {"prvi": ishod["prvi"] - t0, "stop_kraj": kraj - ishod["stop"],
            "stop_tekst": ishod["poslednji"] - ishod["stop"], "bajta": _nit.gore[0],
            "gresaka": g, "reci": n}


def main():
    pcm = open(sys.argv[1], "rb").read()
    ref = open(sys.argv[2], encoding="utf-8").read()
    n = int(sys.argv[3]) if len(sys.argv) > 3 else 3
    servisi = (sys.argv[4] if len(sys.argv) > 4 else "soniox").split(",")
    cfg = json.load(open(CFG))
    zadaci = [(s, k, m) for s in servisi for m in MREZE
              for k in ((False, True) if s == "soniox" else (False,))]
    rez = {z: [] for z in zadaci}

    def radi(z):
        try:
            rez[z].append(jedan(*z, pcm, ref, cfg))
        except Exception as exc:  # noqa: BLE001
            rez[z].append({"greska": f"{type(exc).__name__}: {str(exc)[:120]}"})

    for _ in range(n):
        niti = [threading.Thread(target=radi, args=(z,)) for z in zadaci]
        for t in niti:
            t.start()
        for t in niti:
            t.join()
    print("servis | zvuk | mreza | n | prvi tekst s | Stop->poslednji tekst s | "
          "Stop->gotovo s (min-max) | KB | gresaka/reci")
    for z, l in rez.items():
        ok = [x for x in l if "greska" not in x]
        lose = [x["greska"] for x in l if "greska" in x]
        if ok:
            sr = lambda k: statistics.median(x[k] for x in ok)  # noqa: E731
            kr = [x["stop_kraj"] for x in ok]
            print(f"{z[0]} | {'Opus' if z[1] else 'PCM'} | {z[2]} | {len(ok)} | "
                  f"{sr('prvi'):.2f} | {sr('stop_tekst'):.2f} | {sr('stop_kraj'):.2f} "
                  f"({min(kr):.2f}-{max(kr):.2f}) | {sr('bajta') / 1024:.0f} | "
                  f"{sum(x['gresaka'] for x in ok)}/{sum(x['reci'] for x in ok)}")
        for g in lose:
            print(f"{z[0]} | {'Opus' if z[1] else 'PCM'} | {z[2]} | GRESKA {g}")


if __name__ == "__main__":
    main()
