"""`gemini-transcribe-live-1` kao izvor transkripcije, preko Live API-ja.

Gemini 3.5 Transcribe Live je uklonjen u 1.107; stari izbori u config.json
(`gemini_live_1`) se prevode na jedini Gemini izvor `gemini_live`.

Zašto baš Live varijanta, a ne obična: besplatne kvote (AI Studio → Rate Limit,
28.08.2026) su obični transcribe **3 u minuti / 25 dnevno**, a Live
**bez granice** (20K tokena u minuti, što je oko
800s zvuka — diktat to ne dostiže). Dvadeset pet dnevno ne znači ništa za
svakodnevni rad, pa obična varijanta nije ni ostala u aplikaciji.

Zvuk se šalje tokom snimanja. Opcioni živi režim čita rezultate paralelno;
potvrđene celine može da upisuje u aktivno polje pre završetka snimanja.

Prednost nad besplatnim Web Speech endpointom: prima do sat vremena po zahtevu
(Web Speech ~30s), podržava `sr-RS`, i dobija `vocabulary` kao biasovanje —
a baš na skraćenicama i stranim nazivima Web Speech najviše greši.

Ključ je isti `polish_api_key` iz AI Studio — ne pravi se drugi ključ za istu
uslugu.
"""

import base64
import json
import threading
import time
import urllib.error
import urllib.request

from . import abbrev, nastavak, potrosnja, webstt
from . import openai as openai_mod
from .wsock import WebSocket, WebSocketError, WebSocketTimeout

WS_ENDPOINT = (
    "wss://generativelanguage.googleapis.com/ws/"
    "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
)

LIVE_MODEL = "gemini-transcribe-live-1"
# "gemini_live" je jedini Gemini izvor. "gemini_live_1" je naziv iz 1.106,
# kad su postojala dva modela; config.py ga prevodi, a ovde ostaje da i
# neprevedena podešavanja dobiju isti model.
LIVE_MODELS = {
    "gemini_live": LIVE_MODEL,
    "gemini_live_1": LIVE_MODEL,
}

