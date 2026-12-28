"""Snimanje sa mikrofona u 16-bit PCM komadima."""

import queue
import threading
import time

import sounddevice as sd

from . import mikrofon

BLOCK_MS = 100
START_ROK = 1.5

# Koliko se ceka da pomocni proces otvori strim. Sto traje duze gasi se, i
# pokusava se jos jednom u novom procesu.
OTVORI_ROK = 3.0

# PortAudio u ovom procesu sluzi samo za spisak uredjaja u Podesavanjima.
# Mikrofon otvara iskljucivo pomocni proces (`mikrofon.py`, od 1.112).
_pa_lock = threading.Lock()
OSVEZI_ROK = 0.5


class MikrofonOtkazan(RuntimeError):
    """Stop ili otkaz je stigao dok se mikrofon jos otvarao."""


def refresh_devices():
    """Ponovo ucitaj listu audio uredjaja iz sistema.

    PortAudio kesira uredjaje pri inicijalizaciji. Kad se slusalice izvuku ili
    vrate, taj kes zastari i otvaranje strima puca sa "Internal PortAudio error"
    — ili, gore, strim se otvori na uredjaju kog vise nema i ne stigne nijedan
    sempl. Reinicijalizacija traje oko 2ms, pa je jeftino uraditi je i naslepo.
    """
    if not _pa_lock.acquire(timeout=OSVEZI_ROK):
        return False
    try:
        try:
            sd._terminate()
        except Exception:  # noqa: BLE001 - ako vec nije inicijalizovan, svejedno
            pass
        sd._initialize()
        return True
    finally:
        _pa_lock.release()


def current_input_name() -> str:
    try:
        return sd.query_devices(kind="input")["name"]
    except Exception:  # noqa: BLE001
        return "nepoznat"



