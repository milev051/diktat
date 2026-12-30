"""Soniox stt-rt-v6: zvuk ide serveru DOK snimanje traje (WebSocket).

Ključ se ne ugrađuje u kod. Traži se redom: `soniox_api_key` u config.json,
pa fajl `~/.config/diktat/soniox_api_key` (chmod 600), da isti fajl korisnik
može da otvori i prepiše ključ u telefon.

Protokol: prva poruka je JSON podešavanje, posle nje binarni komadi zvuka,
a prazna poruka označava kraj zvuka. Server vraća `tokens` (konačne i
privremene) i na kraju `finished: true`.

Zvuk ide kao Ogg/Opus (`opus.py`) kad je `compress_audio` uključen. Ako koder
zakaže ili server odbije format, otvara se nova veza sa PCM-om i ponovo šalje
zvuk od poslednje potvrđene reči, pa se tekst ne gubi. Merenje je u
`docs/kompresija-zvuka.md`.
"""

import json
import threading
import time
from pathlib import Path

from . import audio, opus, potrosnja
from .wsock import WebSocket, WebSocketError, WebSocketTimeout

WS_ENDPOINT = "wss://stt-rt.soniox.com/transcribe-websocket"
MODEL = "stt-rt-v6"
KEY_FILE = Path.home() / ".config" / "diktat" / "soniox_api_key"
# Posle kraja zvuka server obično završi za manje od sekunde.
KRAJ_ROK = 15.0
# Najkraci dozvoljen rok za kraj segmenta posle govora (Soniox: 500-3000).
MAX_ENDPOINT_DELAY_MS = 500
# Prazan prepis kompresovanog zvuka u kome jasno ima govora: proba se PCM.
GOVOR_VRH = 0.10
GOVOR_SEKUNDI = 1.0
# Postaje False kad kompresija zakaže a PCM uspe; važi dok proces radi.
_kompresija_radi = True


class SonioxError(Exception):
    def __init__(self, message, retryable=True):
        super().__init__(message)
        self.retryable = retryable
        # Tekst koji je stigao pre prekida; greška ga nikad ne odbacuje.
        self.delimicno = ""


class _KompresijaPala(Exception):
    """Interni znak: nastavi istim diktatom preko PCM-a."""


class _Pamti:
    """Iterator PCM komada koji čuva zvuk bez potvrđenog prepisa."""

    def __init__(self, komadi, rate):
        self._it = iter(komadi)
        self._bajta_ms = rate * 2 / 1000
        self._zvuk = bytearray()
        self._pocetak = 0            # bajtova već odbačeno
        self._lock = threading.Lock()

    def __iter__(self):
        return self

    def __next__(self):
        komad = next(self._it)
        with self._lock:
            self._zvuk += komad or b""
        return komad

    def potvrdjeno(self, ms):
        """Zvuk pre `ms` ima konačan prepis i više nije potreban."""
        with self._lock:
            visak = self._bajt(ms) - self._pocetak
            if visak > 0:
                self._pocetak += min(visak, len(self._zvuk))
                del self._zvuk[:visak]

    def _bajt(self, ms):
        return int(ms * self._bajta_ms) // 2 * 2

    def ostatak(self) -> bytes:
        with self._lock:
            return bytes(self._zvuk)

    def nastavi(self):
        """Nepotvrđen zvuk u komadima od 100 ms, pa ono što mikrofon još daje."""
        zvuk = self.ostatak()
        korak = self._bajt(100)
        for i in range(0, len(zvuk), korak):
            yield zvuk[i:i + korak]
        yield from self._it


def _granica(konacni):
    """Koliko konačnih tokena ostaje i od koje ms zvuk ide ponovo.

    Poslednja reč se šalje cela iznova ako server nije zatvorio segment
    (`<end>`), jer reč ume da stigne u više tokena.
    """
    if not konacni:
        return 0, 0
    if str(konacni[-1].get("text", "")).startswith("<"):
        # Kontrolni token nosi vreme 0, pa se gledaju samo prave reči.
        return len(konacni), max((t.get("end_ms") or 0 for t in konacni), default=0)
    for i in range(len(konacni) - 1, -1, -1):
        if str(konacni[i].get("text", "")).startswith(" "):
            pocetak = konacni[i].get("start_ms")
            return (i, max(0, pocetak - 100)) if pocetak is not None else (0, 0)
    return 0, 0


