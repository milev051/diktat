"""Azuriranje Mac aplikacije iz GitHub izdanja.

Isti izvor kao na telefonu: poslednje izdanje sa milev051/diktat. Telefon iz
njega uzima APK, a Mac izvorni kod te oznake. Kod se raspakuje u instaliranu
kopiju (~/Library/Application Support/Diktat/app), podesavanja i kljucevi
ostaju, a aplikacija se ponovo pokrene u istom procesu.

Bundle u /Applications se namerno ne dira: svaki novi potpis ponistava
dozvole za Accessibility i Mikrofon, pa bi posle svakog azuriranja hotkey
prestao da radi dok se dozvola ne da iznova.

Posle toga se osvezi i folder iz koga je Diktat instaliran (klon
repozitorijuma), da i on bude na novoj verziji: `git pull --ff-only`, ali samo
kad je to bezbedno (`azuriraj_izvor`).
"""

import io
import json
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from pathlib import Path

IZDANJA = "https://api.github.com/repos/milev051/diktat/releases/latest"
DOM = Path.home() / "Library" / "Application Support" / "Diktat"
INSTALIRANO = DOM / "app"
KOREN = Path(__file__).resolve().parent.parent
FAJL_VERZIJE = "VERZIJA"
# Putanju foldera projekta upisuje make_app.sh pri instalaciji, u DOM/izvor.
REPOZITORIJUM = "milev051/diktat"
# Isti spisak koji `make_app.sh install` kopira.
SADRZAJ = ("dictate", "run.py", "doctor.py", "selftest.py",
           "requirements.txt", "config.example.json")
# Jednom dnevno, kao i pri pokretanju.
RAZMAK_PROVERE = 24 * 3600
_GIT_VERZIJA = None
_PROCITANA = ""          # poslednja procitana VERZIJA instalirane kopije


class Izdanje:
    def __init__(self, oznaka: str, naslov: str, arhiva: str):
        self.oznaka = oznaka
        self.naslov = naslov
        self.arhiva = arhiva


def instalirana_kopija() -> bool:
    """Azurira se samo kopija iz /Applications. Folder projekta ide kroz git."""
    try:
        return KOREN.resolve() == INSTALIRANO.resolve()
    except OSError:
        return False


def trenutna_verzija() -> str:
    global _PROCITANA
    try:
        _PROCITANA = (KOREN / FAJL_VERZIJE).read_text(encoding="utf-8").strip()
        return _PROCITANA
    except OSError:
        # Fajl je postojao, pa nestao: neko upravo menja instaliranu kopiju.
        # Prazna verzija bi znacila „zastarela" i vratila bi staro izdanje.
        if _PROCITANA:
            return _PROCITANA
    # Razvojna kopija nema fajl VERZIJA; njena verzija je poslednja oznaka u
    # gitu. Pita se jednom, jer se ovo zove pri svakom osvezavanju prozora.
    global _GIT_VERZIJA
    if _GIT_VERZIJA is None:
        _GIT_VERZIJA = ""
        if not instalirana_kopija() and (KOREN / ".git").exists():
            try:
                _GIT_VERZIJA = subprocess.run(
                    ["git", "-C", str(KOREN), "describe", "--tags", "--abbrev=0"],
                    capture_output=True, text=True, timeout=5,
                ).stdout.strip()
            except (OSError, subprocess.SubprocessError):
                pass
    return _GIT_VERZIJA


def _zahtev(adresa: str, timeout: float):
    req = urllib.request.Request(adresa, headers={
        "Accept": "application/vnd.github+json",
        "User-Agent": "Diktat-Mac",
    })
    return urllib.request.urlopen(req, timeout=timeout)


def iz_odgovora(telo: str) -> Izdanje:
    koren = json.loads(telo)
    oznaka = str(koren.get("tag_name") or "").strip()
    if not oznaka:
        raise ValueError("Izdanje nema oznaku verzije")
    arhiva = str(koren.get("tarball_url") or "").strip()
    if not arhiva:
        raise ValueError(f"Izdanje {oznaka} nema arhivu koda")
    return Izdanje(oznaka, str(koren.get("name") or oznaka), arhiva)