USER_AGENT = "Diktat/1.0"
MIN_AUDIO_BYTES = 6400          # 0.2 s mono PCM-a na 16 kHz
MAX_VOCABULARY = 1000           # granica koju endpoint objavljuje
RETRY_WAIT = 1.0
MAX_RETRIES = 2
# Live API traži komade od ~100ms; veći komad kasni, manji troši okvire uzalud.
LIVE_CHUNK_MS = 100
# Rep tišine bez kog se POSLEDNJA izgovorena celina nikad ne finalizuje.
# Izmereno na snimku od 19s sa dve pauze: bez repa stignu 2 od 3 konačna
# prepisa, sa 2s tišine sva 3. Zvuk se šalje punom brzinom — slanje u realnom
# tempu daje isti rezultat, a traje 28.7s umesto 11.5s.
LIVE_TAIL_SILENCE = 2.0
# Posle zvuka server ne zatvara vezu: šalje prazne poruke dok radi, pa stane.
# Tišina je zato jedini znak da je gotov — i to je JEDINO što se još čeka:
# izmereno, poslednji prepis stigne 0.5s posle Stop-a bez obzira na dužinu
# diktata, pa je sve preko toga bila naša tempirana pauza.
#
# Dve strpljivosti, jer nisu isti slučajevi:
#   `IDLE`  — celina je započeta a nije finalizovana; prekid bi je odsekao,
#             pa se čeka dugo (razmaci dok server radi idu do ~1.4s).
#   `QUIET` — poslednja celina je finalizovana i ništa novo nije počelo;
#             tada tišina stvarno znači kraj i nema šta da se izgubi.
# Izmereno (strim, snimci koji staju usred govora, 8.5s i 26.6s): ni na 0.8s se
# ne izgubi nijedna celina — server je stigao dok se šalje rep. Ukupno čekanje
# posle Stop-a pada sa 3.5s na 1.5s. Rizičan slučaj (celina u letu) pokriva
# `IDLE`, pa `QUIET` sme da bude kratak.
#
# Najveći razmak između poruka posle Stop-a je 0.47s u strim režimu (u batch
# režimu je 1.4s, jer server tamo pacira sam sebe kroz nagomilan zvuk) — 1.0s
# je dakle dvostruka rezerva. Tok se uvek završava istim obrascem:
# `… FINAL → generationComplete → prazno →` tišina. `turnComplete` NE postoji,
# pa čistog signala za kraj nema; tišina je jedino što ga označava.
LIVE_IDLE_SECONDS = 3.0
LIVE_QUIET_SECONDS = 1.0
# Dok ne stigne NIJEDNA poruka sa prepisom, sekunda tisine jos ne znaci kraj:
# LIVE_QUIET_SECONDS je mereno za tisinu POSLE poslednje celine. Na snimak bez
# govora server ne vrati nista ni za 10 s (izmereno 22.09.2026. na tri takva),
# pa se tada ceka ovoliko i odustaje; da li je bilo govora presudjuje app.py.
LIVE_FIRST_SECONDS = 4.0
# Server ume da zatvori Live vezu usred diktata (12.12.2026, sesija 32 na Macu:
# „This model is currently experiencing high demand" posle 9 s snimanja), a
# posle ~10 min šalje `goAway` i zatvara vezu. Tada se otvara nova veza i
# nastavlja sa zvukom koji mikrofon još daje; već prepoznat tekst ostaje ispred.
# Brojač se vraća na nulu čim nova veza vrati tekst, pa dug diktat sme da se
# obnovi više puta, a server koji odbija svaku vezu se ne pokušava beskonačno.
LIVE_MAX_OBNOVA = 3
LIVE_OBNOVA_PAUZA = 0.5
# Zvuk poslat posle poslednje promene teksta šalje se ponovo novoj vezi:
# server ga je primio, ali prepis nije stigao. Preklop pokriva kašnjenje
# međurezultata za zvukom (~0.5-1 s); ponovljene reči skida `nastavak.spoji`.
LIVE_PONOVI_SEKUNDI = 120
LIVE_PREKLOP = 1.5
# Zastoj bez zatvaranja veze: toliko sekundi bez ijedne poruke servera, dok je
# poslato bar `LIVE_ZASTOJ_GLAS` sekundi govora. Međurezultati inače stižu
# svakih ~0.5 s dok se govori (Diktat-live.log, 05.10.2026), ali ume i da
# preskoči međurezultate do pauze; 10 s bez ičega uz 5 s govora je zastoj.
# Lažna uzbuna ne gubi ništa: nova veza dobija sav nepotvrđen zvuk.
# Tišina se ne računa: tada server i treba da ćuti.
LIVE_ZASTOJ = 10.0
LIVE_ZASTOJ_GLAS = 5.0
PRAG_GLASA = 0.03          # isto kao rezerva.PRAG_TISINE


class GeminiSttError(Exception):
    """Greška poziva; `retryable` znači da drugi pokušaj ima smisla."""

    def __init__(self, message, retryable=False, delimicno=""):
        super().__init__(message)
        self.retryable = retryable
        # Tekst koji je već stigao pre greške (potvrđene celine i poslednji
        # međurezultat). Greška ga nikad ne sme odbaciti.
        self.delimicno = delimicno
        # Samo potvrđene celine i zvuk posle njih, za obnovu veze.
        self.potvrdjeno = delimicno
        self.nepotvrdjen_zvuk = b""


def _spoji(*delovi) -> str:
    return " ".join(d.strip() for d in delovi if d and d.strip()).strip()