def enabled(cfg) -> bool:
    return str(cfg.get("transcription_provider", "")).lower() == "soniox"


def key(cfg) -> str:
    k = (cfg.get("soniox_api_key") or "").strip()
    if not k:
        try:
            k = KEY_FILE.read_text(encoding="utf-8").strip()
        except OSError:
            k = ""
    if not k:
        raise SonioxError("Soniox API key is missing.", retryable=False)
    return k


def setup(cfg, api_key, kompresija=False) -> dict:
    # Ogg nosi broj uzoraka i kanala u svom zaglavlju.
    zvuk = {"audio_format": "ogg"} if kompresija else {
        "audio_format": "pcm_s16le",
        "sample_rate": int(cfg.get("sample_rate", 16000)),
        "num_channels": 1,
    }
    return {
        "api_key": api_key,
        "model": MODEL,
        **zvuk,
        "language_hints": ["sr"],
        "enable_language_identification": False,
        # Na pauzi server odmah proglasi sve konacnim (token <end>), umesto da
        # tekst ceka sledece reci. Opseg 500-3000 ms, podrazumevano 2000 (1.95).
        "enable_endpoint_detection": True,
        "max_endpoint_delay_ms": MAX_ENDPOINT_DELAY_MS,
    }


def _tekst(tokeni) -> str:
    # Kontrolni tokeni (<end>, <fin>) nisu govor.
    return "".join(t.get("text", "") for t in tokeni
                   if not str(t.get("text", "")).startswith("<"))


def _jedna_veza(komadi, cfg, api_key, timeout, on_update, _ws_factory,
                konacni, tok=None, on_potvrdjeno=None) -> str:
    """Jedna WebSocket veza; `tok` je Opus koder ili None za PCM."""
    stanje = {"privremeni": [], "error": None}

    poslato = threading.Event()
    oblik = "pcm" if tok is None else "ogg-opus"

    def prekid(greska):
        # Bez `finished` se zadržava ono što je stiglo, uključujući privremeni rep.
        greska.delimicno = (_tekst(konacni) + _tekst(stanje["privremeni"])).strip()
        return greska

    def prikazi():
        if on_update is None:
            return
        try:
            on_update((_tekst(konacni) + _tekst(stanje["privremeni"])).strip())
        except Exception:
            pass

    try:
        with _ws_factory(WS_ENDPOINT, timeout=timeout) as ws:
            ws.send_json(setup(cfg, api_key, tok is not None))
            ws.set_read_poll_timeout(0.25)

            def citaj():
                rok = None
                try:
                    while True:
                        if poslato.is_set() and rok is None:
                            rok = time.monotonic() + KRAJ_ROK
                        if rok is not None and time.monotonic() > rok:
                            raise SonioxError(
                                f"Soniox did not finish the transcript (no response for {KRAJ_ROK:.0f} s)")
                        try:
                            if not ws.wait_readable(0.3):
                                continue
                            poruka = ws.recv_json()
                        except WebSocketTimeout:
                            continue
                        if poruka is None:
                            # `finished` izlazi iz petlje pre zatvaranja, pa je
                            # ovo uvek prekid, i sa kodom 1000 (1.120). Ranije
                            # je deo teksta prolazio kao ceo diktat.
                            raise SonioxError("Soniox closed the connection before the transcript ended "
                                              f"({ws.close_code or 'no code'})")
                        rok = None          # server još radi; rok ide od poslednje poruke
                        if poruka.get("error_code") or poruka.get("error_message"):
                            kod = poruka.get("error_code")
                            if tok is not None and kod in (400, 415, 422):
                                raise _KompresijaPala(f"server {kod}")
                            raise SonioxError(
                                f"Soniox {kod}: {str(poruka.get('error_message'))[:200]}",
                                retryable=kod not in (400, 401, 402, 403))
                        tokeni = poruka.get("tokens") or []
                        novi = [t for t in tokeni if t.get("is_final")]
                        konacni.extend(novi)
                        if novi and on_potvrdjeno is not None:
                            on_potvrdjeno(_granica(konacni)[1])
                        stanje["privremeni"] = [t for t in tokeni if not t.get("is_final")]
                        if tokeni:
                            prikazi()
                        if poruka.get("finished"):
                            break
                except Exception as exc:
                    stanje["error"] = exc

            citac = threading.Thread(target=citaj, name="soniox-citac", daemon=True)
            citac.start()
            try:
                for komad in komadi:
                    if stanje["error"] is not None:
                        break
                    if komad and tok is not None:
                        komad = tok.dodaj(komad)
                    if komad:
                        ws.send_bytes(komad)
                        potrosnja.zvuk(oblik, len(komad))
                if stanje["error"] is None:
                    if tok is not None:
                        rep = tok.kraj()
                        ws.send_bytes(rep)
                        potrosnja.zvuk(oblik, len(rep))
                    ws.send_text("")
            except (WebSocketError, opus.OpusGreska):
                # Razlog zatvaranja je možda već stigao; daj čitaču da ga vidi.
                # Kod greške kodera ne sme da menja `konacni` posle nastavka.
                poslato.set()
                citac.join(1.0)
                raise
            finally:
                poslato.set()
            citac.join()    # čitač se sam završi najkasnije KRAJ_ROK posle poslednje poruke
    except opus.OpusGreska as exc:
        raise _KompresijaPala(str(exc)) from exc
    except WebSocketError as exc:
        # Server koji odbije format zatvori vezu, pa slanje ume da pukne pre
        # nego što čitač obradi razlog.
        if isinstance(stanje["error"], _KompresijaPala):
            raise stanje["error"] from exc
        raise prekid(SonioxError(f"Soniox: {exc}", exc.retryable)) from exc
    if stanje["error"] is not None:
        if isinstance(stanje["error"], _KompresijaPala):
            raise stanje["error"]
        if isinstance(stanje["error"], SonioxError):
            raise prekid(stanje["error"])
        raise prekid(SonioxError(f"Soniox: {stanje['error']}")) from stanje["error"]
    return _tekst(konacni).strip()


