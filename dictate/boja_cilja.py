"""Da li okvir uživo treba da upozori da polje nije izabrano (1.126).

Proverava fokus dva puta u sekundi u svojoj niti, samo dok diktat traje. Crtanje
čita `bez_polja` iz glavne niti; odluka o upisu na Stop ostaje u `insert`.
"""

import threading

from . import insert

RAZMAK = 0.5


class BojaCilja:
    def __init__(self, provera=None, razmak=RAZMAK, aktivno=lambda: True):
        self._provera = provera or (lambda: insert.cilj_za_boju())
        self._razmak = razmak
        self._aktivno = aktivno      # diktat ume da se završi i bez Stop-a (greška, granica)
        self._kraj = None
        self._prethodni = None
        self.bez_polja = False

    def pokreni(self):
        """Nov diktat; stara nit, ako još čeka odgovor, više ne sme da upiše ništa."""
        self.stani()
        self._prethodni = None
        self.bez_polja = False
        kraj = self._kraj = threading.Event()
        threading.Thread(target=self._radi, args=(kraj,), daemon=True, name="diktat-boja-cilja").start()

    def stani(self):
        """Poslednja boja ostaje, da poruka „Copied” bude iste boje."""
        if self._kraj is not None:
            self._kraj.set()
            self._kraj = None

    def _radi(self, kraj):
        while not kraj.is_set() and self._aktivno():
            cilj = self._provera()
            if kraj.is_set():
                return
            self.primi(cilj)
            kraj.wait(self._razmak)

    def primi(self, cilj):
        """Menja se tek posle dve iste provere, da boja ne treperi."""
        novo = cilj == "bez_polja"
        if novo == self._prethodni:
            self.bez_polja = novo
        self._prethodni = novo
