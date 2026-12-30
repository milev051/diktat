"""PCM -> Ogg/Opus u hodu, za servise koji primaju kompresovan zvuk (Soniox).

Koder je sistemski (AudioToolbox, preko ctypes), pa nema nove biblioteke ni
`ffmpeg`-a. Ogg omot se pravi ovde: jedna strana po komadu sa mikrofona, da
zvuk ne ceka da se strana napuni. Prevod za Android je `OggOpus.kt`; ako se
omot menja, menja se na oba mesta.

Svaka greska je `OpusGreska`; pozivalac tada prelazi na PCM.
"""

import ctypes
import struct

RATE = 16000
OKVIR = 320              # 20 ms na 16 kHz
BITRATE = 32000          # ~8 puta manje od PCM-a; tacnost je merena na ovome
PRESKOK = 312            # pocetni uzorci koje dekoder odbacuje (48 kHz)


class OpusGreska(Exception):
    pass


# ------------------------------------------------------------------ Ogg omot

def _crc_tabela():
    tabela = []
    for i in range(256):
        r = i << 24
        for _ in range(8):
            r = ((r << 1) ^ 0x04C11DB7) if r & 0x80000000 else r << 1
        tabela.append(r & 0xFFFFFFFF)
    return tabela


_CRC = _crc_tabela()


def _crc(data: bytes) -> int:
    r = 0
    for b in data:
        r = ((r << 8) & 0xFFFFFFFF) ^ _CRC[(r >> 24) ^ b]
    return r


class Ogg:
    """Opus paketi u Ogg strane. Granule se broji u uzorcima na 48 kHz."""

    def __init__(self, serija=1, rate=RATE):
        self._serija = serija
        self._rate = rate
        self._broj = 0
        self._granule = 0

    def _strana(self, paketi, granule, vrsta) -> bytes:
        duzine = bytearray()
        for p in paketi:
            duzine += b"\xff" * (len(p) // 255) + bytes([len(p) % 255])
        if len(duzine) > 255:
            raise OpusGreska("Too many packets for one Ogg page")
        glava = struct.pack("<4sBBqIII", b"OggS", 0, vrsta, granule,
                            self._serija, self._broj, 0)
        strana = glava + bytes([len(duzine)]) + bytes(duzine) + b"".join(paketi)
        self._broj += 1
        return strana[:22] + struct.pack("<I", _crc(strana)) + strana[26:]

    def zaglavlje(self) -> bytes:
        glava = struct.pack("<8sBBHIhB", b"OpusHead", 1, 1, PRESKOK, self._rate, 0, 0)
        ime = b"Diktat"
        oznake = b"OpusTags" + struct.pack("<I", len(ime)) + ime + struct.pack("<I", 0)
        return self._strana([glava], 0, 2) + self._strana([oznake], 0, 0)

    def strana(self, paketi) -> bytes:
        if not paketi:
            return b""
        self._granule += len(paketi) * OKVIR * 48000 // self._rate
        return self._strana(paketi, self._granule, 0)


# --------------------------------------------------------- sistemski koder

class _Opis(ctypes.Structure):
    _fields_ = [("rate", ctypes.c_double)] + [(n, ctypes.c_uint32) for n in (
        "format", "flags", "bajta_paket", "okvira_paket", "bajta_okvir",
        "kanala", "bita", "rezerva")]


class _Bafer(ctypes.Structure):
    _fields_ = [("kanala", ctypes.c_uint32), ("bajta", ctypes.c_uint32),
                ("data", ctypes.c_void_p)]


class _Baferi(ctypes.Structure):
    _fields_ = [("broj", ctypes.c_uint32), ("bafer", _Bafer * 1)]


class _PaketOpis(ctypes.Structure):
    _fields_ = [("pocetak", ctypes.c_int64), ("okvira", ctypes.c_uint32),
                ("bajta", ctypes.c_uint32)]


_ULAZ = ctypes.CFUNCTYPE(
    ctypes.c_int32, ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint32),
    ctypes.POINTER(_Baferi), ctypes.c_void_p, ctypes.c_void_p)
_NEMA_VISE = 1
_LIB = None


def _kod(s: str) -> int:
    return struct.unpack(">I", s.encode("ascii"))[0]


def _lib():
    global _LIB
    if _LIB is None:
        try:
            lib = ctypes.CDLL(
                "/System/Library/Frameworks/AudioToolbox.framework/AudioToolbox")
            lib.AudioConverterNew.argtypes = [
                ctypes.POINTER(_Opis), ctypes.POINTER(_Opis),
                ctypes.POINTER(ctypes.c_void_p)]
            lib.AudioConverterSetProperty.argtypes = [
                ctypes.c_void_p, ctypes.c_uint32, ctypes.c_uint32, ctypes.c_void_p]
            lib.AudioConverterFillComplexBuffer.argtypes = [
                ctypes.c_void_p, _ULAZ, ctypes.c_void_p,
                ctypes.POINTER(ctypes.c_uint32), ctypes.POINTER(_Baferi),
                ctypes.POINTER(_PaketOpis)]
            lib.AudioConverterDispose.argtypes = [ctypes.c_void_p]
        except (OSError, AttributeError) as exc:
            raise OpusGreska(f"AudioToolbox: {exc}") from exc
        _LIB = lib
    return _LIB


