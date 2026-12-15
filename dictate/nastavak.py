"""Tekst diktata se samo dopunjuje: nikad ne nestaje, nikad ne počinje iz početka.

12.12.2026 (sesija 20, 20:35:40): prikaz je imao 346 znakova, pa je posle
obnove Gemini veze pao na 8. Gemini Transcribe Live 1 ume dugo da šalje samo
međurezultat, bez konačne celine, a obnova je takav tekst bacala. Ovde su
pravila koja važe za svaki izvor (Gemini, Soniox, Google):

- `spoji(pre, novo)` nastavlja tekst i skida reči koje se ponavljaju na spoju
  (ponovo poslat zvuk posle obnove ume da ponovi poslednje reči).
- `Prikaz` prati šta izvor šalje; kad izvor odjednom pošalje mnogo kraći ili
  sasvim drugačiji tekst (nova veza, nova sesija), stari tekst ostaje kao
  osnova, a novi se dopisuje iza njega.

15.12.2026 (Agent Desk, 19:15Z): poruka je stigla sa istim tekstom ponovljenim
desetak puta (X, X+Y, X+Y+Z). Gemini Transcribe Live 1 je LLM i ume da
prepravi i sredinu teksta (ubaci pa izbaci „draft 1 mental outline“), pa je
svaka takva ispravka dublja od 40 znakova tumačena kao nova veza i ceo tekst
je ponovo dopisan. Nova veza se sada prepoznaje samo kad tekst ne počinje
istim rečima ili je upola kraći; ispravka koja čuva početak zamenjuje tekst.
"""

import re

# Koliko reči na spoju se proverava za ponavljanje.
MAX_PREKLOP = 12
# Međurezultat sme da ispravi kraj teksta; dublja promena znači da je izvor
# počeo iz početka (nova veza), pa se stari tekst čuva kao osnova.
ISPRAVKA_ZNAKOVA = 40


def _norm(rec: str) -> str:
    return re.sub(r"[^\w]", "", rec.lower())


def spoji(pre: str, novo: str) -> str:
    """`pre` + `novo`, bez reči koje se na spoju ponavljaju."""
    pre = (pre or "").strip()
    novo = (novo or "").strip()
    if not pre:
        return novo
    if not novo:
        return pre
    a = pre.split()
    b = novo.split()
    na = [_norm(r) for r in a[-MAX_PREKLOP:]]
    nb = [_norm(r) for r in b[:MAX_PREKLOP]]
    for k in range(min(len(na), len(nb)), 0, -1):
        if na[-k:] == nb[:k] and any(na[-k:]):
            b = b[k:]
            break
    return " ".join([*a, *b]).strip()


def _zajednicki_pocetak(a: str, b: str) -> int:
    n = 0
    for x, y in zip(a, b):
        if x != y:
            break
        n += 1
    return n


# Koliko prvih reči mora da se poklopi da bi dublja promena bila ispravka
# istog teksta, a ne nova veza.
POCETAK_RECI = 4


def _nova_veza(staro: str, novo: str) -> bool:
    """Novi tekst ne nastavlja stari: drugačiji početak ili upola kraći."""
    if len(novo) < len(staro) / 2:
        return True
    a = [r for r in (_norm(x) for x in staro.split()) if r][:POCETAK_RECI]
    b = [r for r in (_norm(x) for x in novo.split()) if r][:POCETAK_RECI]
    return a != b


class Prikaz:
    """Tekst koji se prikazuje i čuva: osnova + poslednji tekst izvora."""

    def __init__(self):
        self.osnova = ""
        self.sirovo = ""

    def dodaj(self, tekst: str) -> str:
        tekst = (tekst or "").strip()
        if not tekst:
            return self.tekst()
        staro = self.sirovo
        if (staro and _zajednicki_pocetak(staro, tekst) < len(staro) - ISPRAVKA_ZNAKOVA
                and _nova_veza(staro, tekst)):
            # Izvor je počeo iz početka: ono što je već prikazano ostaje.
            self.osnova = spoji(self.osnova, staro)
        self.sirovo = tekst
        return self.tekst()

    def tekst(self) -> str:
        return spoji(self.osnova, self.sirovo)


def ostatak(vec: str, ceo: str, najmanje: int = 2, najvise: int = 6) -> str:
    """Deo `ceo` (prepis celog snimka) koji dolazi posle već prikazanog teksta.

    Rezervni prepis i živi prepis se ne poklapaju reč po reč, pa se traži
    poslednje mesto u `ceo` gde se ponavlja kraj `vec` (najviše `najvise`,
    najmanje `najmanje` reči). Ako se kraj ne nađe, vraća se ceo prepis:
    bolje dva puta isti tekst u clipboard-u nego izgubljen deo.
    """
    a = [_norm(r) for r in (vec or "").split()]
    a = [r for r in a if r]
    reci = (ceo or "").split()
    b = [_norm(r) for r in reci]
    if not a:
        return " ".join(reci).strip()
    for k in range(min(najvise, len(a)), najmanje - 1, -1):
        rep = a[-k:]
        for i in range(len(b) - k, -1, -1):
            if b[i:i + k] == rep:
                return " ".join(reci[i + k:]).strip()
    return " ".join(reci).strip()
