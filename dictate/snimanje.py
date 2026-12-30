"""Snimanje: start, stop, osigurac, jedna sesija diktata i izbor servisa.

Mikrofon cita zasebna nit (`_tracked`), pa STOP ne zavisi od mreze. Sama
sesija (`_run_session`) odlucuje sta ide u upis, sta u gresku, a sta u
rezervni snimak.
"""

import queue
import threading
import time
import traceback

from . import audio, boja_cilja, config, dijagnostika, dnevnik, geministt, insert, nastavak, potrosnja, rezerva, sonioxstt
from .pomoc import _short_error

# Koliko posle repa STOP sme da ceka pre nego sto osigurac oslobodi mikrofon.
STOP_ROK = 3.0


# Granica jednog Gemini Live snimanja: 10 min (odluka 1.94, bez nastavka sesije),
# Soniox i Google idu do sat vremena (od 1.93).
GEMINI_SESIJA = 10 * 60


class Snimanje:
    """Deo DictateApp-a; stanje drzi DictateApp.__init__."""

    def _zapamti_problem(self, error):
        opis = dijagnostika.objasni(error)
        self.last_transcription_status = opis
        self.last_transcription_detail = (
            f"Last error ({time.strftime('%H:%M:%S')}):\n{opis}\n{error}"
        )

    def _stop_from_menu(self, _):
        self._on_stop()
        # Prekidac se vraca u mirovanje odmah: `_release_recorder` to radi tek
        # kad rep istekne, a dotle bi pritisak tastera radio STOP nad snimanjem
        # koje se vec zaustavlja.
        listener = getattr(self, "listener", None)
        if listener is not None:
            listener.reset()
        self._sync_stop_item()

    def _await_slot(self) -> bool:
        """Sacekaj da se mikrofon oslobodi.

        Posle pustanja tastera snimanje jos traje `tail_seconds`, pa bi pritisak
        odmah zatim bio tiho progutan — a bas tako se i koristi: stanes, pa
        odmah krenes ponovo dok se prethodni tekst jos obradjuje.
        """
        deadline = time.monotonic() + float(self.cfg.get("tail_seconds", 0.8)) + 0.7
        while True:
            with self._session_lock:
                if self._recorder is None:
                    return True
            if time.monotonic() >= deadline:
                return False
            time.sleep(0.03)

    def _on_start(self):
        """Vraca False ako snimanje nije poceto — hotkey tada vrati svoje stanje."""
        with self._session_lock:
            self._starting += 1
            self._stop_requested = False
            # Vazi samo poslednji pritisak: START, STOP, START dok se mikrofon
            # jos oslobadja ostavi dva starta da cekaju, a krenuti sme samo novi.
            self._start_seq = getattr(self, "_start_seq", 0) + 1
            moj = self._start_seq
        try:
            return self._start_recording(moj)
        finally:
            with self._session_lock:
                self._starting -= 1

    def _vazeci_start(self, moj):
        return moj if moj is None else getattr(self, "_start_seq", moj)

    def _start_ne_vazi(self, moj) -> bool:
        """Pod katancem: noviji pritisak ili Stop je ponistio ovaj start."""
        if moj != self._vazeci_start(moj):
            return True
        if self._stop_requested:
            self._stop_requested = False
            return True
        return False

    def _start_recording(self, moj=None):
        """True = snima; False = mikrofon zauzet (prekidac se vraca);
        None = pritisak je u medjuvremenu prestao da vazi (prekidac se ne dira).
        """
        if not self._await_slot():
            with self._session_lock:
                if self._start_ne_vazi(moj):
                    return None
            error = "Previous recording is releasing the microphone. Try again."
            dnevnik.zapisi("start_odbijen", razlog="mikrofon se oslobadja")
            self._zapamti_problem(error)
            self.state.set(phase="error", message=error)
            return False
        with self._session_lock:
            if self._start_ne_vazi(moj):
                return None
            if self._recorder is not None:
                return False
        recorder = audio.Recorder(
            sample_rate=self.cfg["sample_rate"],
            device=self.cfg.get("input_device"),
            max_seconds=self._limit_seconds(),
        )
        # Otvaranje ide VAN katanca (1.112): Stop, otkaz i nov pritisak moraju
        # da prodju i dok se mikrofon otvara ili ceka rok.
        recorder.odustani = lambda: self._stop_requested or moj != self._vazeci_start(moj)
        greska = None
        try:
            recorder.start()
        except Exception as exc:  # noqa: BLE001
            greska = exc
        with self._session_lock:
            if self._start_ne_vazi(moj):
                if greska is None:
                    recorder.close()
                dnevnik.zapisi("start_otkazan")
                return None
            if greska is not None:
                dnevnik.zapisi("start_greska", greska=type(greska).__name__)
                self._zapamti_problem(f"Microphone: {greska}")
                self.state.set(phase="error", message=f"Microphone: {greska}")
                return False
            recorder.session = self._nova_sesija(zakljucano=True)
            recorder.live_text = ""
            recorder.prikaz_u_polju = ""
            recorder.snimak = self._novi_snimak()
            self._recorder = recorder
            self._live_off = False
            self._live_text = ""
            self._prikaz_u_polju = ""
            self._live_text_dirty = True
            self._live_waiting = False
            self._live_last_update_at = time.monotonic()
            self._kopirano_do = 0
            self._boja().pokreni()
            self._record_started_at = time.monotonic()
            recorder.pokrenuto = self._record_started_at
            self.tisina.pocni(self.cfg)
            # Faza se upisuje pod katancem, da je _settle_phase prethodne
            # sesije ne prepise natrag na "obradjuje".
            self.state.set(phase="recording", message="")
            dnevnik.zapisi("start", sesija=recorder.session,
                           servis=self.cfg.get("transcription_provider"))

        threading.Thread(target=self._run_session, args=(recorder,), daemon=True).start()
        return True

    def _boja(self):
        """Provera fokusa za boju okvira; pravi se pri prvom diktatu."""
        if getattr(self, "_boja_cilja", None) is None:
            self._boja_cilja = boja_cilja.BojaCilja(aktivno=lambda: self._recorder is not None)
        return self._boja_cilja

    def _novi_snimak(self):
        """Zvuk za rezervni prepis: na disku samo ako je to uključeno, inače u memoriji."""
        rate = int(self.cfg["sample_rate"])
        if self.cfg.get("rezervni_snimak", True):
            return rezerva.Snimak.novi(rate)
        return rezerva.SnimakUMemoriji(rate) if self._strim_uzivo() else None

    def _on_stop(self):
        with self._session_lock:
            recorder = self._recorder
            if recorder is None or getattr(recorder, "zaustavljen", False):
                # Nema snimanja koje ovaj STOP zaustavlja: novo jos ceka
                # mikrofon, a staro se vec gasi (rep). STOP tada vazi za novo,
                # pa se pamti. Ranije je isao na staro, novo je krenulo posle
                # njega i niko ga nije zaustavljao (brzi START/STOP, 27.09.2026).
                if self._starting:
                    self._stop_requested = True
                return
            recorder.zaustavljen = True
            recorder.stop_u = time.monotonic()
            recorder.cilj_na_stop = insert.cilj_na_stop()
            self._boja().stani()
        dnevnik.zapisi("stop", sesija=getattr(recorder, "session", None))
        # Istorija mora prethoditi promeni faze i skrivanju okvira.
        self._unesi_vidljivi_prepis(recorder)
        self.state.set(phase="thinking")
        # Okvir sa prepisom nestaje odmah, ne kad rep istekne: snimanje je za
        # korisnika gotovo u trenutku kad pusti taster.
        self._live_off = True
        # Rep hvata poslednju rec — taster se pusta tacno na njenom kraju.
        rep = float(self.cfg.get("tail_seconds", 0.8))
        recorder.stop(tail=rep)
        cuvar = threading.Timer(rep + STOP_ROK, self._cuvar_zaustavljanja, args=(recorder,))
        cuvar.daemon = True
        cuvar.start()

    def _sacuvaj_prepis(self, recorder, tekst):
        if not tekst or not tekst.strip():
            return True
        recorder.live_text = tekst.strip()
        saved = self.upis.zapamti(recorder.live_text, sesija=recorder.session)
        if saved is False:
            self.last_transcription_status = "Could not save text to disk. Text remains in memory."
            print("[diktat] čuvanje teksta na disk nije uspelo; proveri slobodan prostor", flush=True)
        return saved

    def _unesi_vidljivi_prepis(self, recorder=None):
        """Tekst sa okvira ide u polje čim korisnik stane, pre nego što tok pukne."""
        recorder = recorder or self._recorder
        if recorder is None:
            return
        tekst = (getattr(recorder, "live_text", None)
                 or getattr(self, "_live_text", "") or "").strip()
        # Ne čeka zaključavanje zatvaranja mikrofona, mrežu ili tiket prethodnog diktata.
        self._sacuvaj_prepis(recorder, tekst)
        cilj = getattr(recorder, "cilj_na_stop", None)
        if cilj == "bez_polja":
            return
        with recorder._release_lock:
            if not tekst or getattr(recorder, "prikaz_u_polju", ""):
                return
            # Direktan upis dok se govori uklonjen je u 1.95: ceo prepis iz
            # okvira ide u polje tek na Stop.
            recorder.prikaz_u_polju = tekst
            if not getattr(recorder, "ticket", 0):
                recorder.ticket = self.upis.novi_tiket(recorder.session)
            ticket = recorder.ticket
            sesija = recorder.session
        if cilj == "nesigurno":
            self.upis.predaj_deo(ticket, tekst + " ", sesija, cilj=cilj)
        else:
            self.upis.predaj_deo(ticket, tekst + " ", sesija)

    def _cuvar_zaustavljanja(self, recorder):
        """STOP mora da zaustavi sat, sta god da se zaglavilo iza njega.

        Posle odvajanja mikrofona od mreze (`_tracked`) ovo ne bi smelo da se
        desi, a od 1.112 ni zapeo PortAudio ne stize dovde (`mikrofon.py`).
        Ostaje kao osigurac: ako se pojavi neki treci uzrok, korisnik ne sme da gleda sat koji tece i
        taster koji ne reaguje. Linija u logu kaze da je osigurac radio, pa se
        uzrok trazi odatle.
        """
        with self._session_lock:
            if self._recorder is not recorder or recorder.released:
                return
            self._recorder = None
        print(f"[diktat] snimanje nije stalo {STOP_ROK:.0f}s posle STOP-a, "
              "oslobadjam mikrofon silom", flush=True)
        # Stek pre oslobadjanja: pokazuje nit koja drzi mikrofon (1.96).
        dnevnik.stek_svih_niti(f"osigurac sesija={getattr(recorder, 'session', None)}")
        recorder._finish()
        listener = getattr(self, "listener", None)
        if listener is not None:
            listener.reset(pokrenuto=getattr(recorder, "pokrenuto", None))
        # Nit pumpe mozda drzi `_release_lock`, pa oslobadjanje ide u svoju nit.
        threading.Thread(target=self._release_recorder, args=(recorder,),
                         daemon=True).start()
        self._settle_phase()

    def _on_cancel(self, reason="otkazano"):
        with self._session_lock:
            recorder = self._recorder
            if self._starting and (recorder is None
                                   or getattr(recorder, "zaustavljen", False)):
                # Otkaz vazi za start koji jos otvara mikrofon, ne za prethodni
                # diktat ciji rep traje (1.112).
                self._stop_requested = True
                return
            if recorder is None:
                return
            recorder.cancelled = True
            recorder.zaustavljen = True
        self._live_off = True
        recorder.stop()
        self._settle_phase(reason)

    def _limit_seconds(self) -> float:
        """Koliko sme da traje JEDAN pritisak tastera."""
        if geministt.enabled(self.cfg) or sonioxstt.enabled(self.cfg):
            # Live je jedini izvor koji salje zvuk DOK snimas (~2,5 MB/min), pa
            # zaboravljen diktat tu curi podatke sve vreme, a ne tek na kraju.
            # Zato kratka granica: posle nje se trazi nov pritisak.
            try:
                limit = int(self.cfg.get("gemini_live_max_seconds", 120))
            except (TypeError, ValueError):
                limit = 120
            if geministt.enabled(self.cfg):
                # Gemini Live snima najvise 10 min (odluka 1.94).
                limit = min(limit, GEMINI_SESIJA)
            return float(min(3600, max(30, limit)))
        if self.cfg.get("transcription_provider", "google") == "openai":
            if self._openai_long_recording():
                try:
                    limit = int(self.cfg.get("openai_max_seconds", 3600))
                except (TypeError, ValueError):
                    limit = 3600
                return float(min(3600, max(60, limit)))
            return float(self.cfg.get("max_request_seconds", 30))
        if self._segmenting():
            # Segmenti drze pojedinacne zahteve kratkim, pa granica sluzi samo
            # da zaboravljen diktat jednom stane.
            return float(self.cfg.get("continuous_max_seconds", 3600))
        return float(self.cfg.get("max_request_seconds", 30))

    def _segmenting(self) -> bool:
        return bool(self.cfg.get("continuous", True)) or bool(
            self.cfg.get("auto_segment", False)
        )

    def _nova_sesija(self, zakljucano=False) -> int:
        """Nov redni broj diktata. `zakljucano` znaci da katanac vec drzimo."""
        if zakljucano:
            self._session_seq += 1
            return self._session_seq
        with self._session_lock:
            self._session_seq += 1
            return self._session_seq

    def _release_recorder(self, recorder):
        """Audio je gotov: pusti mikrofon ODMAH da moze sledeci diktat,
        dok prepoznavanje ovog jos traje u pozadini."""
        # Pumpa i sesija mogu da stignu ovde istovremeno. Druga čeka da se
        # zatvaranje završi i tiket dodeli, umesto da preda nedodeljeni tiket 0.
        with recorder._release_lock:
            self._release_recorder_once(recorder)

    def _release_recorder_once(self, recorder):
        if recorder.released:
            return
        # `close` se vraca odmah (1.112): pomocni proces gasi `mikrofon.py`, a
        # sledeci diktat ima svoj proces, pa ne mora da ceka stari strim.
        # Ticket se uzima dok slot jos drzimo, da nova sesija ne preuzme nizi broj.
        recorder.close()
        # Pre oslobadjanja slota: vracanje mora u red pre utisavanja sledeceg
        # snimanja, inace bi ono ostalo bez tisine.
        self.tisina.vrati()
        if not recorder.ticket:
            recorder.ticket = self.upis.novi_tiket(recorder.session)
        recorder.released = True
        stop_u = getattr(recorder, "stop_u", None)
        dnevnik.zapisi("oslobodjen", sesija=getattr(recorder, "session", None),
                       posle_stopa=(f"{time.monotonic() - stop_u:.2f}s" if stop_u else "-"))
        with self._session_lock:
            if self._recorder is recorder:
                self._recorder = None
        # Prekidac se vraca u mirovanje: ako se snimanje samo prekinulo na
        # granici, sledeci pritisak mora da POKRENE, a ne da zaustavi. Ali samo
        # ako pritisak pripada OVOM snimanju; onaj koji je vec pokrenuo sledece
        # snimanje ostaje, inace to snimanje ne moze da se zaustavi tasterom.
        listener = getattr(self, "listener", None)
        if listener is not None:
            listener.reset(pokrenuto=getattr(recorder, "pokrenuto", None))
        if recorder.hit_limit:
            print(f"[diktat] granica od {self._limit_seconds():.0f}s — snimanje prekinuto")
        if recorder.captured == 0:
            print("[diktat] nijedan sempl nije stigao")

    def _settle_phase(self, message=""):
        """Ne gasi ekran ako je u medjuvremenu poceo nov diktat.

        Provera i upis idu pod istim katancem koji drzi i _on_start: inace se
        moze ubaciti izmedju, videti mikrofon jos slobodan, pa prepisati
        "snima" preko "obradjuje" iako je nov diktat vec poceo.
        """
        with self._session_lock:
            if self._recorder is not None:
                return
            busy = self.upis.na_cekanju() > 0
            if self.ceka_obradu.radi():
                return                      # cekamo model, ne gasi prikaz
            self.state.set(phase="thinking" if busy else "idle", message=message)

    def _tracked(self, recorder):
        """Mikrofon i mreza su odvojeni: zvuk cita zasebna nit.

        Ranije je mikrofon citao onaj ko salje na mrezu. Kad Gemini Live
        prestane da prima (izmereno 22.09.2026: „Isteklo vreme cekanja
        odgovora"), slanje stoji, pa niko ne cita mikrofon: snimanje se ne
        zavrsava, `_recorder` ostaje zauzet i taster deluje mrtav do isteka
        mreznog roka. Sada nit pumpe prazni mikrofon nezavisno od mreze, pise
        rezervnu kopiju i pusta mikrofon cim snimanje stane.
        """
        red: queue.Queue = queue.Queue()
        snimak = getattr(recorder, "snimak", None)

        def pumpa():
            try:
                for komad in recorder.chunks():
                    if snimak is not None:
                        snimak.upisi(komad)
                    red.put(komad)
            finally:
                if snimak is not None:
                    snimak.zatvori()
                self._release_recorder(recorder)
                red.put(None)

        def komadi():
            try:
                while True:
                    komad = red.get()
                    if komad is None:
                        return
                    yield komad
            finally:
                # Potrosac je odustao (pala mreza): mikrofon mora da stane i sam.
                recorder.stop()

        # Pumpa kreće odmah, čak i dok mreža još otvara Live vezu. Generator
        # sa yield na ovom nivou bi odložio pumpu do prvog mrežnog čitanja.
        threading.Thread(target=pumpa, name="diktat-mikrofon", daemon=True).start()
        return komadi()

    def _run_session(self, recorder):
        text = ""
        error = None
        delimicno = ""
        rate = int(self.cfg.get("sample_rate", 16000))
        brojac = potrosnja.Brojac(getattr(recorder, "session", None),
                                  potrosnja.servis(self.cfg), rate=rate)
        try:
            with potrosnja.uz(brojac):
                text = self._transcribe(recorder)
        except Exception as exc:  # noqa: BLE001
            error = _short_error(exc)
            delimicno = getattr(exc, "delimicno", "") or ""
            dnevnik.zapisi("greska", sesija=getattr(recorder, "session", None),
                           tip=type(exc).__name__)
            traceback.print_exc()
        else:
            if getattr(recorder, "pukao", False) and not getattr(recorder, "zaustavljen", False):
                # Isti ishod kao pad veze: vidljiv prepis ide u polje, uz gresku.
                error = "The microphone stopped working"
                dnevnik.zapisi("mikrofon_pukao", sesija=getattr(recorder, "session", None))
        finally:
            self._add_recorded_seconds(
                recorder.captured / 2 / float(self.cfg.get("sample_rate", 16000))
            )
            self._release_recorder(recorder)
            brojac.zavrsi("otkazano" if recorder.cancelled else
                          "greska" if error else "ok", recorder.captured)

        # Tok je pukao pre Stop-a (12.12.2026: Gemini Live zatvorio vezu usred
        # diktata). Do sada je prikazan tekst odlazio samo u istoriju, jer je
        # pravilo 1.101 pustalo u polje samo ono sto je Stop zatekao na okviru,
        # a Stop se nije ni desio: okvir nestane, tekst nigde. Sada greska ima
        # isti ishod kao Stop: vidljiv prepis ide u polje, pa se javlja greska.
        if (error and self._strim_uzivo() and not recorder.cancelled
                and not getattr(recorder, "zaustavljen", False)):
            self._unesi_vidljivi_prepis(recorder)
            if getattr(recorder, "prikaz_u_polju", ""):
                error = f"{error[:120]} · recognized text was inserted"

        # Ticket dodeljen u _release_recorder mora da se preda tacno jednom,
        # inace red ubacivanja stane zauvek.
        ticket = recorder.ticket
        # Završetak stare sesije nikad ne čita niti briše prikaz nove sesije.
        cilj = getattr(recorder, "cilj_na_stop", None)
        u_polju = getattr(recorder, "prikaz_u_polju", "") or ""
        prikaz = (getattr(recorder, "live_text", "") or "").strip()
        dobijen = (text or "").strip()
        if prikaz and (not dobijen or prikaz.startswith(dobijen) or len(prikaz) > len(dobijen)):
            najbolji = prikaz
        else:
            najbolji = dobijen or prikaz
        # Čuvanje prethodi svim izlazima, uključujući grešku i prazan dodatak.
        tekst_sacuvan = self._sacuvaj_prepis(recorder, najbolji)
        if error and self._strim_uzivo() and not recorder.cancelled:
            # Stiglo je između Stop-a i prekida: samo istorija. `najbolji` ostaje
            # tekst koji je korisnik dobio, da dopuna iz rezerve bude cela.
            delimicno = geministt.post_process(delimicno, self.cfg).strip()
            if len(delimicno) > len(najbolji):
                self.upis.zapamti(delimicno, sesija=recorder.session)
                if cilj == "bez_polja":
                    najbolji = delimicno

        # Rezervni snimak ostaje samo kad prepis nije stigao; uspeo diktat ga
        # brise odmah, da glas ne stoji na disku bez razloga.
        # Gemini Live na tisinu ne vrati nista, pa bi slucajan pritisak izlazio
        # kao greska i kao sacuvan snimak; `rezerva.ishod` to razlikuje.
        snimak = getattr(recorder, "snimak", None)
        if snimak is not None:
            obrisi, nova_greska = rezerva.ishod(text, error, snimak.vrh, recorder.cancelled)
            if error and not nova_greska:
                print(f"[diktat] tisina (vrh {snimak.vrh:.3f}), greska se ne prijavljuje: {error}",
                      flush=True)
            error = nova_greska
            if obrisi and (not najbolji or tekst_sacuvan):
                snimak.obrisi()
        sacuvan = snimak is not None and snimak.postoji
        if sacuvan and snimak.na_disku:
            self._sacuvani_dirty = True
        # Deo zvuka je ostao bez prepisa (veza pala, zastala ili vratila
        # grešku): ceo rezervni snimak se prepisuje drugim putem, a ono što
        # fali iza već upisanog teksta ide u clipboard i istoriju (ODLUKE
        # 2026-12-12). U polje se ne kuca ništa posle Stop-a (pravilo 1.101).
        if (error and sacuvan and not recorder.cancelled and self._strim_uzivo()
                and self.cfg.get("rezervni_prepis", True)):
            threading.Thread(
                target=self._rezervni_prepis,
                args=(recorder, snimak, najbolji),
                name="diktat-rezervni-prepis", daemon=True,
            ).start()
            error = f"{error[:120]} · transcribing the rest from the backup recording"
            if cilj == "bez_polja":
                # Rezervni prepis predaje isti tiket tek kada ima najpotpuniji tekst.
                return
            sacuvan = False     # poruka o sačuvanom snimku stiže posle prepisa
        sacuvan = sacuvan and snimak.na_disku   # u Podešavanjima je samo WAV

        dodatak = insert.ostatak_prepisa(u_polju, najbolji)
        # 1.101: posle Stop-a nista ne stize u polje sa zakasnjenjem. Na Stop je
        # u polje vec otisao tekst sa okvira (`_unesi_vidljivi_prepis`); ostatak
        # koji Soniox, Gemini ili Google vrate kasnije ostaje samo u istoriji.
        # Ranije se dopisivao 2-3 s kasnije, u sta god da je korisnik tada kucao.
        # Kod Soniox/Gemini Live, ako na Stop nije bilo teksta, ne upisuje se nista.
        # Google i OpenAI bez okvira (kratak diktat) i dalje upisuju kad stigne
        # rezultat, jer drugog teksta nema.
        kasni_tekst = ""
        if dodatak and (u_polju or self._strim_uzivo()):
            kasni_tekst, dodatak = dodatak, ""

        if cilj == "bez_polja" and not recorder.cancelled and najbolji:
            self.upis.predaj(ticket, najbolji, recorder.session, cilj=cilj)
            return

        if recorder.cancelled:
            self.upis.predaj(ticket, "", recorder.session)
            self._settle_phase()
            return

        if error and not dodatak and not u_polju and not najbolji:
            self.upis.predaj(ticket, "", recorder.session)
            self._zapamti_problem(error)
            if sacuvan:
                error = f"{error[:120]} · recording saved in Settings"
            self.state.set(phase="error", message=error)
            return

        if error and not dodatak:
            self.upis.predaj(ticket, "", recorder.session)
            self._zapamti_problem(error)
            if sacuvan:
                error = f"{error[:120]} · recording saved in Settings"
            self.state.set(phase="error", message=error)
            return

        if kasni_tekst and not u_polju:
            self.last_transcription_status = "Text arrived after Stop: saved in history, not typed."
            self.upis.predaj(ticket, "", recorder.session)
            self._settle_phase("(after Stop, in history)")
            return

        if not dodatak and not u_polju:
            self.last_transcription_status = "No speech recognized."
            self.upis.predaj(ticket, "", recorder.session)
            self._settle_phase("(nothing)")
            return

        if dodatak:
            dodatak = self._finish(dodatak)
            self.last_transcription_status = "Transcription completed."
            if najbolji:
                self.upis.zapamti(najbolji, sesija=recorder.session)
            if not self._deferred():
                debug_session = self._debug_sessions.pop(recorder.session, None)
                if debug_session is not None:
                    debug_session.final(dodatak)
            if cilj == "nesigurno":
                self.upis.predaj(ticket, dodatak, recorder.session, cilj=cilj)
            else:
                self.upis.predaj(ticket, dodatak, recorder.session)
            return

        self.last_transcription_status = "Transcription completed." if u_polju else "No speech recognized."
        if u_polju:
            # Zakasneli ostatak se ne kuca, ali ostaje u istoriji (1.101).
            self.upis.zapamti(najbolji if kasni_tekst else u_polju, sesija=recorder.session)
        self.upis.predaj(ticket, "", recorder.session)

    def _rezervni_prepis(self, recorder, snimak, vec):
        """Prepiši ceo rezervni snimak drugim putem i dopuni ono što fali.

        Drugi put: za Gemini Live je to Soniox (ako ima ključ), pa Gemini bez
        živog prikaza; za Soniox je to Gemini, pa Soniox iznova. Rezultat ide
        u istoriju (ceo diktat) i u clipboard (samo dopuna), uz poruku.
        """
        sesija = getattr(recorder, "session", None)
        samo_kopiraj = getattr(recorder, "cilj_na_stop", None) == "bez_polja"
        try:
            pcm = snimak.procitaj()
            ceo = self._prepisi_drugim_putem(pcm, sesija)
        except Exception as exc:  # noqa: BLE001
            dnevnik.zapisi("rezervni_prepis_greska", sesija=sesija, tip=type(exc).__name__)
            traceback.print_exc()
            deo = geministt.post_process(getattr(exc, "delimicno", "") or "", self.cfg).strip()
            if len(deo) > len(vec):
                self.upis.zapamti(deo, sesija=sesija)
            if samo_kopiraj:
                self.upis.predaj(recorder.ticket, deo if len(deo) > len(vec) else vec,
                                 sesija, cilj="bez_polja")
            kraj = ("recording saved in Settings" if snimak.na_disku else
                    "recognized text is in history")
            if not snimak.na_disku:
                snimak.obrisi()
            poruka = f"Backup transcription failed ({_short_error(exc)[:80]}) · {kraj}"
            self._javi_posle(poruka)
            return
        ceo = geministt.post_process(ceo, self.cfg)
        dopuna = nastavak.ostatak(vec, ceo)
        dnevnik.zapisi("rezervni_prepis", sesija=sesija, znakova=len(ceo), dopuna=len(dopuna))
        if samo_kopiraj:
            rezultat = nastavak.spoji(vec, dopuna) if dopuna else vec
            self.upis.zapamti(rezultat, sesija=sesija)
            self.upis.predaj(recorder.ticket, rezultat, sesija, cilj="bez_polja")
            snimak.obrisi()
            self._sacuvani_dirty = True
            return
        if not dopuna:
            snimak.obrisi()
            self._sacuvani_dirty = True
            self._settle_phase("(backup transcript: nothing was missing)")
            return
        self.upis.zapamti(nastavak.spoji(vec, dopuna), sesija=sesija)
        try:
            insert.set_clipboard(dopuna)
        except Exception:  # noqa: BLE001
            traceback.print_exc()
        snimak.obrisi()
        self._sacuvani_dirty = True
        poruka = (f"The missing text ({len(dopuna.split())} words) is in the "
                  "clipboard (⌘V) and history.")
        self._javi_posle(poruka)

    def _upisi_na_stop(self, tekst, cilj, uzivo):
        if not tekst.strip():
            return
        if cilj == "bez_polja":
            if insert.kopiraj_bez_polja(tekst):
                self._kopirano_bez_polja = True
                self._kopirano_do = time.monotonic() + 2
            return
        nepotvrdjeno = False

        def zabelezi_nepotvrdjen_upis():
            nonlocal nepotvrdjeno
            nepotvrdjeno = True

        if uzivo:
            insert.insert_live(tekst, restore_clipboard=False,
                               bez_potvrde=zabelezi_nepotvrdjen_upis)
        else:
            try:
                insert.insert(tekst, method=self.cfg.get("insert_method", "auto"),
                              restore_clipboard=False, bez_potvrde=zabelezi_nepotvrdjen_upis)
            except Exception:
                self._lepljenje_nije_uspelo(tekst)
                raise
        if nepotvrdjeno:
            self._kopirano_bez_polja = False      # cilj nejasan: obicna boja
            self._kopirano_do = time.monotonic() + 2

    def _lepljenje_nije_uspelo(self, tekst):
        """Polje nije primilo tekst: clipboard + istorija + jasna poruka."""
        try:
            insert.set_clipboard(tekst)
        except Exception:  # noqa: BLE001
            traceback.print_exc()
        # U istoriji je već: red upisa čuva diktat pre upisa (`zapamti`).
        dnevnik.zapisi("lepljenje_neuspelo", znakova=len(tekst))
        self._javi_posle("The field didn't accept the text. It is in the clipboard (⌘V) and history.")

    def _javi_posle(self, poruka):
        """Poruka posle završenog diktata; nov diktat koji već snima se ne dira."""
        self._zapamti_problem(poruka)
        with self._session_lock:
            if self._recorder is not None or self._starting:
                return
            self.state.set(phase="error", message=poruka)

    def _prepisi_drugim_putem(self, pcm: bytes, sesija=None) -> str:
        if geministt.enabled(self.cfg):
            putevi = (("soniox", sonioxstt.recognize), ("gemini_live", geministt.recognize))
        else:
            putevi = (("gemini_live", geministt.recognize), ("soniox", sonioxstt.recognize))
        poslednja, deo = None, ""
        for servis, put in putevi:
            try:
                tekst = potrosnja.izmeri(
                    sesija, servis, "rezerva", pcm, int(self.cfg.get("sample_rate", 16000)),
                    lambda put=put: put(pcm, self.cfg))
                if (tekst or "").strip():
                    return tekst
            except Exception as exc:  # noqa: BLE001
                poslednja = exc
                deo = max(deo, getattr(exc, "delimicno", "") or "", key=len)
        if poslednja is not None:
            poslednja.delimicno = deo       # prekinut prepis nije ceo, ali se ne baca
            raise poslednja
        return ""

    def _strim_uzivo(self) -> bool:
        """Servis koji prepisuje dok se govori i pokazuje tekst u okviru."""
        if self.cfg.get("transcription_provider", "google") == "openai":
            return False
        return bool(sonioxstt.enabled(self.cfg) or geministt.enabled(self.cfg))

    def _finish(self, text: str) -> str:
        # Razmak na kraju je uvek: bez njega se recenice slepe pri nadovezivanju.
        return text + " "

    def _transcribe(self, recorder):
        """Svaki servis ima svoj tok: tok_openai.py, tok_gemini.py, tok_google.py."""
        if self.cfg.get("transcription_provider", "google") == "openai":
            return self._transcribe_whole(recorder, "openai")
        if sonioxstt.enabled(self.cfg):
            return self._transcribe_soniox(recorder)
        if geministt.enabled(self.cfg):
            return self._transcribe_live(recorder)
        return self._transcribe_google(recorder)

    # Ispod ovog vrha amplitude nema govora: tiha soba je ~0.01, bucna ~0.08.
    # Prazan prepis tise od toga je stvarno tisina, ne izgubljen deo diktata.
    GOVOR_PEAK = 0.10

    GOVOR_SEKUNDI = 1.0

    def _bilo_je_govora(self, pcm: bytes) -> bool:
        """Gruba provera da snimak nije puka tisina."""
        return (
            self._seconds(pcm) >= self.GOVOR_SEKUNDI
            and audio.peak(pcm) >= self.GOVOR_PEAK
        )

    def _recognize_or_keep(self, pcm: bytes) -> str:
        """Prepis segmenta; prazan rezultat za jasan govor se samo prijavi.

        Ispis u logu je trag da deo diktata nije stigao. Zvuk celog diktata
        ostaje u rezervnom snimku (`rezerva.py`) dok prepis ne uspe.
        """
        text = self._recognize(pcm)
        if not text and self._bilo_je_govora(pcm):
            print(
                f"[diktat] prazan prepis za {self._seconds(pcm):.1f}s govora"
            )
        return text

    def _recognize(self, pcm: bytes) -> str:
        """Ceo snimak (ili segment) kroz izabran servis."""
        if not pcm:
            return ""
        if self.cfg.get("transcription_provider", "google") == "openai":
            return self._recognize_openai(pcm)
        if sonioxstt.enabled(self.cfg):
            return self._recognize_soniox(pcm)
        if geministt.enabled(self.cfg):
            return self._recognize_gemini(pcm)
        return self._recognize_google(pcm)

    @staticmethod
    def _seconds(pcm: bytes, rate=16000) -> float:
        return len(pcm) / 2 / rate

    def _recorded_seconds(self) -> float:
        try:
            return max(0.0, float(self.cfg.get("recorded_seconds", 0.0)))
        except (TypeError, ValueError):
            return 0.0

    def _add_recorded_seconds(self, seconds: float):
        if seconds <= 0:
            return
        with self._stats_lock:
            self.cfg["recorded_seconds"] = self._recorded_seconds() + seconds
            config.save(self.cfg)