class Recorder:
    """Otvara mikrofon u pomocnom procesu i izbacuje sirove PCM bajtove kroz `chunks()`."""

    def __init__(self, sample_rate=16000, device=None, max_seconds=290):
        self.sample_rate = sample_rate
        self.device = device
        self.max_seconds = max_seconds
        self._q: queue.Queue = queue.Queue()
        self._stop = threading.Event()
        self._first_chunk = threading.Event()
        self._release_lock = threading.Lock()
        self._veza = None        # pomocni proces koji drzi mikrofon
        self.pukao = False       # proces je stao sam, bez Stop-a
        # Poziv koji kaze da start vise ne vazi (Stop dok se mikrofon otvara).
        self.odustani = None
        self._level = 0.0
        # Postavlja ih app.py; drze se po snimku jer vise sesija moze da tece paralelno.
        self.cancelled = False
        self.zaustavljen = False  # STOP je vec dat; rep jos traje (snimanje.py)
        self.released = False
        self.ticket = 0
        self._tail_timer = None
        self.captured = 0
        self.last_audio_at = 0.0
        self.hit_limit = False   # snimanje prekinuto granicom, ne korisnikom
        # Pauza (1.104): zvuk iz mikrofona se odbacuje vec u callback-u, pa
        # nista od tog dela ne ide ni na mrezu ni u rezervni snimak. Vreme
        # pauze se ne racuna u granicu snimanja.
        self._pauza_od = None
        self._pauza_ukupno = 0.0

    @property
    def pauza(self) -> bool:
        return self._pauza_od is not None

    def postavi_pauzu(self, pauza: bool) -> bool:
        """Ukljuci ili iskljuci pauzu; vrati True ako se stanje promenilo."""
        if bool(pauza) == self.pauza:
            return False
        if pauza:
            self._pauza_od = time.monotonic()
            self._level = 0.0
        else:
            self._pauza_ukupno += time.monotonic() - self._pauza_od
            self._pauza_od = None
        return True

    def pauzirano_sekundi(self) -> float:
        tekuca = time.monotonic() - self._pauza_od if self._pauza_od is not None else 0.0
        return self._pauza_ukupno + tekuca

    # -- blok zvuka iz pomocnog procesa --
    def _callback(self, indata, frames, time_info, status):  # noqa: ARG002
        if self._stop.is_set() or self._pauza_od is not None:
            return
        data = bytes(indata)
        self.captured += len(data)
        if data:
            self.last_audio_at = time.monotonic()
        self._q.put(data)
        self._level = peak(data)
        if data:
            self._first_chunk.set()

    def _na_zvuk(self, veza, data):
        # Zakasneo blok napustenog pokusaja ne sme u ovaj snimak.
        if veza is self._veza:
            self._callback(data, len(data) // 2, None, None)

    def _na_prekid(self, veza):
        if veza is self._veza and not self._stop.is_set():
            self.pukao = True
            self._q.put(None)

    def _zatvori_vezu(self):
        veza, self._veza = self._veza, None
        if veza is not None:
            veza.zatvori()

    def _cekaj(self, veza, dogadjaj, rok, poruka):
        kraj = time.monotonic() + rok
        while not dogadjaj.wait(0.05):
            if self.odustani is not None and self.odustani():
                raise MikrofonOtkazan("Snimanje je zaustavljeno pre početka.")
            if veza.kraj:
                raise RuntimeError(veza.greska or "Mikrofon nije mogao da se otvori.")
            if time.monotonic() > kraj:
                raise RuntimeError(poruka)

    def start(self):
        for attempt in range(2):
            try:
                self._first_chunk.clear()
                self._veza = veza = mikrofon.uzmi()
                veza.snimaj(self.sample_rate, int(self.sample_rate * BLOCK_MS / 1000),
                            self.device, self._na_zvuk, self._na_prekid)
                self._cekaj(veza, veza.otvoren, OTVORI_ROK, "Mikrofon se nije otvorio na vreme.")
                # Otvoren strim nije dokaz da mikrofon daje zvuk. Tajmer se
                # pali tek kad stigne prvi blok, uključujući blok tišine.
                self._cekaj(veza, self._first_chunk, START_ROK,
                            "Mikrofon je otvoren, ali ne šalje zvuk.")
                return
            except Exception as exc:  # noqa: BLE001
                self._zatvori_vezu()
                if attempt or isinstance(exc, MikrofonOtkazan):
                    raise
                # Prekid prvog pokusaja nije prekid snimanja.
                self.pukao = False
                self._q = queue.Queue()
                print("[diktat] mikrofon nije spreman, pokušavam ponovo u novom procesu")

    def stop(self, tail=0.0):
        """Zavrsi snimanje, ali tek posle `tail` sekundi.

        Bez repa se gubi poslednja rec: PortAudio isporucuje zvuk u blokovima
        od BLOCK_MS, pa blok koji je u tom trenutku u letu biva odbacen — a
        korisnik ionako pusta taster tacno na kraju poslednje reci.
        """
        if tail > 0 and not self._stop.is_set():
            if self._tail_timer is None:
                self._tail_timer = threading.Timer(tail, self._finish)
                self._tail_timer.daemon = True
                self._tail_timer.start()
            return
        self._finish()

    def _finish(self):
        self._stop.set()
        self._q.put(None)

    def close(self):
        if self._tail_timer is not None:
            self._tail_timer.cancel()
            self._tail_timer = None
        self._stop.set()
        # Ne ceka: proces se gasi u pozadini, silom ako PortAudio zapne.
        self._zatvori_vezu()

    @property
    def level(self) -> float:
        """Trenutna jacina signala, 0.0-1.0 — za indikator u overlay-u."""
        return self._level

    def chunks(self):
        """Generator PCM bajtova; zavrsava se na stop() ili max_seconds."""
        deadline = time.monotonic() + self.max_seconds
        while True:
            if time.monotonic() > deadline + self.pauzirano_sekundi():
                self.hit_limit = True
                return
            try:
                item = self._q.get(timeout=0.25)
            except queue.Empty:
                if self._stop.is_set():
                    return
                continue
            if item is None:
                return
            yield item


def peak(pcm: bytes) -> float:
    """Priblizan vrh amplitude bez numpy-ja — gleda svaki 16. sempl."""
    if not pcm:
        return 0.0
    top = 0
    for i in range(0, len(pcm) - 1, 32):
        val = int.from_bytes(pcm[i : i + 2], "little", signed=True)
        top = max(top, abs(val))
    return min(1.0, top / 32768.0)


_peak = peak   # stari naziv, koristi se u testovima


class PauseDetector:
    """Prepoznaje pauzu u govoru, sa pragom koji se sam prilagodjava sobi.

    Fiksni prag ne valja: u tihoj sobi je nivo pozadine ~0.01, u bucnoj ~0.08.
    Zato se prati "pod" (najtisi nivo do sada) i pauzom se smatra sve ispod
    `factor` puta tog poda.
    """

    FLOOR_DOWN = 0.30      # pod brzo pada ka novom minimumu
    FLOOR_UP = 0.002       # a vrlo sporo raste, da govor ne podigne prag
    PEAK_DECAY = 0.999     # vrh polako splasnjava
    PEAK_FRACTION = 0.25   # prag nikad iznad ovoga puta vrh

    def __init__(self, pause_seconds=0.7, factor=2.5, floor_min=0.015):
        self.pause_seconds = pause_seconds
        self.factor = factor
        self.floor_min = floor_min
        self.floor = None
        self.peak = None
        self.quiet_for = 0.0
        self.heard_speech = False

    def reset(self):
        self.quiet_for = 0.0
        self.heard_speech = False

    @property
    def threshold(self) -> float:
        base = self.floor if self.floor is not None else 0.0
        low = max(self.floor_min, base * self.factor)
        if self.peak is None:
            return low
        # Bez ove kapice: ako snimanje pocne usred reci, pod se inicijalizuje
        # na nivo govora, prag odleti iznad svega i nijedna pauza se ne prizna.
        return min(low, max(self.floor_min, self.peak * self.PEAK_FRACTION))

    def feed(self, level: float, dt: float) -> bool:
        """Ubaci nivo jednog komada. Vraca True kad pauza dostigne prag."""
        self.peak = level if self.peak is None else max(level, self.peak * self.PEAK_DECAY)

        if self.floor is None:
            self.floor = level
        elif level < self.floor:
            self.floor += (level - self.floor) * self.FLOOR_DOWN
        else:
            self.floor += (level - self.floor) * self.FLOOR_UP

        if level < self.threshold:
            self.quiet_for += dt
        else:
            self.quiet_for = 0.0
            self.heard_speech = True

        # Bez ovoga bi duza tisina okidala u nedogled i slala prazne segmente.
        return self.heard_speech and self.quiet_for >= self.pause_seconds


def input_devices():
    """Imena uredjaja koji mogu da snimaju, bez duplikata."""
    imena = []
    for d in sd.query_devices():
        if d["max_input_channels"] > 0 and d["name"] not in imena:
            imena.append(d["name"])
    return imena


def list_devices():
    return sd.query_devices()


def default_input_name():
    try:
        return sd.query_devices(kind="input")["name"]
    except Exception:  # noqa: BLE001
        return "nepoznat"


# Dozvola za mikrofon; ucitava se jednom i pamti, jer se cita pri svakom
# osvezavanju prozora podesavanja.
_AV_KLASA = None


def _avcapture():
    global _AV_KLASA
    if _AV_KLASA is None:
        import objc

        objc.loadBundle(
            "AVFoundation", globals(),
            bundle_path="/System/Library/Frameworks/AVFoundation.framework",
        )
        _AV_KLASA = objc.lookUpClass("AVCaptureDevice")
    return _AV_KLASA


def microphone_granted() -> bool:
    """Da li sistem dozvoljava snimanje.

    Nepoznato se racuna kao dozvoljeno: status 0 znaci da korisnik jos nije ni
    pitan, a to pitanje postavlja sam sistem pri prvom diktatu. Odbijeno (2) i
    ograniceno (1) su jedini slucajevi u kojima korisnik mora u Podesavanja.
    """
    try:
        return int(_avcapture().authorizationStatusForMediaType_("soun")) not in (1, 2)
    except Exception:  # noqa: BLE001 — bez AVFoundation radimo kao i pre
        return True