class _Izvor:
    """Iterator komada koji pamti da je mikrofon stao.

    Posle prekida veze isti iterator nastavlja u novoj vezi; `iscrpljen`
    kaže da li je snimanje već gotovo, pa obnova nema smisla.
    """

    def __init__(self, komadi):
        self._it = iter(komadi)
        self._vraceno = []
        self.iscrpljen = False

    def __iter__(self):
        return self

    def vrati(self, komad: bytes, napred=False):
        """Zvuk koji pala veza nije preuzela ide prvi u sledeću vezu."""
        if komad:
            if napred:
                self._vraceno.insert(0, komad)
            else:
                self._vraceno.append(komad)

    @property
    def ima_zvuka(self) -> bool:
        return bool(self._vraceno) or not self.iscrpljen

    def __next__(self):
        if self._vraceno:
            return self._vraceno.pop(0)
        try:
            return next(self._it)
        except StopIteration:
            self.iscrpljen = True
            raise


def is_gemini_provider(name: str) -> bool:
    """Da li je naziv jedan od Gemini Transcribe Live provajdera."""
    return str(name or "").lower() in LIVE_MODELS


def enabled(cfg) -> bool:
    """Da li je Gemini Transcribe Live izabran kao izvor transkripcije."""
    return is_gemini_provider(provider(cfg))


def provider(cfg) -> str:
    return str(cfg.get("transcription_provider", "google")).lower()


def model_for(cfg=None) -> str:
    if cfg is None:
        return LIVE_MODEL
    return LIVE_MODELS.get(provider(cfg), LIVE_MODEL)


def _key(cfg) -> str:
    key = (cfg.get("polish_api_key") or "").strip()
    if not key:
        raise GeminiSttError(
            "Gemini API key is missing. Add it in Settings.", retryable=False
        )
    return key


def vocabulary(cfg) -> list[str]:
    """Pojmovi na kojima prepoznavanje inače greši — isti spisak koji ide i
    modelu uz snimak. Prazni i dupli se izbacuju, poslednji red pobeđuje."""
    sirovo = str(cfg.get("vocabulary") or "")
    pojmovi = []
    for deo in sirovo.replace("\n", ",").split(","):
        deo = deo.strip()
        if deo and deo not in pojmovi:
            pojmovi.append(deo)
    return pojmovi[:MAX_VOCABULARY]


def _language_codes(cfg) -> list[str]:
    """Uvek samo srpski.

    Prazan `languageCodes` na Live API-ju znaci automatsko prepoznavanje,
    ukljucujuci mesavinu jezika (dokumentacija, 26.08.2026). Jedan kod je i
    dalje nagovestaj, ne brava, ali prazno ili drugi kod je ono sto model
    odvede na engleski uz srpski ili ruski. Vrednost iz podesavanja se ne
    cita: izbor jezika je uklonjen, a zateceni kod ne sme da se vrati.
    """
    del cfg
    return ["sr-RS"]


def post_process(text: str, cfg) -> str:
    """Ista lokalna pravila kao za OpenAI: model vraća sređen tekst, pa se
    interpunkcija i velika slova diraju samo ako podešavanja to traže."""
    text = (text or "").strip()
    if not text:
        return text
    # Endpoint za `sr-RS` vraća ćirilicu, i to nedosledno — izmereno u istom
    # diktatu i „тест тест" i „Test test". Projekat je latinični (Android isto),
    # pa se pismo poravnava pre svega ostalog.
    text = openai_mod.to_latin(text)
    text = webstt.join_thousands(text)
    text = "\n".join(webstt.interpunkcija(red, cfg) for red in text.split("\n"))
    if cfg.get("lowercase", True):
        text = text.lower()
    else:
        text = webstt.capitalize_sentences(text)
    if cfg.get("abbreviations", True):
        rules = abbrev.parse(cfg.get("abbreviation_rules") or abbrev.default_text())
        text = abbrev.apply(text, rules)
    if cfg.get("ascii_diacritics", False):
        text = webstt.to_ascii(text)
    return text


# ---------------------------------------------------------------- Live (WSS)

def _live_setup(cfg) -> dict:
    return {"setup": {
        "model": f"models/{model_for(cfg)}",
        "generationConfig": {"responseModalities": ["TEXT"]},
        "inputAudioTranscription": {"languageCodes": _language_codes(cfg)},
    }}


