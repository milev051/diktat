# Stalno pravilo objave (obavezno posle svake izmene)

Posle svake izmene Diktata **uvek**:
1. Podigni `versionCode` i `versionName` u `android/app/build.gradle.kts`.
2. Pokreni `./run.sh tests` i `cd android && ./gradlew testDebugUnitTest`.
3. Napravi Android release APK: `cd android && ./build.sh`.
4. Commituj relevantne izmene i uradi `git push` na `main`.
5. Objavi novo GitHub izdanje sa APK-om na `milev051/diktat` (`gh release create vX.Y android/app/build/outputs/apk/release/app-release.apk -R milev051/diktat -t "Diktat X.Y" --target main`).
6. Lokalno instaliraj izmene na Mac: `./make_app.sh kod`.

# Aktuelna desktop pravila, 2026-11-04

Mac koristi kompaktan engleski meni iz `settings_window.py` i fiksnu politiku `config.desktop_policy`.
Oba servisa imaju 600 s, toggle i continuous. Gemini Live uvek prikazuje prepis; Google ne.
AI obrada, Groq/OpenAI ključ i rezervni audio nisu aktivni. Ne vraćati staro ponašanje iz beležaka ispod.
Android ovom izmenom nije menjan. Detalji i instalacija su na početku README.md.

# Napomene za održavanje

Ovaj projekat održavaju modeli, ne ljudi. Ovde su odluke i **razlozi** za njih,
plus greške koje su već napravljene — da se ne ponavljaju.

Dva dela, isti Google Web Speech endpoint (Chromium, javni ključ):
`dictate/` (macOS, Python — desni Option) i `android/` (Kotlin — bočni taster).

**Mac kod je po delovima** (od 22.09.2026). `DictateApp` u `dictate/app.py`
drži samo pokretanje, stanje, tajmer i traku menija, a ostalo nasleđuje od
klasa u zasebnim fajlovima: `snimanje.py` (start, stop, osigurač, sesija, izbor
servisa, provera govora), `tok_google.py`, `tok_openai.py`, `tok_gemini.py`
(po jedan tok snimanja za svaki servis), `obrada.py` (pravila i AI),
`prozor_akcije.py`, `prepis_sacuvanog.py`, `azuriranje_ui.py`. Njihovo stanje
pravi `DictateApp.__init__`.

**Mikrofon drži pomoćni proces** (od 1.112): `mikrofon_proces.py` je jedino mesto
koje otvara strim, a `mikrofon.py` ga pokreće i gasi. Ne vraćati `sd.RawInputStream`
u glavni proces: `Pa_StopStream` ume da zapne zauvek, a nit se ne može prekinuti.
`Recorder.close()` ne sme da čeka. Mikrofon se otvara van `_session_lock`.

**Upis je izuzetak: `upis.RedUpisa` drži svoje stanje sam** (red, tiketi,
brojači, istorija) i koristi se samo kroz `novi_tiket`, `predaj`, `predaj_deo`,
`na_cekanju`, `zapamti`, `istorija`. Ranije su ti brojači bili zajednički sa
celim `DictateApp`-om, pa je odluka o rezervnom snimku u sesiji mogla tiho da
promeni tekst koji ide u upis (greška od 22.09.2026, tekst nije stizao u
polje). Isto važi za AI obradu: `obrada.CekanjeObrade` drži delove diktata
koji čekaju model (po sesiji) i broj obrada u toku (`dodaj`, `uzmi`, `sesije`,
`pocni`, `zavrsi`, `radi`). `tests/test_upis.py` testira red bez ostatka
aplikacije. Nov
servis dobija svoj `tok_*.py` i jednu granu u `Snimanje._transcribe` i
`_recognize`, ne novu granu usred tuđeg toka. Stari padajući meni (rumps
stavke, ~500 linija) je uklonjen: od kada klik na ikonicu otvara Podešavanja,
nikad se nije prikazivao.

**Android pilula je u `Pilula.kt`** (od 22.09.2026): prozor preko ekrana, dugme
„Aa/aa", brojač sa bojom i pregled uživo. `DictationService` je samo pali,
osvežava i gasi (`prikazi`, `osvezi`, `pregled`, `sakrij`) i bavi se snimanjem i
obradom. Granicu snimanja pilula dobija od servisa (`Granica.sekundi`), da
tajmer i pilula nikad ne pokazuju različito. Provereno na SM-S911B preko
`adb shell am start -n studio.room211.diktat/.AssistActivity`, koji uključuje
i isključuje diktat; telefon mora biti otključan, a tekst se upisuje samo kad
postoji polje za unos.

**Android: Samsung tastatura ne prima tuđi glasovni unos.** U njenom kodu
(`ng.a.b`, Honeyboard) mikrofon traži uključenu tastaturu iz paketa koji
počinje sa `com.google.android` i ima pomoćni podtip; ako je nema, sakrije
dugme. Dok je otvorena, presreće i bočni taster za svoj glasovni unos. Zato
Diktat ima `GlasovnaTastatura` (podtip `voice` + `isAuxiliary`, kao Google
Voice Typing), koja radi sa Gboard-om i iz sistemskog prebacivača tastatura,
ali ne sa Samsung tastaturom. Ne pokušavaj ponovo preko drugačije
registracije; jedino zaobilaženje bi bilo ime paketa `com.google.android…`,
što je predstavljanje kao Google i odbačeno je. Ne isključuj Google-ovu
glasovnu tastaturu radi probe: Samsung tada sakrije dugme za glas.

**Android: dugme „pravilno" na piluli je ikonica** (`ikona_pravilno.xml`,
Material Symbols „spellcheck" sa Iconify-ja), na izričit zahtev od
22.09.2026, umesto ranijih slova „Aa/aa". Stanje nosi boja kruga.

---

## Pravila koja se ne smeju prekršiti

**Prozor sa stanjem ne sme da uzme fokus.** Tekst se lepi u polje koje je bilo
aktivno; ako ga naš prozor otme, nema gde da ode.
macOS: `NSWindowStyleMaskNonactivatingPanel`. Android: `FLAG_NOT_FOCUSABLE`.

**Naše sintetičke tastere moramo da prepoznamo kao svoje.** Lepljenje šalje
Cmd+V; bez zastavice `insert.injecting` naš hotkey to vidi kao korisnikovu
prečicu i **otkaže sopstveni diktat**. Ovo je bio najteži bug u projektu.

**Snimanje se ne prekida naglo.** Taster se pušta tačno na kraju poslednje reči,
a PortAudio isporučuje u blokovima — bez `tail_seconds` (0.8s) ta reč se gubi.
Izmereno: 0.3s zvuka bez repa, 1.1s sa njim.

**Redosled ubacivanja se čuva kroz tikete.** Broj se dodeljuje kad se završi
**audio** segmenta, ne kad se završi prepoznavanje. Mikrofon snima jedno po
jedno, pa je taj redosled hronološki — kraći drugi snimak inače stigne pre
dužeg prvog.

**Nivo zvuka za detekciju pauze računa se iz samog komada**, nikad iz
`recorder.level`. To je nivo poslednjeg *uhvaćenog* komada; potrošač kasni, pa
bi detektor gledao jedan zvuk a sekao drugi. Kad zaostajanje pređe
`pause_seconds`, rez padne usred reči i ta reč se izgubi na oba kraja.

**Dužina segmenta meri se po zvuku, ne zidnim satom.** `max_request_seconds` je
granica koliko sekundi *zvuka* endpoint prima — to dvoje mora da bude ista mera.

**Tačka u hiljadama nije isto što i decimalna.** Endpoint vraća „5.000" za
izgovoreno „pet hiljada". Tačka se briše samo ako je prate **tačno tri cifre**
i tu se broj završava — tako `verzija 2.0` i `android 4.4` ostaju celi. Zarez se
ne dira, on je decimalni.

**`segment_after_seconds` i `pause_seconds` nisu isto.** Prvo je najkraći
segment koji sme da se preseče (0 = svaka pauza vredi), drugo je koliko tišine
uopšte broji kao pauza (0.7s). Snižavanje drugog bi seklo između reči i
proizvodilo krhotine koje se loše prepoznaju — menjaj prvo.

**Neprekidni režim ne sme da gomila zvuk u memoriji.** Sat vremena je preko
100 MB. Zato Android `Recorder` izbacuje komade kroz red, a potrošač drži samo
tekući segment i pušta ga čim ga pošalje.

**Gemini Live ima svoju, kratku granicu (120s).** Ostali izvori šalju zvuk tek
na kraju, pa zaboravljen mikrofon kod njih košta samo vreme dok neko ne
primeti. Live šalje **dok snimaš**, ~2,5 MB po minutu, pa zaboravljen diktat
tamo curi i mobilni internet sve vreme. Granica važi **bez obzira na
neprekidni režim**: ona ne štiti od predugačkog zahteva nego od zaboravljenog
mikrofona, pa ne sme da zavisi od tog prekidača. Menja se u `config.json`
(`gemini_live_max_seconds`) odnosno u `SharedPreferences`; na ekranu ne stoji,
kao ni ostala polja koja se nameste jednom.

**Granica se računa na JEDNOM mestu.** Ista računica je na Androidu bila
prepisana u tajmeru i u piluli, pa je pilula mogla da pokazuje jednu granicu
dok se snimanje seklo na drugoj. Sada je u `Granica.sekundi`, izdvojeno od
`Config` baš zato što je `Context` u JVM testovima prazan kalup — test nad
`Config`-om bi tiho prolazio na praznom.

**`§` i `` ` `` su jedini tasteri koje gutamo, i svaki samo dok je izabran**
(`hotkey_section`, `hotkey_grave`). Ostali prekidači su modifikatori i ne
ostavljaju znak, pa se ne diraju; `§` i `` ` `` su obični znakovi, pa bi pri
svakom diktatu upisali znak u tekst. Oba idu kroz `znak_tasteri()`, jedini
spisak `vk` kodova (10 i 50) iz kog čitaju i poređenje i gutanje, da se ta dva
ne raziđu. Gutanje ide preko `darwin_intercept`,
koje event tap pretvara iz `ListenOnly` u **aktivan** tap: od tog trenutka svaki
pritisak tastera prolazi kroz naš proces. Zato se aktivan tap pravi samo kad je
opcija upaljena, a promena prekidača traži ponovno otvaranje osluškivanja
(`_restart_hotkey`) — vrsta tapa se bira pri otvaranju i ne može da se promeni u
letu. Ako macOS ikad ugasi tap zato što je odgovor kasnio, hotkey prestaje da
radi do sledećeg pokretanja; zato u intercept-u ne sme da uđe ništa sporo.

