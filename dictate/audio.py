"""Snimanje sa mikrofona u 16-bit PCM komadima."""

import queue
import threading
import time

import sounddevice as sd

BLOCK_MS = 100
START_ROK = 1.5

_pa_lock = threading.Lock()
_active_recorders = set()
# Brava za PortAudio se nikad ne ceka bez roka (1.96). Zatvaranje strima na
# macOS-u ume da zapne u CoreAudio-u; ranije je tada sledeci start cekao bravu
# zauvek (i to pod katancem sesije), pa se Diktat vise nije mogao ukljuciti.
OSVEZI_ROK = 0.5
OTVORI_ROK = 3.0


class MikrofonZauzet(RuntimeError):
    """Prethodni strim se jos zatvara; novi ne sme da ceka bez kraja."""


def refresh_devices():
    """Ponovo ucitaj listu audio uredjaja iz sistema.

    PortAudio kesira uredjaje pri inicijalizaciji. Kad se slusalice izvuku ili
    vrate, taj kes zastari i otvaranje strima puca sa "Internal PortAudio error"
    — ili, gore, strim se otvori na uredjaju kog vise nema i ne stigne nijedan
    sempl. Reinicijalizacija traje oko 2ms, pa je jeftino uraditi je i naslepo.
    """
    if not _pa_lock.acquire(timeout=OSVEZI_ROK):
        # Neko drugi otvara strim; osvezavanje je samo pomoc, ne sme da ceka.
        return False
    try:
        # Istorija prethodnog diktata osvežava Podešavanja i dok sledeći
        # već snima. PortAudio terminate tada bi ugasio novi mikrofon.
        if _active_recorders:
            return False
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
    """Otvara mikrofon i izbacuje sirove PCM bajtove kroz `chunks()`."""

    def __init__(self, sample_rate=16000, device=None, max_seconds=290):
        self.sample_rate = sample_rate
        self.device = device
        self.max_seconds = max_seconds
        self._q: queue.Queue = queue.Queue()
        self._stop = threading.Event()
        self._first_chunk = threading.Event()
        self._release_lock = threading.Lock()
        self._stream = None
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

    # -- unutrasnji callback iz PortAudio niti --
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

    def _resolve_device(self):
        """Uredjaj se pamti po IMENU, ne po indeksu — indeksi se pomeraju cim
        se nesto prikljuci ili iskljuci, pa bi zapamceni broj pokazivao na
        pogresan mikrofon. Ako imena nema, vracamo se na sistemski."""
        if not self.device:
            return None
        try:
            sd.query_devices(self.device, "input")
            return self.device
        except Exception:  # noqa: BLE001
            print(f"[diktat] mikrofon {self.device!r} nije nadjen, koristim sistemski")
            return None

    def _open(self):
        blocksize = int(self.sample_rate * BLOCK_MS / 1000)
        if not _pa_lock.acquire(timeout=OTVORI_ROK):
            raise MikrofonZauzet("Mikrofon se još zatvara posle prethodnog diktata.")
        try:
            self._stream = sd.RawInputStream(
                samplerate=self.sample_rate,
                blocksize=blocksize,
                device=self._resolve_device(),
                channels=1,
                dtype="int16",
                callback=self._callback,
            )
            _active_recorders.add(self)
            self._stream.start()
        finally:
            _pa_lock.release()

    def _close_stream(self):
        # Zatvaranje ide VAN brave (1.96): ako CoreAudio zapne u stop(), drzi
        # samo ovu nit. Dok strim stoji u `_active_recorders`, refresh_devices
        # ne radi terminate, pa ga niko ne gasi ispod nas.
        stream, self._stream = self._stream, None
        try:
            if stream is not None:
                try:
                    stream.stop()
                finally:
                    stream.close()
        finally:
            _active_recorders.discard(self)

    def start(self):
        for attempt in range(2):
            try:
                self._first_chunk.clear()
                self._open()
                # Otvoren strim nije dokaz da mikrofon daje zvuk. Tajmer se
                # pali tek kad stigne prvi blok, uključujući blok tišine.
                if not self._first_chunk.wait(START_ROK):
                    raise RuntimeError("Mikrofon je otvoren, ali ne šalje zvuk.")
                return
            except MikrofonZauzet:
                raise
            except Exception:  # noqa: BLE001
                try:
                    self._close_stream()
                except Exception:
                    pass
                if attempt:
                    raise
                print("[diktat] mikrofon nije spreman, osvežavam uređaje i pokušavam ponovo")
                refresh_devices()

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
        try:
            self._close_stream()
        except Exception:  # noqa: BLE001 - zatvaranje ne sme da obori sesiju
            pass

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