def _live_text(poruka: dict) -> str:
    """KONAČAN prepis jedne izgovorene celine, ili prazno.

    Endpoint polje zove i `inputTranscription` i `input_transcription` — zavisi
    od verzije, pa se gleda oboje.
    """
    sadrzaj = poruka.get("serverContent") or poruka.get("server_content") or {}
    for ime in ("inputTranscription", "input_transcription"):
        deo = sadrzaj.get(ime)
        if isinstance(deo, dict) and deo.get("text"):
            return deo["text"]
    return ""


def _live_interim(poruka: dict) -> str:
    """Međurezultat — koristi se SAMO ako celina nikad ne dobije konačan prepis.

    Endpoint ume da ostavi poslednju celinu nedovršenu; tada je pola prepisa
    bolje nego ništa. Inače se međurezultati preskaču, jer bi udvojili reči.
    """
    sadrzaj = poruka.get("serverContent") or poruka.get("server_content") or {}
    for ime in ("interimInputTranscription", "interim_input_transcription"):
        deo = sadrzaj.get(ime)
        if isinstance(deo, dict) and deo.get("text"):
            return deo["text"]
    return ""


def _zatvoreno(ws) -> str:
    """Razlog iz CLOSE okvira; bez njega otkaz izgleda kao nasumičan prekid."""
    if ws.close_reason:
        return f"Gemini Transcribe Live: {ws.close_reason}"
    if ws.close_code:
        return f"Gemini Transcribe Live: connection closed ({ws.close_code})"
    return "Gemini Transcribe Live: connection closed without a response"


def _prolazno(ws) -> bool:
    """Pogrešan ključ i odbijen zahtev se ne ponavljaju; ostalo se ponavlja.

    1007 (neispravan podatak) nosi i „API key not valid" i pogrešan `setup` —
    oba su naša greška, drugi pokušaj bi dao isto.
    """
    if ws.close_code == 1007:
        return False
    return "api key" not in (ws.close_reason or "").lower()


def recognize_live(pcm: bytes, cfg, timeout=180) -> str:
    """Prepiši gotov snimak — zvuk se šalje odjednom, posle Stop-a."""
    return recognize_stream([pcm], cfg, timeout=timeout)