**Dugme miša se snima, ne bira sa spiska** (`mouse_button`, od 28.09.2026).
Logi Options+ i slični softver šalju bočno dugme pod drugim brojem (često kao
srednje), pa ponuđeni spisak „dugme 4/5" nije radio. `snimi_dugme` čeka sledeći
`OtherMouseDown` i pamti broj koji zaista stiže; taj pritisak i njegovo puštanje
se gutaju i ne pokreću diktat. Izabrano dugme se guta uvek, pa ide kroz
zaseban **aktivan** Quartz tap samo za `OtherMouseDown/Up`, koji postoji samo
dok je dugme izabrano ili se snima. Tap nit ne sme da dira prozor: javlja preko
`_mis_dirty`, a `_tick` osvežava. Isti pristup kao u touchpad-switcher-u.
MX Master uz Logi Options+ bočno dugme šalje kao **taster F18**, ne kao dugme
(prvo snimanje „ništa se ne dešava", 28.09.2026), pa snimanje prihvata i prvi
obični taster iz pynput osluškivača (`mouse_key_vk`); modifikatori i naši
sintetički tasteri se ne snimaju, Esc otkazuje. Auto-repeat snimljenog tastera
se ignoriše (`_taster_dole`), inače bi držanje paljenje i gasilo u krug.
Ni to nije bilo tačno za ovaj miš: izmereno (28.09.2026) je da Logi Options+
Back/Forward šalje kao **swipe** (CG tip 29, NSEvent `Swipe`) iz procesa
`logioptionsplus_agent`, sa fazom Began pa Ended i deltaX +1 (Back) ili −1
(Forward) tek na kraju. Touchpad geste dolaze iz pid 0, pa se Logi swipe
prepoznaje po `kCGEventSourceUnixProcessID != 0`. Pošto se pravac zna tek na
kraju, početak se zadrži (`_zadrzan_pocetak`) i pošalje dalje ako swipe nije
naš. Swipe nema trajanje pritiska, pa je uvek prekidač (`_prekidac`). Kopiju
događaja ne oslobađaj ručno (`CFRelease`): pyobjc to radi sam.

**pynput ne sme sam da čita raspored tastature dok aplikacija radi.** Njegov
osluškivač pri svakom pokretanju zove TIS/TSM iz svoje niti, a macOS to obara
(SIGTRAP u `dispatch_assert_queue`, pad od 28.09.2026 na „Isključi" za dugme
miša, koje je tada zvalo `_restart_hotkey`). Zato `_zakucaj_raspored` pročita
raspored jednom na glavnoj niti i podmetne ga pynput-u, a „Isključi" samo
postavi `mouse_button = None` bez ponovnog pokretanja osluškivača.

Uz modifikator se ne guta ništa: Shift+§ je „±", a Cmd+§ je tuđa prečica.
Modifikatori se prate u `_mods` (pynput ne šalje stanje uz sam znak), pa se
skidaju **pre** poređenja pri puštanju tastera. Sam taster se prepoznaje po
`vk == 10` (`kVK_ISO_Section`), ne po znaku: znak zavisi od rasporeda.

**Snimanje uvek staje na granici.** Slučajno pokrenut diktat bi inače snimao
satima i poslao ogromnu količinu podataka. Posle prekida se **traži nov
pritisak** — a prekidač se mora vratiti u mirovanje (`listener.reset()`), inače
sledeći pritisak radi STOP umesto START i korisnik pritiska dvaput.

**Mac čuva zvuk diktata samo dok prepis ne uspe** (`dictate/rezerva.py`, od
22.09.2026). Odluka je obrnuta na izričit zahtev, pa je ne vraćaj bez novog:
zaglavljen Live strim je progutao diktat od 90 s, a izgovarati sve iznova je
veća cena od fajla koji kratko stoji na disku. Pravila:

| pravilo | zašto |
|---|---|
| fajl je u `~/Library/Application Support/Diktat/snimci`, nikad na Desktopu | Launchpad aplikacija tamo ne sme da piše, a folder ne ide u git |
| upisuje ga nit pumpe mikrofona (`_tracked`), komad po komad, `writeframes` | zaglavlje se prepravlja posle svakog komada, pa je fajl čitljiv i posle pada procesa; `procitaj` ipak ne veruje dužini iz zaglavlja |
| briše se čim prepis stigne bez greške | glas ne stoji na disku bez razloga |
| kraći od 1 s se ne čuva | slučajan pritisak tastera |
| tih snimak (vrh ispod `GOVOR_PEAK`, 0.10) se briše i **ne prijavljuje kao greška** | Gemini Live na tišinu ne vrati ništa ni za 10 s, pa je slučajan pritisak izlazio kao „Isteklo vreme čekanja odgovora" i kao sačuvan snimak. Izmereno 22.09.2026: tri takva, vrh 0.002-0.022, dok isti kod na govoru vrati prepis za 3.2 s |
| ostatak stariji od 24 h briše se sam | pri svakom čitanju spiska |
| „Prepiši" ide u clipboard i istoriju, ne u polje | dok je prozor Podešavanja otvoren, fokus je u njemu, pa bi kucanje otišlo na pogrešno mesto |
| prekidač „Čuvaj snimak dok se ne prepiše" (`rezervni_snimak`) | ko neće glas na disku, isključi ga |

Telefon i dalje ne čuva ništa. Ranije je neuspeo diktat završavao u
`~/Diktat-neuspeli` (Android: `PendingStore`) i to je uklonjeno 13.09.2026.
Automatsko ponavljanje prolaznih grešaka (mreža, 429, 5xx) ostaje; 400 i 403
nikad, drugi pokušaj bi dao isto.

**Mikrofon ne sme da zavisi od mreže.** Do 22.09.2026. mikrofon je čitao onaj
ko šalje na mrežu. Kad Gemini Live prestane da prima („Isteklo vreme čekanja
odgovora" u logu), slanje stane, mikrofon niko ne čita, snimanje se ne
završava i `_recorder` ostaje zauzet: taster deluje mrtav do isteka mrežnog
roka od 180 s. Sada zvuk čita zasebna nit (`_tracked`), koja pusti mikrofon
čim snimanje stane, a Live ima rok od 20 s (`LIVE_MREZNI_ROK`). Uz to
`_cuvar_zaustavljanja` 3 s posle repa silom oslobodi mikrofon ako snimač još
nije pušten (npr. PortAudio zapne pri zatvaranju strima) i upiše „snimanje
nije stalo … oslobadjam mikrofon silom" u log. Ta linija u logu znači da
postoji još jedan uzrok, i odatle se traži.
`tests/test_mikrofon_odvojen.py` pada na starom kodu i prolazi na novom.

**Gemini Live čitanje ne sme da skraćuje rok za slanje na istoj WebSocket vezi.**
Čitač i pošiljalac koriste isti socket. `set_timeout(0.5)` u čitaču je zato
postavio i slanju rok od pola sekunde; pri kratkom zastoju u sred razgovora
slanje je padalo sa `The write operation timed out`, a Stop nije donosio
konačan prepis. Čitač sada čeka podatke sa `select`, dok rok za mrežno slanje
ostaje 20 s. `test_kratko_cekanje_ne_skracuje_rok_za_slanje` čuva taj uslov.

**Isti TLS objekat ne sme da se koristi istovremeno u više niti.**
Pola sekunde za čitanje nije jedini problem: SSL read, write, pending i close
moraju da dele `_io_lock`. Rok za kratko čitanje se postavlja i vraća samo
dok čitač drži taj katanac; slanje ima svoj puni rok. Time se uklanja
nedozvoljena paralelna upotreba OpenSSL objekta, bez nagađanja da je ona
jedini uzrok nativnog pada. Posle pada od 30.09. u 18:58 `.ips` potvrđuje
malloc memory corruption, ali ne mesto gde je memorija prvo oštećena.
Taj proces je pokrenut u 18:42 i još je imao stari kod: kopiranje izvora
u instalaciju ne menja učitane module. Svako pokretanje zato sada upisuje
otisak učitanog koda i uključuje faulthandler (i SIGTRAP) u log.

**Osvežavanje istorije ne sme da ugasi aktivan mikrofon** (30.09.2026).
Kada prepis prethodnog diktata stigne pošto je sledeći već počeo,
`SettingsWindow.refresh` osvežava audio uređaje. `sd._terminate()` tu je
gasio strim novog diktata; tajmer je išao, ali mikrofon nije davao zvuk.
`audio.refresh_devices` zato preskače reinicijalizaciju dok postoji otvoren
snimač, a otvaranje, zatvaranje i reinicijalizacija dele `_pa_lock`.
`Recorder.start` čeka prvi audio blok pre uspeha i jednom ponavlja otvaranje
ako blok izostane. Pumpa u `_tracked` kreće pri pozivu, pre otvaranja mrežne
veze; ne sme da ostane lenji generator. Testovi su u `test_audio_lifecycle`
i `test_mikrofon_odvojen`.

**Prazan prepis se i dalje prijavljuje.** Web Speech ume da vrati prazan
rezultat za uredan govor: izmereno na tri snimka (15.7s, 3.5s i 1.8s, vrh
amplitude 0.31), svi vraćaju `""` i kao FLAC i kao sirov PCM. Takav segment ne
sme tiho da nestane, jer se ostatak diktata zalepi bez njega i izgleda kao da je
stigao samo kraj govora. `_recognize_or_keep` zato ispisuje koliko je sekundi
govora ostalo bez prepisa, ako je duži od 1.0s i vrh amplitude preko 0.10 (tiha
soba je ~0.01, bučna ~0.08). Ispod toga je stvarno tišina i ne prijavljuje se.

**Apostrof je deo reči i ostaje** (od 27.09.2026, na izričit zahtev; ranije
se brisao sa ostalim znacima). Endpoint ga vraća u „je l'", „ć'š", „'ajde", i to
u oba oblika, pravom (`'`) i krivom (`\u2019`). Bez njega „je l" izgleda kao
greška. Brišu se samo jednostruki navodnici **u paru** oko reči („'ovako'",
„‘ovako’") i apostrof koji stoji sam između razmaka (`_bez_navodnika` /
`bezNavodnika`). Opcija za ovo namerno ne postoji: niko ne želi krnje „je l".
Na Androidu je slovo napisano kao `\p{L}\p{N}`, jer `\w` na JVM-u ne vidi „ć".

**„Samo zarezi i upitnici"** (`samo_zarezi`, od 27.09.2026, na izričit zahtev)
je treći izbor interpunkcije, za pisanje malim slovima: tačka usred teksta tu
izgleda čudno, a granica misli ipak treba da se vidi. Tačka, uzvičnik, tri
tačke, tačka-zarez i dvotačka postaju zarez, upitnik ostaje, a navodnici,
zagrade i crte nestaju kao uz „bez interpunkcije". Na kraju komada ne ostaje ni
tačka ni zarez, samo upitnik. Zato između dva dela diktata isečena na pauzi
stoji samo razmak: da bi tu stajao zarez, trebalo bi znati da li je deo
poslednji, a to se ne zna kad se deo upisuje. Tačka koja nije kraj rečenice
ostaje („2026. godine", „npr."), osim broja iza koga kreće nova rečenica
velikim slovom („u 10:30. Sutra"). „Bez interpunkcije" pobeđuje ako su upaljena
oba (`webstt.interpunkcija`). U prozoru i na telefonu to je jedan izbor sa tri
stanja (Sva / Samo zarezi i upitnici / Bez), a ispod su dva ključa, pa
„Pravilno" i dalje radi nad prekidačima. Uz AI obradu pravilo radi **posle**
modela (`_after_model`, `TextPolish.afterModel`): model slobodno deli rečenice,
a tačke tek onda postaju zarezi.

**Interpunkcija se ne briše slepo.** Endpoint vraća zarez kao decimalni
separator (`3,5`) i dvotačku kao satnicu (`10:00`). Tačka, zarez **i dvotačka**
brišu se **samo kad nisu između cifara**; crtica i kosa crta samo kad stoje
same, da `crno-beli` i `and/or` ostanu celi. Uslov za crtu je `\w`, ne `\d`:
sa `\d` je pravilo godinama tvrdilo jedno a radilo drugo, jer slovo nije cifra,
pa je `crno-beli` ipak postajao `crnobeli`. Kad dokumentacija i test tvrde
suprotno, **test je taj koji je zabeležio stvarno ponašanje** — proveri koje je
od to dvoje pogrešno pre nego što popraviš. Svaki znak koji može da stoji između cifara mora u tu
grupu — inače tiho pokvari brojeve.

---

## Greške koje su već napravljene

| greška | posledica | ispravno |
|---|---|---|
| Krivi navodnici `" "` u regexu kopirani kao obični | pravilo tiho oslabi | piši `\uXXXX` |
| Lookbehind pre `\s*` kod skraćenica | cifra ispred obori poklapanje, razmak ostane | lookbehind **posle** `\s*` |
| `rumps` `clear()` na još praznom podmeniju | pad pri pokretanju | proveri `_menu != null` |
| Test menja `config.json` bez `try/finally` | ostane `clipboard_only`, lepljenje „ne radi" | uvek `try/finally` |
| Android: upis odmah po zatvaranju aktivnosti | fokus se još nije vratio, tekst padne u clipboard | 12 pokušaja × 120ms |
| Grana koja crta tajmer izlazi pre osvežavanja naslova | ikonica zaglavi u pogrešnom stanju | grana sama postavlja naslov |
| `_settle_phase` i `_on_start` bez zajedničkog katanca | „snima" se prepiše preko „obrađuje" | isti `_session_lock` |
| Slot za mikrofon oslobođen pre zatvaranja strima | sledeći diktat reinicijalizuje PortAudio nad živim strimom | zatvori strim **prvi** |
| Skraćenice: `<` bez `trim()` posle skidanja | `dinara=< RSD` ostavi razmak iz same zamene | `substring(1).trim()` |
| Skraćenice: ista fraza navedena dvaput | stari red iznad novog tiho pojede reč | dedupe, **poslednji pobeđuje** |
| Ime fajla samo od vremena | dva zapisa u istoj sekundi se prepišu | milisekunde **plus brojač** |
| Isto ime iskorišćeno za dve stvari (`self._pending`) | brojač i prodavnica se sudarili, pad u `_tick` | zasebno ime po nameni |
| Emoji regex preko para surogata u Kotlinu | `[\uD83C-\uDBFF][\uDC00-\uDFFF]` ne uhvati ništa | Java regex radi nad kodnim tačkama — piši `\x{1F000}` |
| `dict` sa `rumps.MenuItem` kao ključem | `TypeError: unhashable type` pri pokretanju | lista parova |
| Zabrana sređivanja samo u promptu | model svejedno vrati velika slova i interpunkciju kad prepisuje | posle poziva ponovo kroz naša pravila |
| Prekidač koji prikazuje `profanity_filter` kakav jeste | jedini u aplikaciji stoji isključen, deluje kao greška | prikaži obrnuto („Ne maskiraj…"), upis `!it` |
| Završni razmak poslat kao unicode događaj | ostane sam u svom komadu, deo aplikacija ga odbaci — sledeći diktat se zalepi za prethodnu reč | spoji ga sa komadom ispred; **ne** šalji kao zaseban taster |
| …a taster razmaka kao „popravka" toga | pravi taster i unicode idu različitim putem kroz sistem, pa razmak stigne kasno — usred sledeće reči („sto" → „st o") ili udvojen | jedan te isti put za ceo tekst |
| `delovi[-2] += delovi.pop()` | `pop` skrati listu pre upisa, pa `-2` gađa pogrešan element (`IndexError` na dva komada) | prvo `pop` u promenljivu, pa upis |
| `node.text` kao „postojeći tekst" polja | prazno polje vraća svoj **natpis** — „Message" u ćaskanju — pa se on upiše ispred izdiktiranog | tri signala: prazno / `isShowingHintText` / jednako `hintText`; kursor (`textSelection >= 0`) potvrđuje stvaran sadržaj |
| …a kad nijedan signal ne presudi | pogrešna procena ili upiše natpis ispred, ili **obriše** korisnikov tekst | tada se `SET_TEXT` ne koristi uopšte — pada na `PASTE`, koji ne može da promaši |
| Rep u običnom režimu isporučen sa tiketom 0 | raniji diktat u istom servisu je pomerio `expected`, pa nula zauvek čeka red — pilula ostaje sa ciframa | pusti ga kroz `ship()`, koji dodeljuje pravi tiket |
| PASTE kao prvi način upisa na Androidu | Android 13+ prikaže sistemsko „kopirano" pri svakom `setPrimaryClip`, posle svakog diktata | `ACTION_SET_TEXT` prvi (ne dira clipboard), PASTE tek kao rezerva |
| Zastavica „poslednji segment" obrađena po DOLASKU poruke | rep je kratak pa se prepozna pre dužeg segmenta ispred sebe — obrada ne krene, pilula ostane sa ciframa, tekst se nikad ne upiše | zastavica važi za segment koji **izlazi iz reda**, ne za onaj koji stigne |
| `handler.removeCallbacksAndMessages(null)` pri zaustavljanju | briše i `deliver` poruke koje su radne niti već postavile — segment nestane, `expected` stane, pilula zauvek narandžasta | skidaj **samo svoj** Runnable (`removeCallbacks(tickRunnable)`) |
| `handler.postDelayed(::tick, …)` pa `removeCallbacks(::tick)` | `::tick` pravi nov objekat svaki put, pa nema šta da se skine | čuvaj jedan `Runnable` u polju |
| Android: `EditText` u `ScrollView` | spoljni skrol pojede pokret, polje se ne skroluje | `requestDisallowInterceptTouchEvent` |
| …ali **bezuslovno** preuzimanje pokreta | veliko polje zaglavi celu stranicu, donje sekcije nedostupne | preuzmi samo ako `layout.height > vidljiva visina` |
| Live: zvuk poslat tek posle Stop-a | čekanje raste sa dužinom diktata — 15.6s na 64.7s zvuka | strimuj u toku snimanja; čekanje padne na 0.0s |
| …a strim provučen kroz ponavljanje | komadi sa mikrofona se čitaju jednom, drugi pokušaj šalje prazno | bez ponavljanja; neuspeo Live diktat propada |
| Krnji komad poslat kao svoj okvir | mikrofon ne isporučuje na granici od 100ms — prepoznavanje se lomi po sredini reči | nosi ostatak u sledeći prolaz |
| Live API: prekid čitanja na `generationComplete` | ta zastavica stiže posle **svake** izgovorene celine, ne na kraju diktata — od 17s govora stigne samo prva rečenica | čitaj dok ne **utihne** (kratak timeout), skupljaj sve `inputTranscription` |
| …a zvuk poslat bez repa tišine | poslednja celina ostane na međurezultatu i nikad se ne finalizuje — izmereno 2 od 3 | dodaj ~2s tišine pre `audioStreamEnd` |
| `selftest.py` zvao Google ma šta bilo izabrano | `./run.sh test` prolazi dok je pravi izvor pokvaren | alat ide kroz isti izbor izvora kao aplikacija |
| `listener.reset()` bezuslovno pri oslobađanju snimka | pritisak za nov diktat dat dok rep prethodnog traje bude obrisan; novo snimanje teče dok prekidač misli da miruje, svaki sledeći pritisak je START bez mikrofona i snimanje ne staje do granice od 120s | `reset(pokrenuto=recorder.pokrenuto)`: briše se samo pritisak stariji od snimka koji se oslobađa |
| Android: pregled uživo sa `maxLines = 6` i gravitacijom na vrhu | posle ~15s govora TextView pokazuje prvih šest redova, nove reči padaju van okvira i prikaz izgleda kao da kasni | `gravity = BOTTOM`, TextView sam skroluje na poslednji red |
| STOP koji stigne dok `_on_start` još čeka mikrofon | `_recorder` je još `None`, pa STOP nema šta da zaustavi — snimanje krene odmah posle njega i **više ne staje**; taster deluje mrtvo | brojač `_starting` i zastavica `_stop_requested`; pokretanje ih pokupi pod istim katancem |

---

## Zašto je nešto tako a ne drugačije

**Google nedosledno vraća valute.** Izmereno: „sto dinara" → `100` (valuta
nestane), „petsto dinara i dvadeset evra" → `500 RSD i 20`. Pravilo `dinara=…`
zato često nema šta da uhvati; hvata se `rsd=…`. Kad Google izostavi valutu,
aplikacija nema šta da vrati.

Ponovljeno 04.09.2026. preko `say -v Lana` (hrvatski glas je fonetski dovoljno
blizak) pravo na endpoint, `lang=sr-RS`:

| izgovoreno | endpoint vrati |
|---|---|
| sto dolara | `100` (valuta nestane) |
| petsto dinara i dvadeset evra | `500 RSD i 20` (samo prva valuta) |
| tri hiljade petsto dinara | `3.500 r` (valuta odsečena) |
| dvadeset procenata | `20%` |
| petnaest minuta | `15 minuta` |
| dvadeset kilometara | `20 km` |
| deset kilograma | `10 kg` |
| deset i trideset | `10:30` |
| dve hiljade dvadeset šeste godine | `2026 godine` (bez tačke) |

Obrazac je jasan: **jedinice i vreme endpoint pogađa pouzdano, valute ne.**
Zato se logika ne sme graditi na tome da valuta stigne; `%`, `km` i `kg` su
pouzdani, `dinara`/`dolara`/`evra` nisu. Redni broj i godina stižu bez tačke,
pa je dodaje model (`gemini-3.5-flash` nad „bilo je 2026 godine" vraća
„Bilo je 2026. godine").

**Google Cloud motor je obrisan.** Davao je prikaz reč-po-reč, ali je tražio
nalog, karticu i `grpcio`. Besplatni endpoint radi za srpski (izmereno 0.93) i
nema podešavanja. Ne vraćaj ga bez izričitog zahteva.

**`gemini-3.5-transcribe-live` je treći izvor transkripcije.** Live API preko
WebSocket-a, isti ključ kao AI obrada (`polish_api_key`), podržava `sr-RS`.

**Obična varijanta `gemini-3.5-transcribe` je isprobana pa uklonjena.**
Besplatne kvote (AI Studio → Rate Limit, 28.08.2026):

| model | RPM | TPM | RPD |
|---|---|---|---|
| `gemini-3.5-transcribe` | 3 | 10K | **25** |
| `gemini-3.5-transcribe-live` | bez granice | 20K | **bez granice** |

Dvadeset pet zahteva dnevno ne znači ništa za svakodnevni rad, a 3 u minuti bi
davilo i bez toga. Live nema ni jednu ni drugu granicu; 20K tokena u minuti je
oko 800s zvuka (25 tokena po sekundi), što diktat ne može da dostigne. Ne
vraćaj običnu varijantu bez izričitog zahteva — `_migrate` zatečeno `"gemini"`
obara na `"google"`.

**Mac direktan unos je opcioni.** Zvuk već ide tokom snimanja; kada je
`gemini_live_insert` uključen, zasebna nit čita privremene i potvrđene delove
paralelno sa slanjem zvuka. Oba idu u isti red za unos, istim tiketom do kraja
sesije. `insert.preview_live` menja samo rep koji je sam upisao u običnom
Accessibility polju; ako polje nije podržano ili korisnik promeni taj rep,
prestaje da menja privremeni tekst. `insert.insert_live` zamenjuje rep
potvrđenom celinom ili koristi dosadašnje kucanje. Kraj tiketa uklanja
nepotvrđeni rep posle greške ili otkazivanja. AI tekstualni prolaz čeka kraj
diktata i zato isključuje upis uživo.

**Okvir i polje su nezavisni.** `overlay.LivePanel` prima `on_update` i pokazuje
rep od 400 znakova. Gašenje okvira ne isključuje `on_interim` ni direktan upis.
`live_diagnostics` prikazuje vremena u tom okviru i kad je prepis skriven;
`dijagnostika.LiveTrace` beleži u `~/Library/Logs/Diktat-live.log` samo slanje,
odgovor i upis, bez sadržaja govora ili ključa. `RedUpisa.on_wait` razlikuje
Gemini kašnjenje od čekanja ranijeg tiketa, a `insert.live_failure_reason`
objašnjava zašto neko polje odbija privremene izmene.

Okvir je `NonactivatingPanel` koji propušta klik, kao i pilula: da fokus ostane
u polju u koje tekst treba da ode. Radna nit samo ostavlja tekst u
`_live_text`, a crta ga `_tick` sa glavne niti — AppKit se iz radnih niti ne
dira.

**Okvir se gasi u trenutku Stop-a, ne kad rep istekne.** Za korisnika je diktat
gotov kad pusti taster; čekanje na `tail_seconds` pa još na zatvaranje toka je
izgledalo kao da prikaz visi. Zato `_on_stop` i `_on_cancel` dižu `_live_off`
(to su niti tastera, pa samo dižu zastavicu), a `_tick` skloni okvir u sledećem
otkucaju od 50ms. Zastavica mora da važi i **posle** sklanjanja: reader još radi
i pošalje poslednju potvrđenu celinu, koja ide u polje ali okvir više ne vraća
na ekran. Skida je tek `_on_start`.

**Server ponekad celoj sesiji ne pošalje nijedan međurezultat.** Izmereno
15.09.2026. na istom snimku (31.7s, tri rečenice), isti kod, sesije u isto
vreme: u 9 od 11 sesija stiže `interimInputTranscription` na ~0.5s, reč po reč
(62-66 poruka); u 2 sesije stignu samo `voiceActivity` i tri `inputTranscription`
(9 poruka). Kad međurezultati stignu, okvir ih nacrta za ~26ms, bez rupa u
tajmeru, pa ni crtanje ni App Nap nisu uzrok. Podešavanja koje ih uključuje
nema (`inputAudioTranscription` prima samo `language_codes`,
`custom_vocabulary`, `mode`). Zato okvir izlazi odmah na početku snimanja sa
„Slušam…": korisnik bar vidi da snimanje traje, a ne čeka prvu potvrđenu
celinu. Ne pokušavaj da ponovo otvoriš sesiju zbog prikaza: zvuk je već poslat,
a druga sesija je dupli saobraćaj. Merenje sa više od šest istovremenih sesija
udara u kvotu („exceeded your current quota").

**Android prikaz uživo je odvojen.** `gemini_live_preview` čita iste Live
poruke paralelno sa slanjem zvuka i pokazuje ih u neaktivirajućem overlay-u.
U polje se ubacuje samo konačan prepis po Stop-u.

**Zvuk se strimuje DOK snimanje traje, ne posle Stop-a.** Izmereno na 64.7s
zvuka: slanje posle Stop-a ostavlja **15.6s** čekanja, slanje u toku **0.0s** —
server stiže u realnom vremenu, pa je prepis gotov u trenutku kad pustiš taster.
Broj prepoznatih celina je isti (11). Čekanje kod „sve odjednom" raste sa
dužinom diktata, pa je na dugom diktatu to jedina stvar koja se oseti.

**Cena je pri tom ista, jer se naplaćuje zvuk, a zvuk je isti.** Izmereno na
22.7s: u oba slučaja ~568 audio tokena i **4 konačna prepisa od 203 znaka**.
Razlika je samo u međurezultatima: 6 poruka (84 znaka) naspram 28 poruka
(869 znakova). Strim traje duže pa ih pošalje više. Da li se oni uopšte
naplaćuju nije objavljeno; i ako jesu, uz besplatan nivo (bez granice RPM/RPD)
to ništa ne menja.

**Strimovanje traži internet DOK snimanje traje, i troši 2,5 MB po minutu.**
Izračunato: 16 kHz × 16 bita = 31 KB/s sirovog zvuka, base64 ga uveća za
trećinu, plus JSON omot — 42 KB/s odlaznog saobraćaja. Live API prima **samo
sirov PCM** (`audio/pcm;rate=16000`), FLAC se ne može poslati, pa je to
dvostruko više nego Google Web Speech uz FLAC (~1,1 MB/min). Ukupna količina je
ista bilo da se šalje u toku ili posle Stop-a — razlika je samo u trenutku.
Ovo je bitno na telefonu: prekid veze usred diktata sada obara diktat, dok je
ranije mreža trebala tek na kraju.

**Mana strimovanja: nema drugog pokušaja.** Komadi sa mikrofona se čitaju samo
jednom, pa `recognize_live_stream` namerno NE ide kroz `_sa_ponavljanjem` —
drugi pokušaj nema šta da pošalje, i takav diktat propada. Privremena kopija na
disku je postojala baš zbog toga i uklonjena je zajedno sa čuvanjem neuspelih
snimaka; ako zatreba ponovljena greška, koristi `./run.sh replay <wav>` nad
snimkom koji si sam napravio.

**Posle strimovanja, sve što se još čeka je NAŠA pauza.** Izmereno na snimcima
koji staju usred govora (8.5s i 26.6s): poslednji prepis stigne **0.5s** posle
Stop-a, i to **ne zavisi od dužine diktata**. Sve preko toga bio je
`LIVE_IDLE_SECONDS`. Ni na 0.8s se ne izgubi nijedna celina — server je stigao
dok se šalje rep tišine.

Zato dva roka umesto jednog:

| rok | kada važi | zašto |
|---|---|---|
| `LIVE_QUIET_SECONDS` (1.0s) | poslednja celina finalizovana | tišina tada stvarno znači kraj |
| `LIVE_IDLE_SECONDS` (3.0s) | međurezultat bez svog finala | celina je u letu, prekid bi je odsekao |

Ukupno čekanje posle Stop-a: **3.5s → 1.5s**, mereno kroz `recognize_live_stream`.

**Najveći razmak između poruka je 0.47s u strim režimu**, a 1.4s u batch režimu
— tamo server pacira sam sebe kroz nagomilan zvuk. Zato se rok sme skratiti tek
uz strimovanje. Tok se uvek završava obrascem
`… FINAL → generationComplete → prazno →` tišina; **`turnComplete` ne postoji**,
pa čistog signala za kraj nema i tišina ostaje jedini.

**`generationComplete` NIJE kraj diktata.** Izmereno na snimku od 19s sa dve
pauze: stigao je **tri puta**, posle svake izgovorene celine. Prekid na njemu je
odbacivao sve posle prve pauze — od 17 sekundi govora stizala je samo prva
rečenica. Čitanje se zato završava **tišinom**: posle zvuka server ne zatvara
vezu nego šalje prazne `serverContent` poruke dok radi, pa stane. Izmereni
razmaci između poruka dok radi su do 0.9s, otud `LIVE_IDLE_SECONDS = 3.0`.

**Bez repa tišine poslednja celina se ne finalizuje.** Izmereno na istom snimku:
bez repa stignu **2 od 3** konačna prepisa, sa 2s tišine sva tri. Zato se pred
`audioStreamEnd` doda `LIVE_TAIL_SILENCE` (2s) nula. Ako i pored toga poslednja
celina ostane samo na međurezultatu, uzima se on — pola prepisa je bolje nego
ništa.

**Zvuk se šalje punom brzinom, ne u realnom tempu.** Izmereno: isti rezultat,
11.5s naspram 28.7s. Ne usporavaj slanje „da bi ličilo na stream".

**Live vraća ćirilicu za `sr-RS`, i to nedosledno** — u istom diktatu i
„тест тест" i „Test test". Projekat je latinični (Android isto), pa
`post_process` prvo poravna pismo kroz `openai.to_latin`.

**Razlog otkaza stiže u CLOSE okviru i mora da se pročita.** Izmereno na živom
endpointu: mrtav ključ se javlja kao `CLOSE 1007: API key not valid`, a ne kao
greška pri rukovanju. Bez čitanja tog okvira korisnik vidi „veza zatvorena" i
nema pojma gde je problem. 1007 se **ne ponavlja** — nosi i pogrešan ključ i
pogrešan `setup`, oba su naša greška.

**Sve je provereno na živom endpointu** (28.08.2026, sa važećim ključem):
rukovanje, `setupComplete` na naš `_live_setup`, prepis kroz `inputTranscription`,
čitanje CLOSE razloga. Snimak od 19s se prepiše za ~9s.

**WebSocket klijent je pisan rukom** (`dictate/wsock.py`), bez `websockets`.
Ceo projekat priča sa mrežom preko `urllib`, a Live API nam treba samo za jedan
tok: pošalji JSON okvire, čitaj JSON okvire, zatvori. `websockets` bi uvukao
asyncio u kod koji je ceo sinhron i nitima vođen.

**GUID iz RFC 6455 je `258EAFA5-E914-47DA-95CA-C5AB0DC85B11`.** Prekucan je
pogrešno iz glave (`…-95CA-5AB0DC85B11D`, slovo `C` odlutalo) i to je prošlo
kroz sve testove okvira — greška se videla tek kao „Pogrešan Sec-WebSocket-Accept"
nad savršeno ispravnim 101 odgovorom. Zato se konstanta proverava **vektorom iz
samog RFC-a** (`dGhlIHNhbXBsZSBub25jZQ==` → `s3pPLMBiTxaQ9kYGzzhZRbK+xOo=`), ne
nasumičnim ključem. Isto pravilo kao za ADTS zaglavlje: što se sklapa bit po bit,
ima test sa poznatim odgovorom.

**`gemini-3.5-live-translate-preview` ne može da zameni naš prevod.** Provereno
28.08.2026. u zvaničnoj dokumentaciji: prima **samo zvuk** („Text input is not
supported"), radi isključivo preko WebSocket Live API-ja, i uvek vraća zvuk —
prepis je samo dodatak (`outputAudioTranscription`). Naš prevod radi nad **već
gotovim transkriptom**, pa mu taj model nema šta da ponudi. Uz to: nema
besplatnog nivoa (ulaz 3,50 $ / izlaz 21,00 $ po milionu tokena, ~0,037 $ po
minutu) i ne prima ni `vocabulary` ni naše uputstvo. Srpski jeste na spisku,
kao `sr` (ne `sr-RS`). Ne pokušavaj ponovo bez
izričitog zahteva — jedini smislen oblik bio bi zaseban režim „diktiram na
jednom jeziku, ubacuje se na drugom" koji zaobilazi ceo postojeći put.

**`pFilter=0` gasi maskiranje psovki.** Ime parametra je **osetljivo na velika
slova** — `pfilter` se tiho ignoriše.

**Gemini Transcribe Live postoji na OBE platforme.** `GeminiStt.kt` i
`WSock.kt` su prevod `dictate/geministt.py` i `dictate/wsock.py` — iste
konstante, isti redosled poruka, isti razlozi. Ako se logika menja, menja se na
oba mesta; testovi postoje i tamo i ovde.

**WebSocket na Androidu je isto pisan rukom**, bez OkHttp. Aplikacija nema
nijednu mrežnu zavisnost (sve ide preko `HttpURLConnection`), a APK je ceo
1,7 MB — biblioteka od par stotina kilobajta zbog jednog toka se ne isplati.

**`org.json` u JVM testovima je prazan kalup.** `unitTests.isReturnDefaultValues`
znači da `JSONObject` vraća podrazumevane vrednosti umesto da parsira, pa je
svaki test nad JSON odgovorom tiho prolazio na praznom. Zato
`testImplementation("org.json:json")` — bez toga provera imena polja ne vredi
ništa.

**Android: bočni taster je prekidač, ne držanje.** Sistem šalje samo
„pokreni"; događaj za puštanje ne postoji.

**Android: `LanguageDetailsReceiver` mora da postoji.** Samsung tastatura pita
servis koje jezike zna; bez odgovora pretpostavi engleski i odbije srpski.
Gboard to ne pita.

**macOS: aplikacija pokrenuta iz Launchpad-a ne sme da čita ~/Desktop.** TCC
to zabranjuje tiho, bez ijednog pitanja korisniku: proces pukne na prvom
`open()` sa `PermissionError`, a pošto nema terminala, ispis ne vidi niko.
Mereno 22.09.2026. na `.venv/pyvenv.cfg`. Dodavanje `NSDesktopFolderUsage‐
Description` u `Info.plist` ne pomaže, jer TCC gleda Python koji se pokreće, a
ne bundle. Zato `make_app.sh install` prepisuje kod i okruženje u
`~/Library/Application Support/Diktat`, gde zabrane ne važe. Isto važi za
Documents i Downloads.

**macOS: bundle se posle `codesign` ne sme dirati.** Jedan `touch` nad
`.app` folderom obori potpis, a macOS tada ubije Python koji aplikacija
pokrene, opet bez ijedne linije u logu. Ako treba osvežiti ikonu u Finder-u,
koristi `lsregister -u` pa `-f`, ne `touch`.

**Provera „da li već radi" ne sme da se osloni samo na `pgrep -f run.py`.**
Taj obrazac hvata svaku komandu kojoj se `run.py` nađe u komandnoj liniji,
uključujući `grep`, `pgrep` i editor otvoren u istom folderu. Aplikacija tada
tiho odustane od pokretanja, što izgleda kao da `open` ne radi. Traži se i da
je proces baš Python (`ps -o comm=`), pa tek onda radna putanja. Ovo je
pojelo pola sata traženja greške na pogrešnom mestu (Gatekeeper, Launch
Services), jer je sama test komanda obarala proveru.

**macOS: ponovni klik na aplikaciju ne pokreće ništa iznova.** Launch Services
pokrenutoj aplikaciji samo pošalje „reopen" poruku. Dok je glavni program
bundle-a bio bash skripta, poruka je padala u prazno, pa se zaglavljena
instanca klikom nije mogla ugasiti (mereno 22.09.2026: posle `open -a Diktat`
ni jedne nove linije u logu). Zato je `Contents/MacOS/Diktat` Swift pokretač
koji na reopen iznova pokrene `Contents/Resources/diktat.sh`, a skripta ugasi
staru instancu. Python ostaje dete pokretača, pa TCC dozvole idu na Diktat.
`exec` Python-a iz skripte NIJE rešenje: reopen tada stiže, ali proces postane
`org.python.python` i dozvole bi se vezale za Python.

**macOS ažuriranje menja samo kod, nikad bundle.** Svaki novi ad-hoc potpis
poništi Accessibility i Mikrofon (izmereno: posle `make_app.sh install` u logu
„This process is not trusted"). Zato `dictate/azuriranje.py` iz GitHub izdanja
menja samo `~/Library/Application Support/Diktat/app` i pokrene se iznova
kroz `os.execv`, u istom procesu. Verzija je u fajlu `VERZIJA`, koji piše
`make_app.sh install` (`git describe --tags`, uz `git fetch --tags` jer se
izdanja prave na GitHub-u) i samo ažuriranje. Mac i Android čitaju isto
izdanje.

**Lokalna instalacija isto menja samo kod** (`Instaliraj.command` ->
`make_app.sh azuriraj`, od 27.09.2026). Pun `install` ide samo kad se promeni
otisak dela `make_app.sh` koji pravi bundle (od „pokretac" do „instalacija",
bez komentara); otisak se pamti u `$DOM/pokretac-otisak`. Prvi otisak je
upisan ručno 27.09.2026, posle provere da instaliran `diktat.sh`, `Info.plist`
i Swift pokretač odgovaraju tadašnjem kodu. Ko menja pokretač ili
`napravi_app`, zna da korisnik posle toga daje dozvole iznova.

**Boja u menu baru ide preko `nsstatusitem.button().setAttributedTitle_`**, jer
`rumps.title` ne ume boju. Font mora biti `monospacedDigit` — inače se širina
naslova menja svake sekunde i ostale ikonice poskakuju.

**`da li` se ne skraćuje.** „da l" izgleda krnje bez „i"; „je l" je ustaljeno i
ostaje. Skraćenica mora da bude oblik koji se i tako piše, ne samo kraći niz.

**Prepoznavanje `svejedno` vraća i rastavljeno**, pa su u spisku oba oblika
(`svejedno` i `sve jedno`). Isto proveri za svaku novu složenicu — jedan oblik
u spisku hvata pola slučajeva.

**„Pošto" ne ide u podrazumevane skraćenice.** Znači i „procenata" i „budući
da", pa bi zamena pokvarila drugu upotrebu. U listi stoji samo `procenata=<%`,
koje je jednoznačno. Isto pravilo važi za svaku reč sa dva značenja.

**Clipboard se ne dira bez potrebe.** Vraćanje starog sadržaja posle lepljenja
ne pomaže: hvatači istorije (Raycast, Maccy, Paste) zabeleže svaku izmenu pre
nego što se stari sadržaj vrati, pa se istorija puni diktatima. Zato macOS
podrazumevano **kuca** tekst (`insert_method: auto`). Izuzetak je tekst sa novim
redom — kucanje ga šalje kao Enter, što u ćaskanju pošalje poruku usred diktata;
takav tekst ide preko clipboard-a. Android isto: `ACTION_SET_TEXT` prvi, PASTE
samo kad se ne zna šta je u polju.

**Skraćenice postoje na obe platforme.** Mac ih je dobio kasno (`dictate/abbrev.py`),
pa se pravila prenose 1:1 iz `Abbreviations.kt` — `<` jede razmak ispred, `~`
je regularni izraz, `{1}` je grupa, poslednji red pobeđuje. Ako se logika menja,
menja se na oba mesta; testovi postoje i tamo i ovde.

**Podrazumevane skraćenice utiču samo na nove instalacije.** Postojeća ima svoja
pravila sačuvana; pokupi nova tek dugmetom u aplikaciji.

**Regex pravila (`~`) primenjuju se pre prostih.** Inače `dolara=$` pojede reč
pre nego što `~(\d+)\s*dolara={1}` stigne da premesti simbol ispred cifre.

**STOP važi za snimanje koje taj pritisak zaustavlja** (27.09.2026). Brzi
STOP, START, STOP: drugi START čeka da rep prvog oslobodi mikrofon, a STOP tokom
tog čekanja je išao na staro snimanje koje se već gasi. Novo je krenulo posle
toga i niko ga nije zaustavljao, prekidač je mislio da miruje, pa je svaki
sledeći pritisak bio START bez mikrofona. Sada snimanje posle STOP-a nosi
`zaustavljen`, STOP nad takvim važi za start koji čeka (`_stop_requested`), a
start koji ga zatekne odustaje (`None`: prekidač se ne dira). Od više startova
koji čekaju kreće samo poslednji (`_start_seq`).

**Tišina dok se snima su dve opcije, ne jedna** (`dictate/zvuk.py` i
`Tisina.kt`, od 27.09.2026, na izričit zahtev). Na telefonu je lako: utišava se
`STREAM_MUSIC`, a pauza je audio fokus (`AUDIOFOCUS_GAIN_TRANSIENT`), pa plejer
sam stane i nastavi; vezano je za `Recorder`, jer svako snimanje završava kroz
njegov `stop()`. Na Mac-u: `utisaj_zvuk` utiša ceo računar
(`osascript`, ~0,4 s) i jedino radi za poziv, koji ne može da se pauzira.
`pauziraj_plejer` šalje taster ⏯. Taj taster je **prekidač**: kad ništa ne
svira, pokrenuo bi poslednju aplikaciju (najčešće Muziku). Zato se šalje samo
kad je sigurno da nešto svira. Samostalni plejeri (Spotify, Muzika, VLC):
CoreAudio (`kAudioHardwarePropertyProcessObjectList`, macOS 14.2+) kaže da
upravo puštaju zvuk. **Google Chrome: JavaScript, ne taster.** Taster je
**pokretao pauziran video** (prijavljeno 27.09.2026): Chrome drži izlaz otvoren
i posle pauze, a Accessibility oznaku kartice „Audio playing"
(`IDS_TAB_AX_LABEL_AUDIO_PLAYING_FORMAT`) još ~2 s, pa je video pauziran pred
diktat izgledao kao da svira; utišavanje ga je sakrilo, a čuo se po trenutak na
startu i stopu. Sada oznaka kartice služi samo kao brz filter (~170 ms), a
`PAUZA_JS` u tim karticama pauzira samo medij koji zaista svira i obeleži ga
(`dataset.diktatPauza`); `NASTAVI_JS` nastavlja samo obeleženo. Traži „Allow
JavaScript from Apple Events" u Chrome-u (Touchpad Switcher ga već koristi) i
dozvolu da Diktat upravlja Chrome-om; bez toga se ne pauzira ništa, razlog ide
u log. Ostali pregledači nemaju pouzdan znak, pa se ne pauziraju. Now Playing
iz MediaRemote je probano: iz našeg procesa vraća „ne svira" i `nil`.
**Vraćanje kasni 2 s** (`ODLOZENO_VRACANJE`): kod brzog niza diktata video i
zvuk su se puštali između svaka dva snimka. Vraća se samo ono što je Diktat promenio: već utišan
računar ostaje utišan. Sve ide kroz jednu radnu nit, redom, a vraćanje ide
pre oslobađanja mikrofona, da ga sledeće snimanje ne pretekne.

**Glasovne komande „novi red" i „novi pasus"** (od 27.09.2026). Google ih vraća
kao obične reči, bez znakova (izmereno sintetičkim glasom kroz isti endpoint).
Pretvaraju se **tek pri upisu** (`insert.insert`, `insert.insert_live`,
`insertNow` na telefonu) i u istoriji, ne u pravilima: pravila i AI obrada rade
red po red i skupljaju razmake, pa bi prelom izgubili, a svako mesto koje dodaje
razmak ili seče tekst bi moralo da zna za njega. Tekst sa prelomom na Mac-u ide
lepljenjem, jer kucan prelom stiže kao Enter i u ćaskanju šalje poruku. Zarez
oko komande nestaje, tačka i upitnik ostaju. Opcija za ovo ne postoji.

**Nabrajanje u crtice kroz uputstvo za pasuse je probano i odbačeno**
(27.09.2026). Dopuna „stavke u nabrajanju u svoj red sa crticom, reči ne
menjaj" je na kratkom nabrajanju davala lep spisak, ali na dugačkom diktatu
(poruke iz razgovora, ~150 reči) Groq GPT-OSS je menjao reči, pa je provera
reči vraćala nedoteran tekst bez ijednog pasusa, a dvaput je vratio i prazan
tekst. Ni izričito „zadrži i reči prvo, drugo, i" nije pomoglo. Staro `PASUSI`
je iste tekstove delilo dobro, i Groq i Gemini.

---

## Kako se proverava izmena

**macOS** — posle svake izmene pokreni aplikaciju i **proveri da je proces
živ**, ne samo da nema greške u prevođenju. Dva pada su uhvaćena samo ovako:

```bash
./run.sh tests           # testovi logike, bez mikrofona i mreze
./run.sh doctor          # dozvole, mikrofon, endpoint
./run.sh test 20         # snimi 20s SA PAUZAMA i ispiši šta je čuo
./run.sh replay ~/x.wav  # pusti postojeći WAV kroz isti put
```

**`test` i `replay` idu kroz IZABRANI izvor**, isti izbor koji radi i
`DictateApp._recognize`. Ranije je `selftest.py` uvek zvao Google, pa je greška
u drugom izvoru prolazila neprimećeno — tako je bug „stane na prvoj pauzi" i
preživeo.

**Dug diktat se testira samo pauzama.** Greška je bila u tome što se prekidalo
posle prve izgovorene celine, a snimak od 5s ima samo jednu — prolazio je uredno.
Zato `./run.sh test 20` izričito traži da praviš pauze, a ispis nosi i **broj
reči na sekundu zvuka**: kratak prepis za dug snimak znači da se nešto izgubilo.

**`replay` je najbrži put do ponovljene greške.** Nad istim WAV fajlom se greška
posmatra bez mikrofona i bez slučajnosti; putanja se navodi ručno, jer
aplikacija zvuk nigde ne čuva. Snimci se mogu i spajati sa tišinom između, da se
dobije diktat sa više celina.

**Android** — release je skupljen R8-om, pa komponente iz manifesta moraju
ostati u `proguard-rules.pro`; inače ih R8 preimenuje i sistem ih ne nađe.
Provera: `aapt2 dump xmltree` nad gotovim APK-om mora da pokaže svih pet akcija.

**Android** — build koji „prođe" ne znači da je izmena unutra. Proveri u dex-u:

```bash
cd android && ./build.sh
unzip -o app/build/outputs/apk/debug/app-debug.apk 'classes*.dex' -d /tmp/dx
strings -a /tmp/dx/classes*.dex | grep 'tvoj-novi-string'
```

Dijakritički stringovi se ne vide (MUTF-8) — traži ASCII delove.
Podigni `versionName` da se na telefonu vidi koja je verzija.

**Logika bez uređaja** — `cd android && ./gradlew test` pokreće 9 JVM testova
nad pravilima za tekst. Koristi ih pre nagađanja: tako je utvrđeno da `<`
ispravno radi, a da je problem bio u sačuvanim pravilima na telefonu.

**Izmena `Abbreviations.DEFAULT` ne stiže na telefon sama** ako je korisnik već
menjao svoja pravila. Uz pravila se pamti snimak podrazumevanih; poklapaju li
se, nova se pokupe tiho.

---

**Glavni prekidač AI obrade ne postoji u modelu, samo kao prečica.** Izabran
alat sam po sebi znači da se AI koristi; pravi prekidač je umeo da stoji
isključen dok su alati izabrani. Bez ključa nema ničega — to je jedini uslov.
Zatečeno `polish: false` pri prvom čitanju **gasi i alate**, da se AI nikom ne
upali sam od sebe.

Prekidač „Uključi AI obradu" u prozoru podešavanja je zato izveden iz alata,
isto kao „Pravilno": `config.ai_obrada` čita da li je ijedan izabran, a
`config.postavi_ai_obradu` gasi sve i **pamti zatečen izbor** (`ai_pre`), pa ga
paljenje vraća. Ne uvodi novi ključ koji bi mogao da laže, a sklanja pet redova
sa ekrana jednim klikom.

**Alati AI obrade su nezavisni; uputstvo se sklapa od izabranih.** Sređivanje
(interpunkcija, velika slova, kvačice) je samo jedan od njih. Kad ono nije
izabrano, modelu se **izričito zabranjuje** da dira interpunkciju — inače je
dodaje svejedno, jer mu je to najočekivanija radnja nad sirovim transkriptom.
Isto važi za prelamanje: bez `NE_PASUSI` lomi tekst u redove i kad pasusi nisu
traženi. Nijedan alat izabran = nema poziva; `_formal()` tada mora da bude
`False`, inače diktat visi čekajući prazan poziv.

**Sirov tekst ide modelu samo kad on sređuje.** Ako sređivanje nije izabrano,
naša pravila (skraćenice, kvačice, interpunkcija) moraju da odrade svoje pre
slanja — i **ponovo posle njega**. Model sređuje tekst čim prepisuje rečenice,
makar mu bilo zabranjeno: sažimanje ih vraća pravopisno uredne, sa velikim
slovima i interpunkcijom. Uputstvo to ne rešava pouzdano, pa presuđuju pravila
u kodu. Pravila se tada primenjuju **po pasusu**, jer `strip_punctuation`
skuplja razmake i pojeo bi prazne redove.

**Formalni režim zove model JEDNOM, na kraju diktata.** Po segmentu bi model
video krhotine i izmišljao krajeve rečenica, a poziva bi za deset minuta bilo
oko sto pedeset umesto jednog. U tom režimu tekst ide modelu **nedirnut** —
skraćenice i skidanje kvačica mu otežavaju čitanje.

Izmereno na istom zadatku: `gemini-flash-lite-latest` ~1.0s i ne dira reči;
`gemini-3.5-flash` isto ali ~12s; `gemma-4-31b-it` prepisuje uputstvo umesto da
ga izvrši. Provera vernosti: doteran tekst sveden na mala slova bez kvačica i
interpunkcije mora da se poklopi sa ulazom.

**`gemini-3.5-flash` primetno bolje sređuje od `flash-lite`.** Izmereno na istim
ulazima (04.09.2026):

| ulaz | `gemini-3.5-flash` | `gemini-flash-lite-latest` |
|---|---|---|
| `da li je ovo tačno nzm još` | `Da li je ovo tačno? Ne znam još.` | `Da li je ovo tačno, nzm još.` |
| `popusti je 20%` | `Popust je 20%.` | `Popusti je 20%.` |
| `ovo je 3500 r` | `Ovo je 3500 RSD.` | `Ovo je 3500 r.` |

Flash ispravlja i ono što lite propušta, ali na besplatnom nivou lako udari u
429 (izmereno: tri uzastopna poziva prolaze, četvrti pada). Zato podrazumevani
ostaje `flash-lite`; flash je izbor kad je tačnost preča od kvote.

**Model ne može da ispravi reč koja je gramatički ispravna.** Izmereno: nivo
`correct` sređuje neslaganja (`sa kolega` → `sa kolegom`, `kako sam ocekivali`
→ `očekivao`), ali `ne registrujem` umesto `ne registruje` ostaje — rečenica
nema greške pa model nema po čemu da posumnja. Ne pokušavaj to jačim promptom;
tada počne da prepravlja ono što je bilo tačno.

**Google ne nudi uvid u preostalu kvotu.** Ni jedan endpoint ne vraća koliko je
zahteva ostalo, pa se broji lokalno (`polish_count` + `polish_count_day` na
Mac-u, `polish_count` + `polish_day` u `SharedPreferences` na Androidu). Ne
troši pozive na „proveru stanja" — takve provere nema.

**Svaki otkaz modela mora da završi nedoteranim tekstom.** 404 povlači jedan
pokušaj sa `DEFAULT_MODEL` (model se ukine ili preimenuje), sve ostalo pada na
sirov transkript. Diktat ne sme da propadne zato što je AI dodatak zakazao.

**Filter sadržaja ume da odbije bezazlen tekst.** Izmereno: „deca su otisao u
skolu" → `PROHIBITED_CONTENT`, odgovor bez `parts`. Uvek proveri `finishReason`
i vrati nedoteran tekst — diktat zbog toga ne sme da propadne.

**Gemma nije upotrebljiva za ovo.** `gemma-4-26b-a4b-it` i `-31b-it`: 13–15s i
vrate 200–300 reči objašnjenja umesto obrađenog teksta od 28 reči, i sa
sistemskim uputstvom i bez njega.

**API ključ nikad ne ide u git.** macOS: `config.json` (ignorisan). Android:
`SharedPreferences`. Ni u `config.example.json`, ni u poruci commita.

**Ni kao „podrazumevana vrednost".** Ugrađeni ključ je duže vreme stajao u
`dictate/config.py` i `Config.kt`, uz obrazloženje da nova instalacija odmah
radi. To je dvostruka greška: svaka kopija aplikacije troši tuđi nalog, a
korisnik nema po čemu da primeti da mu ključ fali, pa svoj nikad i ne unese.
Uz to ključ ostaje u istoriji commita zauvek, i brisanje iz fajlova ga ne
uklanja. Podrazumevana vrednost je `""` na obe platforme; zatečen ključ u
`config.json` i `SharedPreferences` se ne dira.

**Javni Chromium ključ u `webstt.py` i `WebStt.kt` je izuzetak.** On nije ničiji
nalog, isti je u svakoj Chromium instalaciji i bez njega besplatni Web Speech
endpoint ne radi. Zato u oba fajla stoji komentar da se ne obriše u nekoj
budućoj čistki ključeva.

**Provera snimka drugim modelom je uklonjena** (22.09.2026, na izričit
zahtev). Gemini koji sluša snimak i Groq Whisper uz spajanje preko GPT-OSS
davali su lošije izlaze od prvog prepisa, a slali su isti zvuk dva puta. Tok,
uputstva modelima, merenja i commit u kome je kod poslednji put postojao su u
`docs/provera-snimka.md`. Ne vraćaj je bez izričitog zahteva. Groq ostaje kao
model za AI obradu teksta (`groq.manipulate_text`), bez zvuka.

**Skraćenice i strani nazivi su najslabija tačka endpointa.** Izmereno: „AI"
postane „pa" ili „i", „Gemini" postane „gemini", „na Androidu" postane „na and".
Zato postoji `vocabulary`, spisak pojmova. Danas ga dobija Gemini Live kao
pomoć pri prepoznavanju; merenje iz vremena provere snimka (WER 0.197 → 0.080)
je u `docs/provera-snimka.md`.

**Endpoint sam piše većinu engleskih reči izvorno.** Izmereno: `deploy`,
`build`, `push`, `screenshot`, `dashboard` prolaze bez pomoći. Greši na
**skraćenicama** (`AI` → `pa`/`i`) i na oblicima koji zvuče srpski (`brenč`).
Uputstvo provere snimka je zato imalo i pravilo („engleske reči piši
izvorno") pored spiska: samo pravilo je jednom dalo nepostojeće
`repositorijum`, pa su išli zajedno. Isto važi za svako buduće uputstvo.

**Pouzdanost endpointa nije merilo tačnosti.** Izmereno: prepis sa odsečenom
rečju („...sastanak sa kolegama iz kragu") prijavljen sa 0.93, isto koliko i
tačan. Zato je „šalji samo kad je pouzdanost niska" podrazumevano isključeno —
štedi podatke, ali ne hvata greške. Ne gradi logiku koja veruje tom broju.

**FLAC na Mac-u ide preko `ffmpeg`-a, ako ga ima.** Python nema ugrađen enkoder,
a dodavati zavisnost zbog uštede nije vredno. Mereno: 132 KB → 84 KB (36% manje),
isti prepis i ista pouzdanost. Bez `ffmpeg`-a se šalje PCM kao i pre — ušteda ne
sme da obori diktat.

**Modelu ide AAC, endpointu FLAC.** Izmereno na istom snimku: WAV 139 KB, FLAC
85 KB, **AAC 32 kbps 18 KB** — prepis identičan u sva tri. Model gubitno
sažimanje ne primeti, a na telefonskom uplinku je baš ta veličina bila glavni
razlog čekanja. Endpointu se AAC **ne sme** slati: prima samo PCM i FLAC.
Kašnjenje modela je pri tom skoro isto za sve (`flash-lite` 1.9–2.1s,
`2.5-flash-lite` 1.3s), pa se ubrzanje traži u veličini, ne u izboru modela.

**ADTS zaglavlje se piše rukom.** `MediaCodec` vraća sirove AAC okvire bez
kontejnera; ispred svakog ide 7 bajtova zaglavlja, inače je tok neupotrebljiv.
Zato postoji `AacHeaderTest` — ta računica se ne menja bez testa.

**Završna podešavanja se u formalnom režimu primenjuju POSLE modela.** Tekst mu
ide nedirnut (tako bolje čita), pa bi inače potpuno izostala — korisnik to vidi
kao „skraćenice su prestale da rade". Posle njega idu **spoji hiljade,
skraćenice i skidanje kvačica**; mala slova i brisanje interpunkcije **ne** —
to je baš posao koji je model dobio, pa bi jedno gasilo drugo.

**Svaki diktat ima svoju sesiju.** Nov diktat sme da počne dok se prethodni
obrađuje, pa se tekst i zvuk drže **po sesiji**: u zajedničkoj kanti bi dva
diktata završila u jednom pozivu i zalepila se spojena. Završetak se meri po
sesiji (`_pending_by`), ne po tome da li mikrofon radi — čekanje na miran
mikrofon je upravo ono što ih je spajalo.

**Zvuk se modelu šalje u poznatom formatu.** `inline_data` prima `audio/wav` i
`audio/flac` (provereno); sirov PCM ne. base64 uveća zvuk za trećinu, pa provera
snimka udvostručuje saobraćaj — otud odvojen prekidač, a ne stalno ponašanje.

**Grupa se pali i gasi prekidačem koji je IZVEDEN iz svojih stavki.** Tako rade
i „Uključi AI obradu" i „Uključi lokalna pravila": stanje se čita iz samih
alata (`config.ai_obrada`, `config.pravilno`), gašenje pamti zatečen izbor
(`ai_pre`, `pravilno_pre`), a stavke se tada i sklanjaju sa ekrana. Zaseban
upisan prekidač bi mogao da se raziđe sa stavkama i da laže.

**„Pravilno" je prečica nad prekidačima pravila, ne još jedno podešavanje.**
Mala slova, brisanje interpunkcije, „samo zarezi", skidanje kvačica i
skraćenice: svaki od njih udaljava tekst od pravopisa, pa „pravilno" znači: svi
ugašeni. Četiri
klika za prelazak između dva stanja su četiri prilike da se jedan zaboravi, pa
tekst izađe na pola puta. Kvačica se **izvodi** iz ta četiri, nikad ne pamti
zasebno: inače bi ručno gašenje jednog ostavilo nad-prekidač da laže. U prozoru
podešavanja isti prekidač nosi ime „Uključi lokalna pravila" i prikazan je
obrnuto (uključeno = pravila rade), jer se grupa tako i sklanja.

**Gašenje vraća ono što je bilo, ne podrazumevano.** `ascii_diacritics` je
podrazumevano isključen, pa bi povratak na podrazumevano tiho ukinuo izbor
onome ko ga drži upaljenog. Zapamti se samo pri **prelasku**; drugi poziv nad
već pravilnim stanjem ne pamti ništa, jer bi zapamtio sve ugašeno i povratak ne
bi vratio ništa. Odluke stoje u `Pravilno.kt` i `config.pravilno` /
`config.postavi_pravilno`, odvojene od `SharedPreferences` i `config.json` baš
zato što `Context` u JVM testovima vraća podrazumevane vrednosti, pa bi test
nad `Config`-om tiho prolazio na praznom.

**Dugme na piluli sme da se klikne jer prozor nije fokusabilan.** Pilula je
`FLAG_NOT_FOCUSABLE`, pa dodir stiže dugmetu a fokus ostaje u polju u koje
tekst treba da se upiše. To je ista zastavica zbog koje pilula uopšte postoji u
tom obliku; da je nema, klik na dugme bi oduzeo fokus i prepoznat tekst ne bi
imao gde da ode. Natpis nosi stanje (`Aa` pravopisno, `aa` kako si izgovorio):
pilula se gleda krajičkom oka usred diktata, gde dva slova kažu više nego bilo
koji simbol. Cena je što dugme širi prozor, a prozor guta dodire ispod sebe —
zato je usko (46dp) i stoji levo od brojača, uz samu ivicu.

**Izgled teksta ima dva stanja, ne tri prekidača.** „Sredi tekst", „sve malim
slovima" i „bez interpunkcije" su mogli da budu uključeni istovremeno, a ishod
je zavisio od redosleda u kodu. Sada je `text_style`: `spoken` (podrazumevano)
ili `written`, a `lowercase`, `strip_punctuation` i `polish_tidy` se iz njega
**izvode**. `raw` je postojao pa uklonjen — bio je treći ishod za isto pitanje.
Ne vraćaj ih kao zasebna podešavanja.

**Ispravljanje grešaka je deo sređivanja, ne izbor.** Nivo „samo oblikuj"
(`polish_level`) niko nije koristio, a prekidač je stajao siv jer zavisi od
sređivanja. Sve što model radi nad tekstom stoji u jednoj grupi (AI), uključujući
i „bez kvačica" koje se primenjuje posle njega. Naziv prekidača ne pominje
kvačice: njih vraća samo prepoznavanje, a skida ih zaseban prekidač — dva
mesta za istu stvar zbunjuju.

**Zatečena podešavanja se prevode, ne brišu.** `_migrate` (Mac) i `Config.textStyle`
(Android) izvode stil iz starih ključeva pri prvom čitanju. Isto važi za svako
buduće spajanje podešavanja — korisnik ne sme da izgubi ono što je namestio.

**„Sažmi u tačke" i „podeli na pasuse" se isključuju.** Oba odgovaraju na isto
pitanje — kako je tekst prelomljen — pa tačke pobeđuju kad su izabrane. Alat
prepisuje rečenice, zato mora u `_sme_da_menja` i isključuje granicu „ne
preformuliši"; uz njega tekst završava **novim redom** umesto razmakom, da
sledeći diktat počne svoju tačku.

**Uz broj napisan REČIMA jedinica mora imati bar dva slova.** „jednom" je po
spiskovima „jedno" + „m", pa ga je `_SLEPLJENA_JEDINICA` lomila u „jedno m".
Isto „stos" („sto" + „s"), „stom" i „trim". Prekidač za skraćenice tu ne pomaže:
`normalize_spoken_numbers` radi i kad su skraćenice isključene, jer prekidač
gasi samo korisnička pravila zamene. Jednoslovne oznake (`m`, `h`, `s`) su zato
izbačene iz tog pravila; uz CIFRU ostaju, jer cifra ne može da napravi reč.
Ništa se ne gubi: prepoznavanje nikad ne vrati „petm" ni „trih", nego „pet
metara" ili „5 m". Mereno nad 2752 različite reči iz `CLAUDE.md` i `README.md`:
pre popravke su se lomile tri (`jednom`, `JEDNOM`, `trim`), posle nijedna, a
jedina preostala izmena je namerna (`minuta` → `min`). Isti test pokreni za
svaku buduću jedinicu na spisku, jer se sudar sa običnom rečju ne vidi drugačije.

**Uz cifru se lepi samo kratka oznaka, nikad cela reč.** „100dolara" i
„500dinara" izgledaju kao greška. Ranije je `_CIFRA_UZ_JEDINICU` lepio svaku
jedinicu sa spiska, pa je `normalize_spoken_numbers` razdvajala „100dolara" u
„100 dolara", a isti prolaz bi ih odmah zalepio nazad. Sada lepe samo `min`,
`sek`, `din`, `km`, `kg`, `m`, `h`, `s`. Troslovne oznake valuta (`eur`, `usd`)
ostaju sa razmakom, isto kao „5000 RSD" iz korisničkog pravila bez „<".
Provereno i da model to ionako poništava: `gemini-3.5-flash` nad „15min" vraća
„15 minuta", nad „20km" vraća „20 km".

**`%` se ne briše.** Izmereno na živom endpointu: „popust je dvadeset procenata"
vraća se kao „popusti je 20%", pa je brisanje `%` jelo jedini trag jedinice.
Model to ne može da nadoknadi, jer u tekstu koji dobije procenta više nema.
`$` i `€` nikad nisu ni bili u spisku za brisanje; sada je i `%` van njega.
Ostali simboli (`# & * + < = > @ ^ _ | ~`) se i dalje brišu.

**Znak između dva slova postaje razmak, ne ništa.** Uz stil „izgovoreno" se
interpunkcija briše, pa je „gotovo je.sada" postajalo „gotovo jesada". Zato
`strip_punctuation` prvo pretvori `.` `,` `:` `;` `!` `?` `…` koji stoji između
dva slova u razmak, pa tek onda briše ostatak. Apostrof i navodnici namerno
NISU u tom pravilu: „ć'š" mora da ostane jedna reč, ne „ć š". Ovo je isti kvar
koji uz pisani stil rešava `capitalize_sentences`, samo na drugom kraju: tamo se
znak zadržava, ovde nestaje, a razmak treba u oba slučaja.

**Veliko slovo posle tačke je naš posao, ne modelov.** Uz pisani stil model
propusti granicu rečenice, a ume i da slepi dve („prethodnu.Četvrta"), pa
`capitalize_sentences` dodaje razmak i podiže slovo. Tačka NE završava rečenicu
kad iza nje stoji cifra (godina `2026.`, redni broj `5.`, verzija `3.5`), kad je
reč pred njom skraćenica sa spiska (`npr.`, `itd.`, `tzv.`) ili inicijal (`M.`).
Razmak se ubacuje samo ispred VELIKOG slova: malo slovo posle tačke je po
pravilu ime fajla ili domen (`config.json`, `google.com`) koji ne sme da se
raskine. Upitnik i uzvičnik nemaju te izuzetke, u imenima fajlova ne postoje.
Prvo slovo komada se ne dira: diktat se seče na pauzama, pa sledeći komad ume
da bude nastavak rečenice. Pravilo postoji na obe platforme
(`webstt.capitalize_sentences`, `TextPolish.capitalizeSentences`), sa istim
spiskom skraćenica i istim testovima.

**Naša pravila ne smeju da spajaju redove.** `strip_punctuation` skuplja
razmake, pa je spisak tačaka završavao u jednom redu — a crtica, koja se tada
nađe između dva razmaka, i sama nestane. Pravila idu **red po red**
(`text.split("\n")`), ne po pasusima. Ovo se vidi samo uz stil „izgovoreno":
uz „sređeno" se pravila ne primenjuju, pa je greška dugo bila nevidljiva.

**„Podeli kad je jasnije" model ne posluša.** Izmereno na istom tekstu: meko
uputstvo daje 4–5 tačaka sa najdužom od 20–21 reči; izričita granica
(„dvanaest reči") uz spisak veznika daje 8 tačaka sa najdužom od 10–11. Kratak
diktat se pri tom ne cepa — jedna rečenica ostaje jedna tačka. Kad model treba
nešto da deli ili broji, mora da dobije **broj**, ne opis.

**Svaki alat koji skida ili prepisuje reči mora u `_sme_da_menja`.** Tačke i
izbacivanje ponavljanja tu spadaju — inače provera vernosti obori ceo izlaz jer
se reči razlikuju od ulaza. Isti alati isključuju granicu „ne preformuliši",
koja bi im protivrečila. (Prevod je bio treći takav alat; uklonjen je zajedno sa
poljem „Jezik izlaza".)

**AI prepoznavanje i AI obrada su odvojene sekcije.** Prvo šalje ZVUK i traje
~10s na 20s diktata; drugo šalje samo tekst i vraća se za sekundu. Držati ih
zajedno je krilo tu razliku. Obična podešavanja (`Tekst`) idu **posle** AI-ja i
imaju poslednju reč — to mora da piše u samoj kartici, ne samo u dokumentaciji.

**Ono što je model usput sredio ne preskače izbor korisnika.** Prolaz u kome
model sluša snimak vraća tekst sa tačkama i upitnicima; ranije se zbog toga
preskakalo pravilo za stil `spoken`, pa je znak pitanja bio tu kad je provera
snimka uspela, a nestajao kad nije (predugačak diktat, otkaz poziva). Odluku
donosi **samo** `text_style`, nikad „model je već formatirao".

**Meni se posle klika sam zatvara i to se ne može isključiti.** NSMenu nema
javni API za to; jedini način je da se odmah otvori ponovo
(`button.performClick:` sa malim odlaganjem). Otvara se na prvom nivou, pa se u
podmeni ulazi još jednom — to je granica, ne propust.

**Lista mikrofona se osvežava iz delegata podmenija** (`menuNeedsUpdate:`), ne
ručnom stavkom. Sam snimak to nikad nije pogađalo — uređaji se osvežavaju pred
svaki diktat — ali je izbor u meniju lagao dok se slušalice priključe.

**Ono što radi naš kod ne stoji u AI grupi.** „Bez kvačica" i skraćenice ne
traže model ni ključ i rade i kad je AI isključen — zato imaju svoj podmeni
`Tekst`. U AI grupi ostaje samo ono što model zaista radi. Isti test za svaku
buduću stavku: da li radi bez ključa?

**Objašnjenja stoje iza dugmeta „i", ne ispod svake stavke.** Ekran je inače
dvostruko duži nego što treba, a opisi se čitaju jednom pa nikad više.

**Podešavanje koje uvek stoji isto nije podešavanje.** Maskiranje psovki,
sažimanje zvuka, „snimaj samo kad ima polja za unos" i vraćanje clipboard-a su
postali konstante — svaki je imao jednu razumnu vrednost i nikad drugu. Isto
važi i za polja koja se popune jednom (`vocabulary`, `polish_model`): ostaju u
`config.json` odnosno `SharedPreferences`, ali ne i na ekranu.

**Ono što se ne koristi — izlazi.** Uklonjeni su emotikoni (cela logika, uz
testove), izbor ulaznog jezika, ponavljanje neuspelih diktata iz menija,
otvaranje `config.json` i stavka sa statusom: menu-bar ikonica već pokazuje
stanje. U istom duhu su 13.09.2026. uklonjeni: **jezik izlaza** (prevod, na obe
platforme, uz `PREVOD` uputstvo i `output_language`), **lokalno čuvanje
neuspelih snimaka** (`dictate/pending.py`, `PendingStore.kt`, `pending_dir`),
**desetodnevna procena koristi** (`dictate/utility.py`, `Utility*` u
`Config.kt`, obe kartice) i **dijagnostika u prozoru podešavanja** (prekidač
`debug` i otvaranje loga; sam ključ ostaje u `config.json` za razvoj). „Spoji hiljade" i „razmak na kraju" su uvek uključeni, pa nisu
podešavanja nego ponašanje. Podešavanje koje stoji **sivo** je gore od
nepostojećeg: „ispravi greške" se sada ne vidi dok stil nije „Sređeno".

**Meni je grupisan po pitanju na koje odgovaraš**, ne po tome kad je šta
nastalo: Snimanje (kako), Tekst (kako izgleda), AI (šta model radi). Pre toga je
bilo 12 stavki u ravnom spisku i 11 kartica; sada 5 podmenija i 8 kartica.

**Klik na ikonicu otvara podešavanja, drugi klik ih sklanja.** Padajući meni je
bio međukorak do prozora u kome je ionako sve; zato `_StatusClickDelegate`
skida meni sa statusne stavke (`item.setMenu_(None)`) i zove `_toggle_settings`.
Dok se snima, isti klik je rezervno „Zaustavi snimanje".

**Prozor podešavanja je jedan ekran u tri kolone, bez kartica** (od
22.09.2026, na izričit zahtev). Kartice su krile ključeve i istoriju iza
klika, a sve staje odjednom: kolone su visoke ~350-460 px. Kolone su
1) mikrofon, prepoznavanje, dozvole, 2) AI obrada i lokalna pravila,
3) ključevi i istorija. Zaglavlje ima tri dugmeta na sredini i ukupno vreme
ispod njih. Prozor ne menja veličinu rukom: širina je zbir kolona, a visinu
postavlja `_rasporedi` po najvišoj koloni, uz fiksnu gornju ivicu, pa se
prozor sam produži kad se uključi grupa sa više stavki. Skrol postoji samo za
ekran niži od sadržaja.

| pravilo | zašto |
|---|---|
| dokument je `isFlipped` | AppKit računa od dna, pa je sadržaj kraći od prozora padao na dno i ostavljao praznu polovinu iznad sebe |
| kolona je široka 330 px | tri kolone staju na ekran od 13" (prozor 1142 px), a polja za ključeve nisu rastegnuta |
| na Mac-u se nedostupno **zatamni**, ne sklanja (od 22.09.2026, na izričit zahtev) | na jednom ekranu se vidi sve što postoji; red pamti uslov (`vidljivo`), a `_omoguci` ga gasi i spusti mu providnost na 40%. Stvarno nestaju samo redovi sa `sakrij=True`: upozorenja o dozvolama, istorija i sačuvani snimci. Telefon i dalje sklanja |
| dozvola se traži samo kad fali | „Otvori Accessibility" nad odobrenom dozvolom ne radi ništa; stanje se čita iz `hotkey.accessibility_granted` i `audio.microphone_granted` |
| `NSApplicationActivationPolicyRegular` dok je otvoren | menu-bar aplikacija je `Accessory`, pa joj se prozor ponaša kao panel iznad tuđeg, bez svog mesta u Dock-u i Cmd+Tab-u; po zatvaranju se vraća na `Accessory` |
| klik u drugu aplikaciju zatvara prozor, kao Esc (od 27.09.2026, na izričit zahtev) | prati se `NSApplicationDidResignActiveNotification`, ne gubitak fokusa prozora: klik na našu ikonicu u traci menija ne gasi aplikaciju, pa ikonica i dalje radi kao prekidač. „Otvori Accessibility" zato zatvori prozor, jer se otvara druga aplikacija |
| Esc zatvara prozor kao ⌘W, i dok je kursor u polju (od 27.09.2026, na izričit zahtev) | hvata se u `_Prozor.sendEvent_`, pre polja: polje bi Esc inače progutalo kao „dopuni reč“. Otvoren padajući meni Esc zatvara sam, prozor ostaje |
| klik na stavku istorije kopira, zatvori prozor i nalepi (od 27.09.2026, na izričit zahtev) | `_open_settings` pamti aplikaciju koja je bila ispred (`_pre_prozora`); posle klika joj se vraća fokus, a ⌘V ide tek kad ona stvarno bude ispred (najduže 1,5 s). Gde nema polja za unos, ⌘V ne radi ništa, a tekst ostaje u clipboard-u. Tekst se kopira sa razmakom na kraju, kao posle diktata (i na Androidu) |

**Prvi klik na ikonicu je čekao ~2,3s.** Izmereno 22.09.2026: prvi poziv
`audio.microphone_granted` učitava AVFoundation i traje **2057ms**, gradnja
prozora još 282ms, a svako sledeće osvežavanje ~30ms. Zato se AVFoundation
učita u pozadinskoj niti odmah po pokretanju, a prozor napravi unapred
(`SettingsWindow.pripremi`) iz `_tick`, dok se ne snima. Otvaranje je posle
toga 68ms.

**Prozor ima svoj glavni meni** (`_glavni_meni`), iako ga menu-bar aplikacija
inače nema. macOS prečice ne vezuje za prozor nego za stavke glavnog menija,
pa bez njega ⌘W nije zatvarao prozor, a ⌘V nije lepio ključ u polje. Stavke
nemaju `target`, pa idu prvom u lancu koji ume da ih izvrši.

Prva verzija je meni postavljala samo „ako glavnog menija nema", i u
aplikaciji ⌘W i dalje nije radio: macOS sam napravi podrazumevani meni sa
jednom stavkom („Python") čim aplikacija postane `Regular`, pa se naš nikad
nije postavio. Sam prozor u probnom procesu je radio, pa je greška prošla
proveru. Sada se naš meni prepoznaje po naslovu (`NASLOV_MENIJA`), a prozor
(`_Prozor.performKeyEquivalent_`) prečice hvata i sam, nezavisno od menija.
Provereno 22.09.2026. na instaliranoj aplikaciji: `osascript` ⌘W zatvori
prozor, Diktat ostaje u traci menija. Prečicu uvek proveravaj na pravoj
aplikaciji, ne na probnom prozoru.

**„Zaustavi snimanje" u zaglavlju je sivo, ne sklonjeno**, dok nema šta da se
zaustavi: dugme koje iskače pomera ostala dva. Trenutna verzija stoji
u natpisu dugmeta za ažuriranje, a pun ishod provere u njegovom tooltip-u.

Raspored se ne upisuje kao fiksna visina dokumenta. Ranije je stajala konstanta
(`DOCUMENT_HEIGHT = 2450`) koja se razilazila sa sadržajem pri svakoj izmeni;
sada je visina zbir redova koji se trenutno vide.

## Endpoint

```
POST https://www.google.com/speech-api/v2/recognize
     ?client=chromium&lang=sr-RS&key=<javni>&pFilter=0
Content-Type: audio/l16; rate=16000
```

Telo je sirov 16-bit PCM **ili FLAC** uz `audio/x-flac; rate=N` — isključivo taj
zapis tipa, jer bez `rate=` i sa `audio/flac` vraća 400. FLAC štedi 36–42%.
Opus je odbijen. Odgovor je **više JSON linija**, prva obično prazna.
~31 KB po sekundi govora. Praktična granica ~30s po zahtevu. Izmereno: 20/20
uzastopnih i 5/5 paralelnih zahteva prolazi, bez 429.

Nedokumentovan je i ključ je javni — Google ga može ugasiti bez najave. Kod već
hvata 403/429 sa jasnom porukom.