def poslednje(timeout: float = 15) -> Izdanje:
    with _zahtev(IZDANJA, timeout) as odgovor:
        return iz_odgovora(odgovor.read().decode("utf-8"))


def _brojevi(verzija: str) -> list[int]:
    brojevi, tekuci = [], ""
    for znak in verzija:
        if znak.isdigit():
            tekuci += znak
        elif tekuci:
            brojevi.append(int(tekuci))
            tekuci = ""
    if tekuci:
        brojevi.append(int(tekuci))
    return brojevi


def novije(trenutna: str, izdanje: str) -> bool:
    """„1.9" je starije od „1.11", pa se poredi broj po broj, ne kao tekst.

    Nepoznata trenutna verzija (instalacija bez fajla VERZIJA) se tretira kao
    zastarela, da bi se jednim azuriranjem uvela u red.
    """
    leva, desna = _brojevi(trenutna), _brojevi(izdanje)
    if not leva:
        return bool(desna)
    for i in range(max(len(leva), len(desna))):
        a = leva[i] if i < len(leva) else 0
        b = desna[i] if i < len(desna) else 0
        if a != b:
            return b > a
    return False


def nudi_izdanje(trenutna: str, oznaka: str) -> bool:
    """Strelica i zeleno dugme kad je izdanje novije.

    Oznaka lokalne popravke ne gasi poziv. Klik preuzima izdanje, a
    Mac izmene se posle toga vrate preko raspakovanog koda.
    """
    return novije(trenutna, oznaka)


def poruka_provere(trenutna: str, oznaka: str) -> str:
    if novije(trenutna, oznaka):
        if lokalna_popravka():
            return (
                f"Dostupna je nova verzija {oznaka}. "
                "Preuzimanje zadržava lokalne izmene."
            )
        return f"Dostupna je nova verzija {oznaka}."
    if lokalna_popravka():
        return f"Imaš najnoviju verziju ({trenutna}). Lokalne izmene ostaju."
    return f"Imaš najnoviju verziju ({trenutna})."


def _raspakuj(sadrzaj: bytes, cilj: Path) -> Path:
    """GitHub arhiva ima jedan koreni folder (milev051-diktat-<sha>)."""
    with tarfile.open(fileobj=io.BytesIO(sadrzaj), mode="r:gz") as arhiva:
        try:
            arhiva.extractall(cilj, filter="data")
        except TypeError:
            # Python stariji od 3.12 nema `filter`; arhiva je sa GitHub-a.
            arhiva.extractall(cilj)
    folderi = [p for p in cilj.iterdir() if p.is_dir()]
    if len(folderi) != 1:
        raise ValueError("Arhiva izdanja nema ocekivan oblik")
    izvor = folderi[0]
    for ime in ("run.py", "dictate"):
        if not (izvor / ime).exists():
            raise ValueError(f"U izdanju nema {ime}")
    return izvor


def lokalna_popravka() -> bool:
    return (INSTALIRANO / "LOKALNA-POPRAVKA").is_file()