def recognize_stream(komadi, cfg, timeout=180, on_update=None,
                     on_final=None, on_interim=None, on_diagnostic=None) -> str:
    """Isto, ali zvuk stiže IZ GENERATORA — dok korisnik još priča.

    Ovo je jedini način da se ukloni čekanje na kraju. Izmereno na 64.7s zvuka:
    kad se sve pošalje posle Stop-a, čeka se **15.6s**; kad se šalje u toku
    snimanja, čeka se **0.0s** — server stiže u realnom vremenu, pa je prepis
    gotov u trenutku kad pustiš taster. Broj prepoznatih celina je isti (11).

    `komadi` je bilo koji iterator PCM komada; lista sa jednim elementom daje
    staro ponašanje, pa oba puta idu kroz isti kod.
    """
    key = _key(cfg)
    rate = int(cfg.get("sample_rate", 16000))
    # 16-bit mono: dva bajta po semplu, pa je komad od 100ms rate/10*2 bajtova.
    korak = max(2, (rate // 1000) * LIVE_CHUNK_MS * 2)
    delovi = []
    posle_zadnjeg = ""
    def diagnose(kind, value=0):
        if on_diagnostic is not None:
            try:
                on_diagnostic(kind, value)
            except Exception:
                pass
    try:
        diagnose("connecting")
        with WebSocket(
            f"{WS_ENDPOINT}?key={key}", timeout=timeout, on_diagnostic=diagnose
        ) as ws:
            ws.send_json(_live_setup(cfg))
            odgovor = ws.recv_json()
            if odgovor is None:
                raise GeminiSttError(_zatvoreno(ws), _prolazno(ws))
            if "setupComplete" not in odgovor and "setup_complete" not in odgovor:
                raise GeminiSttError(
                    f"Live API rejected the setup: {str(odgovor)[:200]}",
                    retryable=False,
                )
            diagnose("connected")
            def posalji(data):
                for i in range(0, len(data), korak):
                    piece = data[i:i + korak]
                    diagnose("send_start")
                    ws.send_json({"realtimeInput": {"audio": {
                        "data": base64.b64encode(piece).decode("ascii"),
                        "mimeType": f"audio/pcm;rate={rate}",
                    }}})
                    potrosnja.zvuk("pcm", len(piece))
                    diagnose("send_done", len(piece))

            if any(callback is not None for callback in
                   (on_update, on_final, on_interim, on_diagnostic)):
                return _stream_with_preview(
                    ws, komadi, posalji, korak, rate, on_update, on_final,
                    on_interim, diagnose,
                )

            # Ostatak koji nije pun komad nosi se u sledeći prolaz: komadi sa
            # mikrofona ne padaju na granicu od 100ms, a slanje krnjih okvira
            # razbija prepoznavanje po sredini reči.
            ostatak = b""
            for komad in komadi:
                if not komad:
                    continue
                ostatak += komad
                celi = len(ostatak) - (len(ostatak) % korak)
                if celi:
                    posalji(ostatak[:celi])
                    ostatak = ostatak[celi:]
            # Rep tišine: bez njega poslednja celina ostane na međurezultatu.
            posalji(ostatak + b"\x00" * (int(rate * LIVE_TAIL_SILENCE) * 2))
            ws.send_json({"realtimeInput": {"audioStreamEnd": True}})

            # Od sada tišina znači "gotov je", pa se čeka kratko.
            ws.set_timeout(LIVE_QUIET_SECONDS)
            produzeno = False
            ceka_prvi = False
            while True:
                try:
                    poruka = ws.recv_json()
                except WebSocketTimeout:
                    # Samo tišina je kraj; prekid veze je greška (1.122).
                    if not delovi and not posle_zadnjeg and not ceka_prvi:
                        ceka_prvi = True
                        ws.set_timeout(LIVE_FIRST_SECONDS)
                        continue
                    if posle_zadnjeg and not produzeno:
                        # Celina je u toku: video se međurezultat bez svog
                        # finala. Prekid ovde bi je odsekao, pa joj se jednom
                        # da pun rok.
                        produzeno = True
                        ws.set_timeout(LIVE_IDLE_SECONDS)
                        continue
                    if delovi or posle_zadnjeg:
                        break            # utihnuo je — to je kraj, ne greška
                    raise
                if poruka is None:
                    if (ws.close_code not in (None, 1000)
                            or (not delovi and ws.close_reason)):
                        # Zatvaranje sa greškom, ili bez ijednog prepisa.
                        raise GeminiSttError(_zatvoreno(ws), _prolazno(ws))
                    break
                if "error" in poruka:
                    raise GeminiSttError(
                        f"Live API: {str(poruka['error'])[:200]}", retryable=True
                    )
                tekst = _live_text(poruka)
                if tekst:
                    delovi.append(tekst)
                    posle_zadnjeg = ""
                    produzeno = False
                    ws.set_timeout(LIVE_QUIET_SECONDS)
                    continue
                # `generationComplete` stiže posle SVAKE izgovorene celine, ne
                # na kraju diktata — prekid na njemu bi odbacio sve posle prve
                # pauze. Izmereno na snimku sa dve pauze: stizao je tri puta.
                medju = _live_interim(poruka)
                if medju:
                    posle_zadnjeg = medju
            if posle_zadnjeg:
                delovi.append(posle_zadnjeg)
    except WebSocketError as exc:
        diagnose("error", exc.__class__.__name__)
        raise GeminiSttError(f"Gemini Transcribe Live: {exc}", exc.retryable,
                             _spoji(*delovi, posle_zadnjeg)) from exc
    except GeminiSttError as exc:
        exc.delimicno = exc.delimicno or _spoji(*delovi, posle_zadnjeg)
        raise
    return " ".join(deo.strip() for deo in delovi if deo.strip()).strip()


def _vrh(pcm: bytes) -> float:
    """Priblizan vrh amplitude (svaki 16. sempl), kao `audio.peak`."""
    top = 0
    for i in range(0, len(pcm) - 1, 32):
        top = max(top, abs(int.from_bytes(pcm[i:i + 2], "little", signed=True)))
    return min(1.0, top / 32768.0)


def _stream_with_preview(ws, komadi, posalji, korak, rate, on_update,
                         on_final, on_interim, on_diagnostic=None):
    """Čitaj Live odgovore paralelno sa slanjem zvuka za živi režim.

    Potvrđene celine se prosleđuju čim stignu. Međurezultat sme da se menja,
    pa se samo prikazuje i ne dodaje u `delovi` dok ne stigne konačna celina.
    Tako reči ne mogu da se dupliraju.

    Zvuk se pamti sa vremenom slanja: posle prekida veze ponovo se šalje sve
    što je poslato od poslednje promene teksta (minus `LIVE_PREKLOP`), jer za
    taj zvuk prepis još nije stigao.
    """
    delovi = []
    stanje = {"interim": "", "error": None, "zvuk": [], "promena": time.monotonic(),
              "glas_od_poruke": 0.0}
    zvuk_lock = threading.Lock()
    poslato = threading.Event()
    procitano = threading.Event()
    # Socket dele čitač i pošiljalac. set_timeout(0.5) je skraćivao i rok za
    # slanje zvuka, pa je Live veza pucala usred razgovora pri kratkom zastoju.
    ws.set_read_poll_timeout(0.25)

    def prikazi():
        tekst = " ".join([*delovi, stanje["interim"]]).strip()
        pozovi(on_update, tekst)

    def pozovi(callback, tekst):
        if callback is not None:
            try:
                callback(tekst)
            except Exception:
                # Prikaz je dodatak; ne sme da obori niti izgubi prepis.
                pass

    def pozovi_dijagnostiku(kind, value=0):
        if on_diagnostic is not None:
            on_diagnostic(kind, value)

    def promenjeno():
        """Tekst se promenio: zvuk stariji od `LIVE_PREKLOP` je prepisan."""
        sada = time.monotonic()
        with zvuk_lock:
            stanje["promena"] = sada
            granica = sada - LIVE_PREKLOP
            stanje["zvuk"] = [z for z in stanje["zvuk"] if z[0] >= granica]

    def citaj():
        zadnja_poruka = time.monotonic()
        try:
            while True:
                try:
                    if not ws.wait_readable(0.5):
                        poruka = WebSocketTimeout
                    else:
                        poruka = ws.recv_json()
                except WebSocketTimeout:
                    poruka = WebSocketTimeout
                if poruka is WebSocketTimeout:
                    if not poslato.is_set():
                        # Zastoj: mikrofon šalje govor, a server ćuti. Veza
                        # nije zatvorena, pa bez ovoga diktat samo stoji.
                        with zvuk_lock:
                            glas = stanje["glas_od_poruke"]
                        if (glas >= LIVE_ZASTOJ_GLAS and
                                time.monotonic() - zadnja_poruka >= LIVE_ZASTOJ):
                            pozovi_dijagnostiku("stall", glas)
                            raise GeminiSttError(
                                f"Gemini Transcribe Live stalled (no response for {LIVE_ZASTOJ:.0f} s)",
                                True)
                        continue
                    if not delovi and not stanje["interim"]:
                        rok = LIVE_FIRST_SECONDS
                    elif stanje["interim"]:
                        rok = LIVE_IDLE_SECONDS
                    else:
                        rok = LIVE_QUIET_SECONDS
                    if time.monotonic() - zadnja_poruka >= rok:
                        if delovi or stanje["interim"]:
                            break
                        raise GeminiSttError("Gemini Transcribe Live returned no transcript.", True)
                    continue
                if poruka is None:
                    if (not poslato.is_set()
                            or ws.close_code not in (None, 1000)
                            or (not delovi and not stanje["interim"] and ws.close_reason)):
                        raise GeminiSttError(_zatvoreno(ws), _prolazno(ws))
                    break
                if "error" in poruka:
                    raise GeminiSttError(
                        f"Live API: {str(poruka['error'])[:200]}", retryable=True
                    )
                zadnja_poruka = time.monotonic()
                with zvuk_lock:
                    stanje["glas_od_poruke"] = 0.0
                if "goAway" in poruka or "go_away" in poruka:
                    # Najava zatvaranja (~10 min veze); obnova je u
                    # `recognize_live_stream`, ovde se samo beleži.
                    pozovi_dijagnostiku("go_away", 0)
                tekst = _live_text(poruka)
                if tekst:
                    delovi.append(tekst)
                    stanje["interim"] = ""
                    promenjeno()
                    pozovi_dijagnostiku("final", len(tekst))
                    pozovi(on_final, tekst)
                    pozovi(on_interim, "")
                    prikazi()
                else:
                    medju = _live_interim(poruka)
                    if medju:
                        if medju != stanje["interim"]:
                            promenjeno()
                        stanje["interim"] = medju
                        pozovi_dijagnostiku("interim", len(medju))
                        pozovi(on_interim, medju)
                        prikazi()
        except (GeminiSttError, WebSocketError) as exc:
            stanje["error"] = exc
        finally:
            procitano.set()

    reader = threading.Thread(target=citaj, name="gemini-live-preview", daemon=True)
    reader.start()

    def posalji_i_zapamti(data):
        posalji(data)
        if not data:
            return
        sekundi = len(data) / 2 / rate
        with zvuk_lock:
            stanje["zvuk"].append((time.monotonic(), data))
            if _vrh(data) >= PRAG_GLASA:
                stanje["glas_od_poruke"] += sekundi
            # Memorija: najviše `LIVE_PONOVI_SEKUNDI` zvuka bez prepisa.
            vise = sum(len(z[1]) for z in stanje["zvuk"]) - int(rate * LIVE_PONOVI_SEKUNDI) * 2
            while vise > 0 and len(stanje["zvuk"]) > 1:
                vise -= len(stanje["zvuk"].pop(0)[1])

    try:
        return _salji_i_cekaj(ws, komadi, posalji_i_zapamti, posalji, korak,
                              rate, delovi, stanje, poslato, procitano,
                              on_final, pozovi, pozovi_dijagnostiku)
    except (GeminiSttError, WebSocketError) as exc:
        # Prekid usred diktata: sve što je već stiglo putuje uz grešku.
        if not isinstance(exc, GeminiSttError):
            greska = GeminiSttError(f"Gemini Transcribe Live: {exc}", exc.retryable)
            greska.__cause__ = exc
            exc = greska
        exc.delimicno = _spoji(*delovi, stanje["interim"])
        exc.potvrdjeno = _spoji(*delovi)
        with zvuk_lock:
            exc.nepotvrdjen_zvuk = b"".join(z[1] for z in stanje["zvuk"])
        raise exc
    finally:
        poslato.set()


def _salji_i_cekaj(ws, komadi, posalji, posalji_rep, korak, rate, delovi,
                   stanje, poslato, procitano, on_final, pozovi,
                   pozovi_dijagnostiku):
    ostatak = b""
    vrati = getattr(komadi, "vrati", None)
    for komad in komadi:
        if stanje["error"] is not None:
            if vrati is not None:
                vrati(ostatak + (komad or b""))
            raise stanje["error"]
        if not komad:
            continue
        ostatak += komad
        celi = len(ostatak) - (len(ostatak) % korak)
        if celi:
            try:
                posalji(ostatak[:celi])
            except WebSocketError:
                if vrati is not None:
                    vrati(ostatak)
                raise
            ostatak = ostatak[celi:]
    # Ostatak je govor i pamti se za obnovu; rep tišine se ne pamti.
    posalji(ostatak)
    posalji_rep(b"\x00" * (int(rate * LIVE_TAIL_SILENCE) * 2))
    ws.send_json({"realtimeInput": {"audioStreamEnd": True}})
    poslato.set()
    if not procitano.wait(LIVE_FIRST_SECONDS + LIVE_IDLE_SECONDS + 2):
        raise GeminiSttError("Gemini Transcribe Live did not finish its response.", True)
    if stanje["error"] is not None:
        raise stanje["error"]
    if stanje["interim"]:
        delovi.append(stanje["interim"])
        pozovi_dijagnostiku("final", len(stanje["interim"]))
        pozovi(on_final, stanje["interim"])
    return " ".join(deo.strip() for deo in delovi if deo.strip()).strip()


# ------------------------------------------------------------------ zajedničko

def recognize(pcm: bytes, cfg, timeout=180) -> str:
    """Prepiši ceo snimljen diktat.

    Prolazne greške se ponavljaju jednom, kao i svuda u projektu; mrtav ključ i
    odbijeno rukovanje se ne ponavljaju — drugi pokušaj bi dao isto.
    """
    if not pcm:
        return ""
    if len(pcm) < MIN_AUDIO_BYTES:
        raise GeminiSttError("The recording is too short for Gemini Transcribe.", False)
    return _sa_ponavljanjem(lambda: recognize_live(pcm, cfg, timeout=timeout))


def _sa_ponavljanjem(posao):
    poslednja = None
    for pokusaj in range(MAX_RETRIES):
        try:
            return posao()
        except GeminiSttError as exc:
            poslednja = exc
            if not exc.retryable or pokusaj == MAX_RETRIES - 1:
                raise
            time.sleep(RETRY_WAIT)
    raise poslednja


def recognize_live_stream(komadi, cfg, timeout=180, on_update=None,
                          on_final=None, on_interim=None, on_diagnostic=None) -> str:
    """Strimuj zvuk dok traje snimanje; vrati prepis kad snimanje stane.

    Komadi sa mikrofona se čitaju samo jednom, pa se ceo diktat ne ponavlja.
    Kad veza pukne ili zastane usred diktata (opterećenje, `goAway` posle
    ~10 min, server koji ćuti), otvara se nova veza i nastavlja ISTI tekst:
    sve što je već prikazano (i međurezultat) ostaje ispred, a zvuk za koji
    prepis još nije stigao ide ponovo, uz `LIVE_PREKLOP` preklopa. Reči koje se
    zbog preklopa ponove na spoju skida `nastavak.spoji`.

    Ako obnova ne uspe, greška nosi sav dotad prepoznat tekst (`delimicno`);
    zvuk bez prepisa ostaje u rezervnom snimku i prepisuje se drugim putem
    (`snimanje._rezervni_prepis`).
    """
    izvor = _Izvor(komadi)
    prethodno = ""          # sav tekst iz palih veza; nikad se ne odbacuje
    obnove = 0
    while True:
        def prikaz(tekst, _pre=prethodno):
            if on_update is not None:
                on_update(nastavak.spoji(_pre, tekst))
        try:
            tekst = recognize_stream(
                izvor, cfg, timeout=timeout, on_update=prikaz,
                on_final=on_final, on_interim=on_interim,
                on_diagnostic=on_diagnostic,
            )
            return nastavak.spoji(prethodno, tekst)
        except GeminiSttError as exc:
            if exc.delimicno:
                obnove = 0          # veza je radila; novi prekid je nov slučaj
            prethodno = nastavak.spoji(prethodno, exc.delimicno)
            exc.delimicno = prethodno
            if not exc.retryable or obnove >= LIVE_MAX_OBNOVA:
                raise
            if exc.nepotvrdjen_zvuk:
                izvor.vrati(exc.nepotvrdjen_zvuk, napred=True)
            if not izvor.ima_zvuka:
                raise
            obnove += 1
            if on_diagnostic is not None:
                try:
                    on_diagnostic("reconnect", obnove)
                except Exception:
                    pass
            print(f"[diktat] Gemini Live veza prekinuta ({exc}); obnova {obnove}, "
                  f"tekst {len(prethodno)} znakova ostaje, ponovo {len(exc.nepotvrdjen_zvuk) / 2 / int(cfg.get('sample_rate', 16000)):.1f} s zvuka",
                  flush=True)
            time.sleep(LIVE_OBNOVA_PAUZA)