class _Sistemski:
    """Paketi od po 20 ms iz PCM-a; ostatak ceka sledeci komad."""

    def __init__(self, rate=RATE):
        self._conv = None
        self._lib = _lib()
        ulaz = _Opis(rate, _kod("lpcm"), 12, 2, 1, 2, 1, 16, 0)
        izlaz = _Opis(rate, _kod("opus"), 0, 0, OKVIR, 0, 1, 0, 0)
        conv = ctypes.c_void_p()
        self._proveri(self._lib.AudioConverterNew(
            ctypes.byref(ulaz), ctypes.byref(izlaz), ctypes.byref(conv)), "otvaranje")
        self._conv = conv
        brzina = ctypes.c_uint32(BITRATE)
        self._proveri(self._lib.AudioConverterSetProperty(
            conv, _kod("brat"), 4, ctypes.byref(brzina)), "protok")
        self._pcm = b""
        self._drzi = None        # bafer mora da zivi dok ga koder cita
        self._cb = _ULAZ(self._daj)
        self._izlaz = ctypes.create_string_buffer(4000)

    @staticmethod
    def _proveri(status, sta):
        if status:
            raise OpusGreska(f"Opus koder, {sta}: {status}")

    def _daj(self, _conv, broj, baferi, _opisi, _ja):
        trazi = broj[0] * 2
        if len(self._pcm) < trazi or not trazi:
            broj[0] = 0
            return _NEMA_VISE
        self._drzi = ctypes.create_string_buffer(self._pcm[:trazi], trazi)
        self._pcm = self._pcm[trazi:]
        b = baferi[0].bafer[0]
        b.data = ctypes.cast(self._drzi, ctypes.c_void_p).value
        b.bajta = trazi
        return 0

    def koduj(self, pcm: bytes) -> list:
        if self._conv is None:
            raise OpusGreska("The encoder is closed")
        self._pcm += pcm
        paketi = []
        while len(self._pcm) >= OKVIR * 2:
            broj = ctypes.c_uint32(1)
            opis = _PaketOpis()
            baferi = _Baferi(1, (_Bafer * 1)(_Bafer(
                1, len(self._izlaz), ctypes.cast(self._izlaz, ctypes.c_void_p).value)))
            status = self._lib.AudioConverterFillComplexBuffer(
                self._conv, self._cb, None, ctypes.byref(broj),
                ctypes.byref(baferi), ctypes.byref(opis))
            if status not in (0, _NEMA_VISE):
                self._proveri(status, "kodiranje")
            if broj.value:
                paketi.append(self._izlaz.raw[opis.pocetak:opis.pocetak + opis.bajta])
            if status == _NEMA_VISE:
                break
        return paketi

    def zatvori(self):
        conv, self._conv = self._conv, None
        if conv is not None:
            self._lib.AudioConverterDispose(conv)


class Tok:
    """Jedan neprekidan Ogg/Opus tok: `dodaj` za svaki komad, `kraj` na Stop."""

    def __init__(self, rate=RATE, koder=None):
        if rate != RATE:
            raise OpusGreska(f"Opus is used only at {RATE} Hz")
        self._koder = (koder or _Sistemski)(rate)
        self._ogg = Ogg(rate=rate)
        self._zaglavlje = self._ogg.zaglavlje()
        self._ulaz = 0           # uzoraka primljeno
        self._izlaz = 0          # uzoraka u paketima

    def dodaj(self, pcm: bytes) -> bytes:
        paketi = self._koder.koduj(pcm)
        self._ulaz += len(pcm) // 2
        self._izlaz += len(paketi) * OKVIR
        # Koder sme da drzi najvise pola sekunde; vise znaci da je stao.
        if self._ulaz - self._izlaz > RATE // 2:
            raise OpusGreska("The Opus encoder returns no audio")
        glava, self._zaglavlje = self._zaglavlje, b""
        delovi = [glava]
        # Strana prima najvise 255 segmenata; 25 paketa je daleko ispod toga.
        for i in range(0, len(paketi), 25):
            delovi.append(self._ogg.strana(paketi[i:i + 25]))
        return b"".join(delovi)

    def kraj(self) -> bytes:
        """Isprazni koder: nedovrsen okvir i kasnjenje kodera, dopunjeni tisinom."""
        fali = -(self._ulaz) % OKVIR
        return self.dodaj(b"\0" * ((fali + 2 * OKVIR) * 2))

    def zatvori(self):
        self._koder.zatvori()