def instaliraj(izdanje: Izdanje, javi=lambda _poruka: None) -> None:
    """Preuzmi kod izdanja i zameni instaliranu kopiju. Ne restartuje."""
    if not instalirana_kopija():
        raise RuntimeError(
            "Ovo je razvojna kopija iz foldera projekta. Azuriraj je sa git pull, "
            "pa pokreni ./make_app.sh install."
        )
    # Izdanje se preuzima i kad postoji lokalna popravka. Mac kod te popravke
    # vraća se preko arhive, jer GitHub izdanje ne zna za nesačuvane izmene.
    zadrzi_lokalno = lokalna_popravka()
    javi(f"Preuzimam {izdanje.oznaka}…")
    with _zahtev(izdanje.arhiva, 60) as odgovor:
        sadrzaj = odgovor.read()

    radni = Path(tempfile.mkdtemp(prefix="azuriranje-", dir=DOM))
    try:
        izvor = _raspakuj(sadrzaj, radni / "arhiva")
        novo = radni / "app"
        novo.mkdir()
        for ime in SADRZAJ:
            putanja = izvor / ime
            if putanja.is_dir():
                shutil.copytree(putanja, novo / ime)
            elif putanja.exists():
                shutil.copy2(putanja, novo / ime)

        stari_zahtevi = (INSTALIRANO / "requirements.txt")
        nove_biblioteke = False
        novi_zahtevi = (novo / "requirements.txt")
        if novi_zahtevi.exists() and (
            not stari_zahtevi.exists()
            or stari_zahtevi.read_bytes() != novi_zahtevi.read_bytes()
        ):
            javi("Instaliram nove biblioteke…")
            rezultat = subprocess.run(
                [sys.executable, "-m", "pip", "install", "-q", "-r", str(novi_zahtevi)],
                capture_output=True, text=True, timeout=600,
            )
            if rezultat.returncode != 0:
                poslednja = (rezultat.stderr or rezultat.stdout).strip().splitlines()
                raise RuntimeError(
                    "pip nije uspeo: " + (poslednja[-1] if poslednja else "nepoznata greska")
                )
            nove_biblioteke = True
            # Oznaka za make_app.sh: okruzenje odgovara ovom requirements.txt,
            # pa ga sledeca lokalna instalacija ne prepisuje starijim.
            shutil.copy2(novi_zahtevi, DOM / "venv" / "requirements.txt")

        # Podesavanja i kljucevi prezivljavaju azuriranje.
        podesavanja = INSTALIRANO / "config.json"
        if podesavanja.exists():
            shutil.copy2(podesavanja, novo / "config.json")
        if zadrzi_lokalno:
            javi("Zadržavam lokalne izmene…")
            lokalno = INSTALIRANO / "dictate"
            if lokalno.is_dir():
                shutil.rmtree(novo / "dictate")
                shutil.copytree(lokalno, novo / "dictate", ignore=shutil.ignore_patterns("__pycache__"))
            marker = INSTALIRANO / "LOKALNA-POPRAVKA"
            if marker.is_file():
                shutil.copy2(marker, novo / "LOKALNA-POPRAVKA")
        (novo / FAJL_VERZIJE).write_text(izdanje.oznaka + "\n", encoding="utf-8")

        # Dok je preuzimanje trajalo, `make_app.sh kod` je mogao da instalira
        # isto ili novije; starije izdanje ga ne sme pregaziti.
        zatecena = trenutna_verzija()
        if zatecena and not novije(zatecena, izdanje.oznaka):
            raise RuntimeError(f"u međuvremenu je instalirana {zatecena}")

        # Zamena je dva preimenovanja u istom folderu, pa nema trenutka u kom
        # instalirana kopija postoji samo napola.
        staro = radni / "staro"
        os.replace(INSTALIRANO, staro)
        try:
            os.replace(novo, INSTALIRANO)
        except OSError:
            os.replace(staro, INSTALIRANO)
            raise
    finally:
        shutil.rmtree(radni, ignore_errors=True)
    # Radni folder ovog procesa je bila stara kopija, koja je upravo obrisana.
    # Pokretac prepoznaje staru instancu po radnom folderu, pa bi je bez ovoga
    # ostavio da radi pored nove (izmereno 22.09.2026: cwd .../staro).
    try:
        os.chdir(INSTALIRANO)
    except OSError:
        pass

    ishod = azuriraj_izvor(javi, nove_biblioteke)
    print(f"[diktat] folder projekta: {ishod}", flush=True)


def _git(folder: Path, *args, timeout=60) -> subprocess.CompletedProcess:
    return subprocess.run(["git", "-C", str(folder), *args],
                          capture_output=True, text=True, timeout=timeout)


