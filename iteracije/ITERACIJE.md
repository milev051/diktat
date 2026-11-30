# Iteracije

## 2026-11-25 11:30 · okvir uživo
- **Citat korisnika:** „modifikuj diktat app da se ipak vidi pozadina umesto ovako tekstualnog prikaza, neka bude fiksna sirina ona teget kao sto je bilo na verziji 1.7“, pa posle snimka: „to odradi isto i za telefon mada moze biti cela crna pozadina ne mora ovako teget, i objavi na git“.
- **Razlog:** titl sa trakom po redu (1.87) izgledao je kao go tekst preko ekrana.
- **Urađeno:** 1.89 vraća karticu fiksne širine kao u 1.76 (Mac teget #1F2933). 1.90: telefon crna kartica 95 %.
- **Dokaz:** snimci u Agent Desk data/prilozi/59ba6773…/ (mac-okvir-1.89.png, telefon-okvir-1.90.png, približan render; pravi snimak sa telefona nije napravljen jer telefon nije na adb-u).
- **Status:** zadržano (zamenjuje titl iz 1.87).

## 2026-11-27 07:50 · okvir uživo, žuto, interpunkcija
- **Citat korisnika:** „da li mozes i na telefonu staviti onu teget pozadinu takodje ovo zuto se cesto pojavljuje cak i kada ne izgovaram nista malo duze vreme tako da nije uvek da se radi o cekanju vec uvek kada je tisina i to mi nije jasno ali nebitno sto se tice ovih booleana stavi boolean za interpunkcijske znake posto su sada uglavnom iskljuceni a na kompjuteru i na telefonu bi bilo dobro da mogu da selektujem da ih ukljucim ili iskljucim isto kao sto su ovi ostali“
- **Razlog:** teget lepši od crne; žuto u tišini zbunjuje; interpunkcija ponekad potrebna.
- **Urađeno:** telefon teget (zamenjuje crnu iz 1.90); novo pravilo kašnjenja na Macu i telefonu; prekidač „Punctuation” na oba.
- **Dokaz:** data/prilozi/59ba6773…/telefon-okvir-1.91.png (približan render po merama iz koda); testovi test_kasnjenje.py i KasnjenjeTest.kt. Snimak podešavanja nije napravljen: render prozora van ekrana je prazan, a prozor Diktata nije dostupan za snimanje.
- **Status:** zadržano.

## 2026-11-27 07:55 · interpunkcija u negaciji, dugi pritisak za meni
- **Citat korisnika:** „stavi ipak da je ovo za interpunkcijske znake u negaciji da bi bilo iskljuceno sa ovim ostalim tj ukljuceno posto su ove opcije ostale uglavnom ukljucene pa da bi se izjednacilo i takodje namesti da ukoliko taster za diktiranje drzim 1 sekundu tj 0,5 sekundi da se ukljuci meni za diktat da ne moram da palim ovu aplikaciju ukoliko hocu meni ili mozda cak da napravimo da se restartuje aplikacija ukoliko zabaguje takodje kada se prikaze meni kao da se ponovo pokrene u stvari ne to nema potrebe neka bude to svakako kad se pokrene aplikacija a ovo samo neka bude otvaranje menija“
- **Razlog:** prekidači treba da budu iste logike (uglavnom uključeni); meni bez otvaranja aplikacije.
- **Urađeno:** „Remove punctuation” (zamenjuje „Punctuation” iz 1.91); Mac: drži 0,5 s = meni; telefon: dugi pritisak na pločicu = meni. Restart nije dodat.
- **Dokaz:** tests/test_hotkey.py (DugiPritisak), test_compact_desktop.py. Snimak nije napravljen: prozor podešavanja se van ekrana ne iscrtava, telefon nije na adb-u.
- **Status:** zadržano.

## 2026-11-28 21:20 · ključ u meniju, direktan upis, limit
- **Citat korisnika:** „Nisam siguran samo gde se na ... aplikaciji za kompjuter unosi ključ za Soniox. Pošto nemamo input polje.” · „Ili da kada otvorim diktat da se gore desno pojavi ikonica da kada kliknem na nju da se pojavi to.” · „dodaj opcije i za komp i za telefon, da mogu da uključim da se ovo što se snima direktno upisuje u polje za unos. … Zapravo, stavi ga ipak na sat vremena.”
- **Razlog:** na Macu nije bilo polja za Soniox ključ; korisnik hoće tekst u polju dok govori; duži diktati.
- **Urađeno:** ikonica ključa (Mac), „Insert while speaking” (oba), limit 1 h (Gemini 14 min). Dugo držanje bočnog tastera nije moguće.
- **Dokaz:** tests/test_soniox.py (DirektanUpis), test_compact_desktop.py, MobilePolicyTest.kt. Snimak nije napravljen: prozor se van ekrana ne iscrtava, telefon nije na adb-u.
- **Status:** zadržano; otvoreno: nastavak Gemini sesije posle 15 min.

## 2026-11-28 21:30 · Gemini limit 10 min, analiza kašnjenja Sonioxa
- **Citat korisnika:** „Zašto uživo prepis toliko kasni? Zašto se ne upisuje direktno? Da li zato što Soniox čeka, ono, kao da upotpuni rečenicu pa onda da formatira? I da li to može da radi unutar input polja? Ili misliš da će sve da se briše pa da se piše ponovo? Neka Gemini live snima maksimum do 10 minuta i dalje.”
- **Razlog:** korisnik odlučio da Gemini ne ide preko 10 min, bez nastavka sesije; kašnjenje upisa treba objasniti.
- **Urađeno:** Gemini Live 10 min (Mac i telefon). Soniox ponašanje nije menjano, samo analiza i predlog (endpoint detection, 500 ms).
- **Dokaz:** tests/test_compact_desktop.py, tests/test_pipeline.py, MobilePolicyTest.kt. Snimak nije potreban: nema vidljive izmene interfejsa.
- **Status:** zadržano (zamenjuje 14 min iz 1.93); otvoreno: brži Soniox upis.

## 2026-11-28 21:35 · bez direktnog upisa, Soniox endpoint
- **Citat korisnika:** „Nemoj onda prikazivati live prikaz ukoliko je upisivanje uživo. Mada, ipak isključi upisivanje direktno u program. Neka samo postoji ovo kao naknadno ispisivanje. Znači, to što smo rekli ukloni slobodno. I možeš ugraditi. Šta god u 1.95”
- **Razlog:** korisnik hoće samo prikaz uživo i upis na Stop; brži Soniox prepis.
- **Urađeno:** uklonjen „Insert while speaking” (Mac i telefon); Soniox endpoint detection 500 ms.
- **Dokaz:** tests/test_soniox.py, tests/test_compact_desktop.py, MobilePolicyTest.kt; merenje: 4,3 s -> 0,4 s do konačne poslednje reči. Snimak nije napravljen: prozor podešavanja se van ekrana ne iscrtava, telefon nije na adb-u.
- **Status:** zadržano; „Insert while speaking” iz 1.93 uklonjeno.

## 2026-11-29 02:55 · zaglavljivanje posle Stop (Mac)
- **Citat korisnika:** „diktat iz nekog razloga ponekad zabode na kompjuteru na primer kad iskljucim ne mogu da ga ukljucim ne znam kad se to desi ako imas logo pogledas”
- **Razlog:** posle Stop ponekad nije moglo novo snimanje dok se aplikacija ne pokrene ponovo.
- **Urađeno:** PortAudio brava sa rokom, zatvaranje strima van brave, dnevnik.log sa stekom niti kad osigurač radi.
- **Dokaz:** Diktat.log (4 osigurača posle 1.95, svaki praćen ručnim restartom); tests/test_audio_lifecycle.py ZaglavljenoZatvaranje (pada na 1.95, prolazi na 1.96). Snimak nije potreban: nema vidljive izmene.
- **Status:** zadržano; otvoreno: potvrda uzroka iz steka ako se ponovi.

## 2026-11-29 03:30 · razmak na kraju upisa (telefon)
- **Citat korisnika:** „nekad mi se desi da na telefonu nakon snimanja sa sonioxom ne stavi razmak na kraju kad prestane snimanje i onda kad krenem naredno snimanje to krene spojeno”
- **Razlog:** dva uzastopna diktata su se slepljivala.
- **Urađeno:** upis na telefonu uvek završava jednim razmakom, za sve servise; Mac je već tako radio.
- **Dokaz:** LivePrenosTest (sonioxPosleStopaZadrzavaRazmakNaKraju, razmakNaKrajuBezDuplihIBezPosleReda). Snimak nije potreban: nema vidljive izmene interfejsa.
- **Status:** zadržano.

## 2026-11-30 10:20 · okvir diktata gore (prototip, telefon)
- **Citat korisnika:** „da ovo sto pricam ide od ivice do ivice i da bude 100% neprovidno ... moze da se pojavi gore skroz uz gornji deo telefona i da bude neprovidno crno, fiksne visine ... maksimalna visina 3 reda ... mislim da je bolje uz gornju ivicu jer onda mogu da kucam na tastaturi”
- **Razlog:** okvir dole prekriva polje za unos i tastaturu, a reči skaču levo-desno dok se tekst prilagođava.
- **Urađeno:** samo prototip prototipovi/okvir-gore/index.html: A crno gore, B boja headera sa linijom, C dole iznad tastature; fiksno 3 reda (16 sp, padding 14/12 iz Pilula.kt 1.97), simulacija diktata i kašnjenja. Pravi kod nije menjan.
- **Dokaz:** prototipovi/okvir-gore/snimci/ (A-pun, A-kasni, A-tacka, A-tastatura, B-tamna, B-teget, B-svetla, C-dole). Uzrok skakanja: pregled šalje text.takeLast(450), pa se početak teksta pomera i redovi se prelamaju iznova.
- **Status:** otvoreno (čeka izbor varijante).

## 2026-11-30 10:25 · preimenovanje foldera
- **Citat korisnika:** „ipak promeni umesto google speech-to-text da se zove diktat i ovaj folder i popravi ukoliko neki linkovi puknu da se ponovo povezu”
- **Razlog:** nije naveden.
- **Urađeno:** folder `20260904 Google Speech to Text` → `20260904 Diktat`; četovi u Agent Desku, `data/projekti.md` i `~/Library/Application Support/Diktat/izvor` pokazuju na novu putanju; Mac Diktat ponovo pokrenut preko `./make_app.sh kod`.
- **Dokaz:** `./run.sh tests` 406/406, Android unit testovi 121/121, Diktat.log „pokretanje” 2026-11-30 10:22. Snimak nije potreban: nema vidljive izmene.
- **Status:** zadržano; otvoreno: `IZVOR` u potpisanom `/Applications/Diktat.app` do sledećeg `install`.

## 2026-11-30 10:50 · okvir uživo gore (telefon 1.98)
- **Citat korisnika:** „ovo iznad tastature nije lose ali se mozda razlikuje od telefona do telefona zato sto svima nije tastatura jednaka a ako ukljucimo ovo da se snimi kod headera gore da postoji mogucnost da header promeni boju u boju to jest u crnu boju kao sto je ovaj nas deo hajde da probamo sa headerom gore pa cemo videti”
- **Razlog:** okvir dole prekriva polje i tastaturu, a reči su skakale levo-desno; visina tastature se razlikuje od telefona do telefona.
- **Urađeno:** varijanta A ugrađena u `Pilula.kt`: crna traka gore i ispod statusne trake, 3 reda, tekst se ne seče na početku (`OkvirTekst`), jednostavno prelamanje.
- **Dokaz:** `OkvirTekstTest`, Android 125/125, izdanje v1.98. Snimak sa uređaja nije napravljen: telefon nije bio povezan preko adb; izgled je u `prototipovi/okvir-gore/snimci/A-pun.png`.
- **Status:** otvoreno (čeka proveru na telefonu).

## 2026-11-30 11:00 · traka 5 redova, start bez polja (telefon 1.99)
- **Citat korisnika:** „takodje pozadina bi trebala da bude skroz crna a ne ovako providno crna i dozvoli da se aktivacija ovoga moze pokrenuti bilo kada a ne samo ukoliko postoji aktivno input polje na telefonu znaci bukvalno mogu da pokrenem ovo i da snimam bez da razmisljam o tome i neka bude mozda da 5 redova gore slobodno umesto 3 trenutno” · „ipak donje ivice ne moraju da budu zaobljene neka budu isto kao sto gornje”
- **Razlog:** korisnik hoće da snima bez razmišljanja o polju; providnost i zaobljenje mu ne odgovaraju.
- **Urađeno:** 5 redova, ravne ivice, alfa 255 svuda; start bez provere polja; bez polja tekst u istoriju i clipboard uz „Kopirano” u traci.
- **Dokaz:** Android 125/125, izdanje v1.99. Snimak sa uređaja nije napravljen: telefon nije bio povezan preko adb.
- **Status:** otvoreno (čeka proveru na telefonu).

## 2026-11-30 11:15 · Stop uvek i sigurni izlazi (telefon 1.100)
- **Citat korisnika:** „pročitaj to što piše na slici a takođe ponekad zna da zabaguje ovako i ne znam šta da mu radim bukvalno neće da se isključi jedino da uđem u aplikaciju za diktiranje i da dodamo neko power off dugme ili za restartovanje” (na slici: „namesti da na telefonu mogu da pokrenem ali takodje i da iskljucim snimanje gde god da sam bez obzira na to da li postoji input polje ili ne …”)
- **Razlog:** traka je ostajala na početnom ekranu i diktat nije mogao da se ugasi.
- **Urađeno:** drugi pritisak tokom završavanja odmah završava; Stop u obaveštenju; „Zaustavi i restartuj Diktat”; osigurač trake 3 s.
- **Dokaz:** Android 125/125, izdanje v1.100. Snimak pre: Agent Desk data/prilozi/936a1d84…/20261130-100413-Screenshot_20261130_110401_One UI Home.webp (nije kopiran u repo, lični sadržaj). Snimak posle nije napravljen: telefon nije bio povezan preko adb.
- **Status:** otvoreno (čeka proveru na telefonu).

## 2026-11-30 11:50 · Stop je kraj, Mac okvir crn dole (1.101)
- **Citat korisnika:** „sto se tice diktata za kompjuter mozes namestiti isto skroz tamnu tj skroz crnu pozadinu sa ostrim ivicama koje ce se nalaziti na dnu ekrana na centru sirina moze biti ista kao sto je sad samo sto neka se nalazi na dnu ekrana i neka bude crna pozadina ali takodje popravi da ukoliko zatvori diktat da se ne ispisuje nista nakon toga posto mi se cesto desava da nakon sto stopiram diktiranje verovatno soniox nije zavrsio preradu to se google-om isto i onda stopiram i desi mi se da nakon 2 3 sekunde kada kasni prikaze se to jest upise se i to”
- **Razlog:** tekst je upadao u polje 2-3 s posle Stop-a.
- **Urađeno:** Mac i telefon: na Stop samo tekst sa okvira, zakasneli ostatak samo u istoriju; Mac okvir crn, oštre ivice, dole.
- **Dokaz:** `tests/test_stop_bez_kasnjenja.py` (4 testa), Python 410/410, Android 125/125, izdanje v1.101.
- **Status:** otvoreno (provera uživo).

## 2026-11-30 12:40 · Mac okvir bez senke (1.102)
- **Citat korisnika:** „i dalje postoji problem to sto poslednji dan nije 100% crn”
- **Razlog:** okvir nije izgledao potpuno crn na donjem delu; tačno mesto nije navedeno.
- **Urađeno:** Mac okvir: neproziran prozor, crna pozadina, bez senke. Telefon pregledan, bez izmene.
- **Dokaz:** render 5 redova, svi pikseli crni (Agent Desk data/prilozi/936a1d84…/mac-okvir-5-redova.png, probni tekst), Python 410/410.
- **Status:** otvoreno (potvrda korisnika; ako je mislio na telefon, potreban snimak).

## 2026-11-30 12:50 · traka na telefonu neprovidna (1.103)
- **Citat korisnika:** „i dalje postoji problem to sto poslednji dan nije 100% crn” (plus snimak sa telefona: kroz traku „Listening…” vide se header i prvi redovi četa)
- **Razlog:** traka na telefonu je bila providna.
- **Urađeno:** traka kao `TYPE_ACCESSIBILITY_OVERLAY` preko `InsertService`, `alpha = 1`; „Listening…” neproziran siv.
- **Dokaz:** snimak pre: Agent Desk data/prilozi/936a1d84…/20261130-113400-Screenshot_20261130_123351_Chrome.webp (lični sadržaj, nije u repou). Snimak posle nije napravljen: telefon nije bio povezan preko adb. Android 125/125, izdanje v1.103.
- **Status:** otvoreno (provera na telefonu).

## 2026-11-30 16:30 · pauza diktata i okvir red po red (1.104)
- **Citat korisnika:** „dodaj opciju da ukoliko tokom snimanja kliknem na tekst gde se upisuju poruke da se pauzira i da ne registruje nista sto se prica, neka to sluzi kao pauza i nemoj da trosi tokene a ukoliko kliknem ponovo neka nastavi; kada kliknem takodje neka da neku oznaku ili neka tekst promeni boju ili neka se nesto prikaze; to mozes isto i na kompjuteru da stavis samo sto bi za kompjuter stavio neki taster: ukoliko dok se snima zadrzim taster duze od 0,2 sekunde neka se pauzira, a ukoliko ne snima a zadrzim taster vise od 0,2 sekunde neka se pokrenu podesavanja (to vazi samo za kompjuter); i kada pocne sa snimanjem dok se ne dostigne 5 redova neka ide jedan po jedan red, nemoj da se pojavi odjednom veliki crni pravougaonik nego da se povecava kako se povecavaju redovi“
- **Razlog:** pauza bez trošenja Soniox kredita; okvir ne sme odmah da bude velik crn pravougaonik.
- **Urađeno:** Mac: držanje prekidača >0,2 s dok snima = pauza/nastavak, kratak pritisak = Stop na puštanju, držanje dok ne snima = meni. Telefon: dodir na polje za unos ili na traku = pauza/nastavak. Pauza zaustavlja snimanje zvuka i zatvara Soniox vezu. Oznaka „⏸ Pauza“ (plava) i siv tekst. Okvir na oba uređaja raste od 1 do 5 redova.
- **Dokaz:** iteracije/snimci/1104-mac-okvir-1-red.png, 1104-mac-okvir-5-redova.png, 1104-mac-okvir-pauza.png (render probnog teksta). Telefon bez snimka: nije povezan preko adb. Python 425/425, Android 129/129. Izdanje v1.104 sa APK-om, Mac instaliran.
- **Status:** otvoreno (provera uživo: mikrofon, dodir na polje u Chrome-u/Agent Desku, prag 0,2 s na tasteru).

## 2026-11-30 17:00 · odsečen „Listening…” u okviru od jednog reda (1.105)
- **Citat korisnika:** „sad je problem to sto listening na primer g na kraju ispada kada je 1 red u pitanju, to jest ne ispada kada pocne da se diktira ali ispada kada pise samo onaj placeholder i izgleda ruzno“
- **Razlog:** od 1.104 traka ima visinu jednog reda, a donji deo slova u natpisu je odsečen.
- **Urađeno:** telefon: TextView trake bez `includeFontPadding` (sa njim je jedan red viši od `lineHeight`, jer koristi top/bottom fonta umesto ascent/descent), a natpis se poravnava kao tekst već pri prikazu (`pomeri` posle `prikazi`). Ranije je tekst bio pomeren na dno pa se nije videlo, a natpis nije, pa je donji deo slova bio izvan okvira. Mac: crtež proveren, „Listening…” nije bio odsečen (mastilo do 74. piksela, isečak na 76.), kod nije menjan; dodat test koji to čuva.
- **Dokaz:** iteracije/snimci/1105-mac-listening-1-red.png. Telefon bez snimka: nije povezan preko adb. Python 426/426.
- **Status:** otvoreno (provera na telefonu).