def _otvori_koder(cfg):
    if not _kompresija_radi or not cfg.get("compress_audio", True):
        return None
    try:
        return opus.Tok(int(cfg.get("sample_rate", 16000)))
    except Exception as exc:  # noqa: BLE001 - bez kodera ide PCM
        potrosnja.pad()
        print(f"[diktat] Soniox bez kompresije: {exc}", flush=True)
        return None


def recognize_live_stream(komadi, cfg, timeout=20, on_update=None,
                          _ws_factory=WebSocket) -> str:
    """Šalji komade dok stižu; vrati ceo prepis kad server završi."""
    global _kompresija_radi
    api_key = key(cfg)
    konacni = []
    tok = _otvori_koder(cfg)
    if tok is None:
        return _jedna_veza(komadi, cfg, api_key, timeout, on_update,
                           _ws_factory, konacni)
    rate = int(cfg.get("sample_rate", 16000))
    izvor = _Pamti(komadi, rate)
    try:
        tekst = _jedna_veza(izvor, cfg, api_key, timeout, on_update, _ws_factory,
                            konacni, tok, izvor.potvrdjeno)
        zvuk = izvor.ostatak()
        if tekst or len(zvuk) < GOVOR_SEKUNDI * rate * 2 or audio.peak(zvuk) < GOVOR_VRH:
            return tekst
        razlog = "prazan prepis govora"
    except _KompresijaPala as exc:
        razlog = str(exc)
    finally:
        tok.zatvori()

    potrosnja.pad()
    print(f"[diktat] Soniox: kompresija nije uspela ({razlog}), nastavljam sa PCM", flush=True)
    ostaje, od = _granica(konacni)
    izvor.potvrdjeno(od)
    pre = _tekst(konacni[:ostaje]).strip()

    def spoji(novo):
        return f"{pre} {novo.strip()}".strip()

    prikaz = None if on_update is None else (lambda t: on_update(spoji(t)))
    try:
        tekst = spoji(_jedna_veza(izvor.nastavi(), cfg, api_key, timeout, prikaz,
                                  _ws_factory, []))
    except SonioxError as exc:
        exc.delimicno = spoji(exc.delimicno)
        raise
    # Tek kad PCM uspe zna se da je kriva kompresija, a ne ključ ili mreža.
    if tekst:
        _kompresija_radi = False
    return tekst


def recognize(pcm: bytes, cfg, timeout=60) -> str:
    """Ceo snimak odjednom (npr. prepis sačuvanog snimka)."""
    korak = 3200
    return recognize_live_stream(
        (pcm[i:i + korak] for i in range(0, len(pcm), korak)), cfg, timeout=timeout)