def azuriraj_izvor(javi=lambda _poruka: None, nove_biblioteke=False,
                   folder: Path | None = None) -> str:
    """Povuci novu verziju i u folder iz koga je Diktat instaliran.

    Samo kad je to bezbedno: klon ovog repozitorijuma, na grani main, bez
    neuvedenih izmena, i samo ako se istorija nastavlja pravo (`--ff-only`).
    Inace se folder ne dira, a razlog ide u log. Nikad ne obara azuriranje
    same aplikacije: ona je vec zamenjena.

    macOS aplikaciji pokrenutoj iz Launchpad-a ume da zabrani pristup
    Desktop, Documents i Downloads; klon tamo se zato ne osvezava sam
    (INSTALACIJA.md preporucuje ~/Diktat).
    """
    try:
        if folder is None:
            folder = Path((DOM / "izvor").read_text(encoding="utf-8").strip())
    except OSError:
        return "nepoznat (instalirano pre ove verzije), ne diram ga"
    try:
        if not (folder / ".git").exists():
            return f"{folder} nije git klon, ne diram ga"
        adresa = _git(folder, "remote", "get-url", "origin").stdout.strip()
        if REPOZITORIJUM not in adresa:
            return f"{folder} nije klon {REPOZITORIJUM}, ne diram ga"
        grana = _git(folder, "branch", "--show-current").stdout.strip()
        if grana != "main":
            return f"{folder} je na grani {grana or '(bez grane)'}, ne diram ga"
        izmene = _git(folder, "status", "--porcelain", "--untracked-files=no").stdout
        if izmene.strip():
            return f"{folder} ima neuvedene izmene, ne diram ga"
        javi("Osvežavam i folder projekta…")
        stari_zahtevi = (folder / "requirements.txt").read_bytes()
        povuceno = _git(folder, "pull", "--ff-only", "--quiet", "origin", "main")
        if povuceno.returncode != 0:
            poslednja = (povuceno.stderr or povuceno.stdout).strip().splitlines()
            return "git pull nije uspeo: " + (poslednja[-1] if poslednja else "?")
        _git(folder, "fetch", "--tags", "--quiet")
        # Okruzenje klona prati svoj requirements.txt, inace bi sledeca
        # lokalna instalacija prepisala instaliranu kopiju starim bibliotekama.
        pip = folder / ".venv" / "bin" / "pip"
        if pip.exists() and (nove_biblioteke or stari_zahtevi
                             != (folder / "requirements.txt").read_bytes()):
            subprocess.run([str(pip), "install", "-q", "-r",
                            str(folder / "requirements.txt")],
                           capture_output=True, text=True, timeout=600)
        return f"{folder} osvezen"
    except (OSError, subprocess.SubprocessError) as exc:
        return f"{folder} nije osvezen: {exc}"


def _bundle() -> str:
    """Diktat.app koji je pokrenuo ovaj proces (roditelj je njegov diktat.sh)."""
    try:
        roditelj = subprocess.run(
            ["ps", "-o", "command=", "-p", str(os.getppid())],
            capture_output=True, text=True, timeout=5,
        ).stdout
    except (OSError, subprocess.SubprocessError):
        roditelj = ""
    return bundle_iz_komande(roditelj)


def bundle_iz_komande(komanda: str) -> str:
    """„/bin/bash /Applications/Diktat.app/Contents/Resources/diktat.sh" ->
    „/Applications/Diktat.app". Putanja sme da ima razmake (folder projekta)."""
    komanda = komanda.strip()
    for tumac in ("/bin/bash ", "/bin/sh "):
        if komanda.startswith(tumac):
            komanda = komanda[len(tumac):]
    oznaka = ".app/Contents/"
    if komanda.startswith("/") and oznaka in komanda:
        return komanda[:komanda.index(oznaka) + len(".app")]
    return "/Applications/Diktat.app"


def ponovo_pokreni() -> None:
    """Pokreni Diktat iznova kroz njegov bundle, kao klik na ikonicu.

    `os.execv` u istom procesu je izgledao cisto (isti PID, iste dozvole), ali
    posle njega tastatura vise ne stize do aplikacije: izmereno 22.09.2026,
    diktat posle azuriranja ne krece, a posle rucnog pokretanja radi. Zato
    `open -n` pokrene novu instancu bundle-a, a njen diktat.sh ugasi ovu.
    """
    sys.stdout.flush()
    sys.stderr.flush()
    subprocess.Popen(["open", "-n", _bundle()])
