# Odluke

## 2026-10-23, live prepis se ne odbacuje
- Odluka: tekst koji je live prikaz već pokazao upisuje se u polje i kada Gemini tok ne završi. Posle 8 sekundi od Stop-a veza se seče. Drugi dodir na „Završi” radi to odmah. Ako proces padne, sledeće otvaranje stavlja prepis u clipboard. Dugme „Ponovo pokreni aplikaciju” je na vrhu ekrana.
- Razlog: korisnik javlja da posle diktata brojač nastavi, a tekst sa prikaza ne uđe u polje.
- Izvor: čet 2cd8423d-3987-4a40-ad07-e46f24861f6c, 2026-10-23.
- Zamenjeno tumačenje 2026-10-24: korisnik je rekao da je zahtev bio za desktop. Android kod ostaje, ali nije bio tražen.

## 2026-10-24, isto važi za desktop
- Odluka: restart i čuvanje live prikaza idu u macOS aplikaciju `dictate/`. Stavka „Ponovo pokreni” je u meniju Diktat dok su Podešavanja otvorena. Na Stop se upisuje tekst koji je prikaz već pokazao. Sat u traci staje čim se pusti taster.
- Razlog: korisnik ne vidi restart jer je prethodna izmena otišla u mobilnu aplikaciju.
- Izvor: čet 2cd8423d-3987-4a40-ad07-e46f24861f6c, 2026-10-23.

## 2026-10-24, jezik je uvek sr-RS
- Odluka: desktop Diktat ne nudi izbor jezika. `config.JEZIK` je `sr-RS`, a Gemini Live setup šalje tačno taj jedan kod. Prazan spisak se ne šalje, jer po dokumentaciji (26.08.2026) prazno uključuje automatsko mešanje jezika.
- Razlog: korisnik čuje da prepis ode na engleski i srpski, ili na engleski i ruski, a u prozoru nema jezika.
- Granica: `languageCodes` je nagoveštaj. Istog dana ruski snimak ostaje ruski i uz `sr-RS`, i uz prazan spisak, i uz `systemInstruction`. `languageHints` server prihvati, ali ishod ne promeni. Web Speech sa `lang=sr-RS` ruski snimak vrati prazan, a srpski na latinici. Servis nije prebačen, jer to menja kvalitet i seče na pauzama.
- Izvor: čet e5a7631d-ae69-46f1-b476-4d0e0e1ef3cf, 2026-10-24.

## 2026-10-28, istorija i rezerva pre lepljenja na Mac-u
- Odluka: svaki prepis se trajno čuva pre prikaza; Stop odmah čuva i kopira ceo diktat pre skrivanja okvira.
- Nezavisan JSONL dnevnik čuva sve verzije i obnavlja istoriju posle pada ili oštećenja glavnog fajla. Rezerve teksta se ne brišu automatski.
- Stanje prepisa pripada recorder-u sesije; završetak starog diktata ne briše stanje novog.
- Razlog: korisnik gubi već prikazan tekst pri stopiranju diktata od minut ili dva i traži istoriju pre lepljenja i dodatnu rezervu.
- Izvor: čet 9b0fb1ff-fa79-4e27-8bf8-bd4c7703136d, zahtev 28.10.2026. u 13:39 UTC; putanja projekta ispravljena u 13:45 UTC.
- Opseg Mac dela je izveden iz postojeće instalacije i ranijih odluka projekta; dodatno pitanje Mac/Android poslato je korisniku.

## 2026-10-28, način upisa u Agent Deskov WKWebView
- Odluka: Diktat za aktivni bundle local.agent-desk.launcher koristi standardno lepljenje u auto režimu i za potvrđene live delove.
- Privremeni AX prepis u Agent Deskovom polju je isključen; prepis ostaje u okviru i trajnoj istoriji. Kursor se ne šalje Cmd+Down na kraj polja.
- Razlog: korisnik u 16:03 UTC prijavljuje da diktiranje ne radi unutar Agent Deska. Kompatibilnost lepljenja je implementacioni izbor; konkretan unos kroz UI nije potvrđen zbog timeout-a alata.
- Zatečena instalacija bila je starija od projekta i bez prethodne zaštite istorije; uzrok zamene nije utvrđen. Postavlja se aktuelni kod i proširuje njegov boot otisak.
- Izvor: čet 9b0fb1ff-fa79-4e27-8bf8-bd4c7703136d, 2026-10-28T16:03:15.755Z.

### Dopuna 28.10.2026, potvrđeno prepisivanje ažuriranjem
- Dnevnik pri ponovnoj instalaciji pokazuje: učitan novi lokalni kod, zatim „azurirano na v1.76“ i ponovno pokretanje starijih modula bez istorija.py.
- Lokalna instalacija iz radnog foldera sa izmenjenim kodom dobija oznaku LOKALNA-POPRAVKA. Updater ne sme prepisati tu kopiju izdanjem; dugme to prikazuje, a ažuriranje ide kroz make_app.sh kod.
- Ova potvrda zamenjuje prethodnu neizvesnost o razlogu vraćanja starog koda.

### Dopuna 28.10.2026, lažni poziv na ažuriranje
- Dok postoji LOKALNA-POPRAVKA, strelica u traci i tekst „Dostupna je nova verzija“ se ne prikazuju. Dugme ostaje „Lokalna popravka“ i ne preuzima izdanje.
- Razlog: instalirana oznaka je v1.74, GitHub ima v1.76, pa je strelica i dalje zvala na ažuriranje koje zaštita odbija. Korisnik je to prijavio 2026-10-28T22:32:30Z.
- Izvor: čet 9b0fb1ff-fa79-4e27-8bf8-bd4c7703136d.
- Zamenjeno 2026-10-28T22:37:37Z: korisnik je rekao da preuzimanje mora da prođe. Dugme preuzima izdanje. Lokalni `dictate/` se vrati preko arhive, a oznaka verzije postane oznaka izdanja.

## 2026-10-29, clipboard je izbor nezavisan od istorije
- Odluka: automatski unos se pokušava i kada Accessibility ne može da pročita polje. Nepostojanje AX sadržaja ne preusmerava diktat samo u clipboard.
- Odluka: prekidač „Čuvaj diktat i u clipboard-u“ je početno isključen. Istorija i rezervne kopije ostaju automatske; sistemsko lepljenje privremeno koristi clipboard i vraća prethodni sadržaj.
- Razlog: korisnik često mora ručno da nalepi prepis i traži automatski unos uz izbor da li da ostane kopija u clipboard-u.
- Granica: nema slepog ponavljanja unosa bez potvrde, zbog mogućeg dupliranja. Stvarni unos kroz UI još nije potvrđen, alat vraća timeout.
- Zamenjuje ranije obavezno kopiranje pri Stop-u i kopiranje neuspelog unosa kada je novi prekidač isključen.
- Izvor: čet 1a9ba27d-b069-44bd-9849-bcd1a0cc57b5, korisnik 2026-10-29T12:37:22.447Z.

## 2026-10-31, istorija do 100 prepiski
- Odluka: Mac i Android čuvaju do 100 prepiski. U podešavanjima se vide pet redova sa rednim brojem, starije se skroluju nadole. Nema posebnog dugmeta za otvaranje liste. Broj 1 je najnoviji.
- Razlog: korisnik traži dužu istoriju od pet, skrol umesto dugmeta, i iste brojeve na telefonu i računaru.
- Izvor: čet 8489ff51-c480-4ee0-9396-fa87ddab0e52, 31.10.2026. u 23:06 UTC.


## 2026-11-04, kompaktan engleski desktop meni
- Korisnik traži isti princip kao Touchpad Switcher: jedna kolona, bez objašnjenja i jedan kontrolni taster za prečicu miša. Esc tokom njenog snimanja briše prethodni izbor.
- Gemini Live je početni izbor, uz zadržavanje Google Speech-to-Text. Oba imaju neprekidno snimanje, toggle i automatski prekid na 10 minuta; Gemini prepis uživo ne može da se isključi.
- Tražene opcije za AI obradu, OpenAI/Groq, zvuk i medije, clipboard, dijagnostiku i rezervni audio uklonjene su iz aktivnog macOS menija i ugašene kroz migraciju konfiguracije. Postojeći audio fajlovi nisu brisani.
- Ova odluka zamenjuje prethodne macOS izbore kratkog Live limita, izbora aktivacije i navedenih opcionih funkcija. Android nije deo ove izmene.
- Izvor: korisnička poruka 2026-11-04T00:17:39.077Z, čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b.


## 2026-11-04, nezavisna pravila i oznaka provere ključa
- Korisnik traži uklanjanje izbora § i `: § ostaje stalno uključen, ` isključen. Prikaz ukupno snimljenog vremena uklonjen je sa dna.
- Lokalna pravila se podešavaju pojedinačno; zajednički prekidač je uklonjen. Punctuation je on/off za svu interpunkciju ili njeno uklanjanje; raniji režim samo zareza i upitnika više nije dostupan.
- Gemini ključ ima malo dugme uz unos sa stanjem provere, zelenom štiklicom za uspeh i crvenim znakom za neuspeh; provera ide pri otvaranju, završetku izmene i kliku. Nema modalnog izveštaja. Provera pristupa ne potvrđuje kvotu ni audio transkripciju.
- Snimljena prečica miša uvek ima prefiks Mouse: da se zna na šta se odnosi.
- Izvor: korisnička poruka 2026-11-04T00:30:57.142Z, čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b. Dopunjuje raniju odluku o kompaktnom meniju.


## 2026-11-04, meni bez naslova grupa i polja
- Korisnik traži uklanjanje svih naslova nad kontrolama, uključujući Microphone, Service, Gemini API key, History i Local rules. Ostaje jedna kolona; uklonjeni su dodatni razmaci grupa, a razmak kontrola je 4 px.
- Pristupačni nazivi polja ostaju za čitače ekrana, bez prikazivanja naslova u meniju.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, poruka 2026-11-04T00:35:42.870Z.


## 2026-11-04, meni bez prekidanja diktata i raspored istorije
- Klik na oznaku aplikacije otvara/sklanja podešavanja čak i tokom pokretanja ili aktivnog snimanja. Više ne poziva Stop. Ponovno pokretanje aplikacije zadržava zaustavljanje stare instance.
- Checkboxovi su prebačeni na vrh. Istorija se skroluje bez vidljivog klizača, sa 10 px unutrašnjeg razmaka.
- Razlog i izvor: korisnik traži da ulazak u meni ne prekida audio i traži uredniji raspored, čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, 2026-11-04T00:39:39.742Z.


## 2026-11-04, uklonjen menu bar i brojač snimanja
- Korisnik traži uklanjanje brojača trajanja i cele statusne stavke iz menu bara. Pilula sa vremenom je ugašena; žuto upozorenje posle sedmog minuta nije dodato. Limit od 600 s ostaje za oba servisa.
- Podešavanja se zato otvaraju pri pokretanju aplikacije. Ovo zamenjuje ranije odluke o otvaranju kroz statusnu stavku, ne menja zaustavljanje stare instance pri ponovnom pokretanju.
- Dugme za prečicu miša ima levo poravnat natpis.
- Svaka instalacija kroz make_app.sh bira postojeći Gemini Live i čuva njegov ključ. Model nije proizvoljno preimenovan u 3.0: projekat koristi Gemini 3.5 Transcribe Live.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, korisnik 2026-11-04T00:45:19.937Z.


## 2026-11-04, levo poravnanje, redosled i automatsko ažuriranje
- Istorija i dugme miša drže levu ivicu natpisa i kad je tekst kratak. Samo `setAlignment` nije dovoljno: `setTitle` na NSButton-u i dalje crta natpis po sredini. Dugme miša stoji iznad mikrofona.
- Meni pokazuje samo `Version`. Nema dugmeta za proveru ni instalaciju. Novo GitHub izdanje se preuzima samo kada nema snimanja ni teksta koji čeka upis. Ovo dopunjuje odluku o uklonjenom menu baru.
- Android ekran prati isti skup: engleski, bez naslova grupa, Gemini Live ili Google, nezavisna pravila, Punctuation kao sve ili ništa, istorija levo, limit 600 s, samo verzija i automatsko preuzimanje. Sistem i dalje traži potvrdu instalacije APK-a.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, korisnik 2026-11-04T00:48:23.472Z. Nastavak posle prekida: 2026-11-04T01:01:33.369Z.


## 2026-11-04, prozor ostaje, dugme miša i bez verzije
- Klik u drugu aplikaciju više ne zatvara podešavanja. Zatvaraju ih Esc i dugme X. Ovo zamenjuje ranije zatvaranje pri gubitku fokusa.
- Kontrola prečice miša je dugme sa okvirom. Natpis ostaje unutra i levo. Raniji izgled bez okvira je uklonjen.
- Natpis verzije je uklonjen na macOS-u i na Androidu. Automatsko preuzimanje ostaje, i dalje čeka kraj snimanja i upisa. Ovo zamenjuje odluku da meni pokazuje samo `Version`.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, korisnik 2026-11-04T01:11:02.782Z.


## 2026-11-04, uži prozor i dugmad na dnu
- Korisnik traži uži prozor i da Record mouse button i Quit stoje jedno pored drugog na dnu. Ovo zamenjuje raniji redosled u kome je dugme miša stajalo iznad mikrofona.
- Kolona sadržaja je 248 px, prozor sa marginama 272 px. Nazivi servisa nisu skraćeni: Gemini 3.5 Transcribe Live i dalje staje u popup.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, korisnik 2026-11-04T01:18:33.446Z.


## 2026-11-04, negativna opcija Remove punctuation
- Prekidač je promenjen iz „Punctuation” u „Remove punctuation” kako bi opcija bila negativna, usklađena sa „Remove diacritics” i internim parametrom `strip_punctuation`.
- Kada je prekidač uključen, interpunkcija se uklanja. Kada je isključen, interpunkcija ostaje.
- Primenjeno na macOS i Android ekrane podešavanja.
- Izvor: čet ae5ffb6a-4dfa-45f5-8291-3212e0e1972b, korisnik 2026-11-04T01:26:02.915Z.


## 2026-11-05, Google prepis u okviru, upis na Stop
- Korisnik traži da Google ne unosi tekst direktno u polje, nego da ga prikazuje u okviru kao Gemini 3.5 („Listening…”), a da ga nalepi tek pritiskom tastera za kraj.
- macOS: delovi sečeni na pauzi idu u okvir (samo neprekinut početak, bez rupa), na Stop se čekaju delovi u obradi i ceo tekst se upisuje. Zamenjuje odluku „Google bez okvira”. Android nije menjan.
- Izvor: čet 641bffc8-244c-4322-926e-631d7ebf8be4, korisnik 2026-11-05T02:09:03Z.

## 2026-11-13, okvir uživo bez tačke, stakleni
- Crvena tačka uklonjena na Macu i Androidu (uvlačila je tekst). Okvir je staklen: crn dok radi, žut sa tamnim tekstom kad prepis kasni. Zamenjuje odluku o crvenoj/narandžastoj tački iz četa 936a1d84.
- Izvor: čet 13f303fb-29d7-48a4-acfb-a19027ad71aa, korisnik 2026-11-13T18:19Z.
- Dopuna 2026-11-13T18:29Z: stakleni izgled zamenjen izgledom titla: centriran tekst, crna četvrtasta traka 75 % iza svakog reda, žuta kad prepis kasni. Razlog: korisniku staklo nije izgledalo kao staklo.

## 2026-11-13, kraći ekran na telefonu
- Uklonjeni proba diktata i prekidač „Remove punctuation” sa Android ekrana. Interpunkcija se na telefonu uvek uklanja. Ovo zamenjuje Android deo odluke o prekidaču „Remove punctuation”; Mac ostaje sa prekidačem.
- Izvor: čet 13f303fb-29d7-48a4-acfb-a19027ad71aa, korisnik 2026-11-13T18:38Z.

## 2026-11-13, ista podešavanja na Macu i telefonu
- Korisnik traži identična podešavanja na oba uređaja. Mac gubi prekidač „Remove punctuation”; interpunkcija se uvek uklanja (`strip_punctuation` uvek True pri učitavanju). Zamenjuje Mac deo odluke o prekidaču „Remove punctuation”. Start at login, mikrofon i dugme miša ostaju samo na Macu jer nemaju smisla na telefonu.
- Telefon: istorija od ivice do ivice kao spisak, svih do 100 u stranici; servis i polje ključa uokvireni.
- Izvor: čet 13f303fb-29d7-48a4-acfb-a19027ad71aa, korisnik 2026-11-13T18:43Z.

## 2026-11-24, Soniox kao servis prepisa
- Odluka: Soniox `stt-rt-v6` je treći izbor servisa na Macu i Androidu, uz Google i Gemini Live; Mac je prebačen na Soniox. Ključ je u posebnom Soniox projektu „Diktat” da se potrošnja vidi odvojeno od nmb3. Mac čita ključ iz `soniox_api_key` u config.json ili iz `~/.config/diktat/soniox_api_key`; telefon iz polja u aplikaciji.
- Razlog: korisnik: „da kreira api kljuc za soniox … da koristim to umesto googlea”.
- Izvor: čet Newsmax Balkan, podčet 1fb43a81-812a-48b4-abcb-9239c8bde191, 2026-11-24.

## 2026-11-28, ključ u meniju, direktan upis, sat vremena
- Mac: ikonica ključa gore desno otkriva polje ključa izabranog servisa; Soniox ključ se čuva u `~/.config/diktat/soniox_api_key` (600), ne u config.json.
- „Insert while speaking” (Mac i telefon, podrazumevano isključen): u polje idu samo konačni delovi, nikad privremeni rep.
- Limit 1 h za Google i Soniox; Gemini Live 14 min dok se ne uradi nastavak sesije.
- Dugo držanje bočnog tastera na telefonu odbačeno: sistem ne javlja aplikaciji trajanje pritiska. Uklanjanje „uh” i restart aplikacije odbačeni na zahtev korisnika.
- Izvor: čet 76f7391f-d37d-4eed-af09-f0f875a9559e, korisnik 2026-11-27T06:56Z i 2026-11-28T20:08Z.

## 2026-11-28, Gemini Live 10 min, bez nastavka sesije
- Gemini Live snima najviše 10 min (600 s) na Macu i telefonu; zamenjuje granicu od 14 min iz 1.93. Nastavak Gemini sesije se ne radi. Google i Soniox ostaju 1 h.
- Izvor: čet 76f7391f-d37d-4eed-af09-f0f875a9559e, korisnik 2026-11-28T20:21Z („Neka Gemini live snima maksimum do 10 minuta i dalje”).

## 2026-11-28, bez direktnog upisa, brži Soniox
- „Insert while speaking” je uklonjen na Macu i telefonu (prekidač, kod i sačuvano `direct_insert`). Tekst se prikazuje u okviru uživo i upisuje u polje tek na Stop, kao pre 1.93. Zamenjuje deo odluke „ključ u meniju, direktan upis, sat vremena” od 2026-11-28 koji se odnosi na direktan upis.
- Soniox dobija `enable_endpoint_detection: true` i `max_endpoint_delay_ms: 500` (dozvoljeno 500-3000, podrazumevano 2000).
- Izvor: čet 76f7391f-d37d-4eed-af09-f0f875a9559e, korisnik 2026-11-28T20:27Z („ipak isključi upisivanje direktno u program. Neka samo postoji ovo kao naknadno ispisivanje”).

## 2026-11-29, PortAudio brava nikad bez roka
- Nijedan start ni osvežavanje uređaja ne čeka PortAudio bravu bez roka (osvežavanje 0,5 s i preskače, otvaranje 3 s pa greška „Mikrofon se još zatvara”). Zatvaranje strima ide van brave; dok strim nije zatvoren, `_active_recorders` sprečava terminate.
- Trajni dnevnik `~/Library/Application Support/Diktat/dnevnik.log` (rotira na 512 KB), bez teksta, zvuka i ključeva.
- Izvor: čet 76f7391f-d37d-4eed-af09-f0f875a9559e, korisnik 2026-11-29T01:42Z („diktat iz nekog razloga ponekad zabode na kompjuteru… kad iskljucim ne mogu da ga ukljucim”).

## 2026-11-29, razmak na kraju upisa na telefonu
- Telefon svaki upis završava tačno jednim razmakom (`TextPolish.zavrsiRazmakom` u `insertNow` i pri spasavanju posle prekida veze), za sve servise; posle preloma reda razmak ne ide, dupli razmak se skuplja u jedan. Isto pravilo Mac već ima (`_finish`).
- Odbačena varijanta: čitanje znaka pre kursora preko Accessibility. Aplikacija namerno ne čita `node.text` jer WebView i polja sa natpisom (hint) prijavljuju natpis kao tekst, a kursor često nije dostupan; uz to bi radilo samo u nekim aplikacijama. Stalan razmak na kraju je predvidljiv i ne zavisi od polja.
- Izvor: čet 76f7391f-d37d-4eed-af09-f0f875a9559e, korisnik 2026-11-29T02:23Z („nekad mi se desi da na telefonu nakon snimanja sa sonioxom ne stavi razmak na kraju”).

## 2026-11-30, okvir uživo gore, crn, 3 reda (telefon)
- Odluka: na telefonu okvir uživo stoji gore, od ivice do ivice, 100 % crn i ide i ispod statusne trake, pa vrh izgleda kao crni header. Fiksna visina tačno 3 reda, tekst levo, novi red ulazi dole, a stari izlaze gore. Gornje ivice ravne, donje zaobljene, bez dugmeta. Žuta pri kašnjenju ostaje. Zamenjuje teget karticu dole iz 1.89/1.91. Mac ostaje kakav je.
- Odbačeno: B (boja headera aplikacije, morala bi da se pogađa) i C (dole iznad tastature, visina tastature se razlikuje od telefona do telefona).
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T09:36Z („hajde da probamo sa headerom gore pa cemo videti”).

## 2026-11-30, 5 redova, ravne ivice, start bez polja (telefon 1.99)
- Traka gore ima 5 redova (zamenjuje 3 iz odluke istog dana), pravougaona je bez zaobljenja gore i dole, i potpuno neprovidna.
- Diktat se pokreće uvek, i bez polja za unos. Na Stop: ako postoji polje sa fokusom, tekst se upisuje; ako ne, ostaje u istoriji i ide u clipboard, uz poruku „Kopirano” u traci 1,5 s. Važi i za spasavanje posle prekida veze.
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T09:48Z („dozvoli da se aktivacija ovoga moze pokrenuti bilo kada … neka bude mozda da 5 redova”) i 09:49Z („donje ivice ne moraju da budu zaobljene neka budu isto kao sto gornje”).

## 2026-11-30, Stop uvek, sigurni izlazi (telefon 1.100)
- Stop radi odakle god, kao Start. Pritisak dok se prethodni diktat još završava ne pokreće novo snimanje, nego odmah završava (polje sa fokusom = upis, inače clipboard i istorija).
- Sigurni izlazi: dugme Stop u obaveštenju, dugme „Zaustavi i restartuj Diktat” u aplikaciji (čuva tekst u istoriju), traka sama nestaje posle 3 s bez snimanja i obrade.
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T10:04Z („namesti da na telefonu mogu da pokrenem ali takodje i da iskljucim snimanje gde god da sam … da dodamo neko power off dugme ili za restartovanje”).

## 2026-11-30, Stop je kraj, Mac okvir crn dole (1.101)
- Na Stop se upisuje samo tekst koji je u tom trenutku u okviru; sve što servis vrati kasnije ide samo u istoriju, nikad u polje. Zamenjuje ranije čekanje konačnog prepisa na Stop i dopisivanje ostatka (Mac i telefon). Kod Soniox/Gemini Live bez teksta na Stop ne upisuje se ništa. Google/OpenAI bez okvira i dalje upisuju rezultat, jer drugog teksta nema.
- Mac okvir uživo: potpuno crn, oštre ivice, dole na sredini ekrana iznad Dock-a, ista širina; žuta pri kašnjenju ostaje, neprovidna.
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T10:33Z („skroz crnu pozadinu sa ostrim ivicama koje ce se nalaziti na dnu ekrana na centru … popravi da ukoliko zatvori diktat da se ne ispisuje nista nakon toga”).

## 2026-11-30, Mac okvir bez senke (1.102)
- Mac okvir uživo je neproziran prozor bez senke, da oko donje ivice ne ostane sivi pojas. Dopuna odluke o crnom okviru iz 1.101.
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T11:27Z („poslednji dan nije 100% crn”, verovatno „poslednji deo/red”).

## 2026-11-30, traka na telefonu kao prozor pristupačnosti (1.103)
- Traka uživo na telefonu se prikazuje kao `TYPE_ACCESSIBILITY_OVERLAY` preko servisa za upis (`InsertService`), radi pune neprozirnosti; Android 12+ običan prozor preko aplikacija koji propušta dodire zatamnjuje samo do ~80 %. Ako servis nije uključen, ostaje običan prozor.
- Izvor: čet 936a1d84-76d3-45c3-aa29-514818d2ae18, korisnik 2026-11-30T11:34Z (snimak ekrana sa providnom trakom).


## 2026-11-30, pauza diktata i okvir red po red (1.104)
- **Deo o pauzi ne važi od 1.114 (2026-12-29); okvir red po red i dalje važi.**
- Mac: prekidač dok snima: kratak pritisak = Stop (na puštanju), držanje duže od 0,2 s = pauza ili nastavak. Dok ne snima, držanje 0,2 s otvara meni (zamenjuje 0,5 s iz 1.92). Telefon: dodir na polje za unos ili na traku uživo = pauza ili nastavak.
- Pauza ne snima zvuk i zatvara Soniox vezu (Soniox naplaćuje otvorenu sesiju i bez zvuka); nastavak otvara novu vezu i nastavlja tekst. Oznaka: plavo „⏸ Pauza“ ispred teksta, tekst siv.
- Okvir uživo na Macu i telefonu raste red po red od 1 do 5 redova, posle toga stari redovi izlaze gore. Zamenjuje fiksnih 5 redova iz 1.99.
- Izvor: čet d9c402a7-4942-42ac-90ba-acb5c368e5e2 (podčet Agent Desk 6), korisnik 2026-11-30T15:20Z.


## 2026-12-11, uvek commit, APK i GitHub izdanje posle izmene
- Odluka: posle svake izmene u projektu Diktat uvek podići verziju, commitovati, uraditi push na `main`, napraviti Android release APK (`cd android && ./build.sh`), objaviti novo GitHub izdanje sa APK-om (`milev051/diktat`) i lokalno ažurirati Mac (`./make_app.sh kod`). Pravilo se upisuje u `README.md`.
- Razlog: korisnik: „da, to uvek radi, upisi negde u readme da se zna“.
- Izvor: čet b805ddae-2c83-4775-a51e-ef08e3e64ae1, 2026-12-11T11:51Z.


## 2026-12-12, uklonjen Gemini 3.5 Transcribe Live, ostaje samo Gemini Transcribe Live 1
- Odluka: iz macOS i Android verzije Diktata uklanja se `Gemini 3.5 Transcribe Live` (`gemini-3.5-transcribe-live`), a ostaje samo `Gemini Transcribe Live 1` (`gemini-transcribe-live-1`), uz kompatibilnost starih podešavanja (`gemini_live` / `gemini_live_1`).
- Razlog: korisnik: „izbaci ipak 3.5 transcribe, ne treba nam vise“.
- Izvor: čet b805ddae-2c83-4775-a51e-ef08e3e64ae1, 2026-12-12T13:07Z.

## 2026-12-12, izgovoren tekst se nikad ne gubi (1.109)
- Odluka (agent, po zadatku glavnog četa): za sve izvore uživo (Gemini Live, Soniox), na Macu i telefonu, tekst se samo dopunjuje. Obnova veze nastavlja isti okvir: sav prikazan tekst, i međurezultat, ostaje ispred, a zvuk od poslednje promene teksta minus 1,5 s ide ponovo novoj vezi; reči koje se na spoju ponove skidaju se (`nastavak.spoji`). Zastoj bez zatvaranja veze (10 s bez poruke servera uz bar 5 s govora) pokreće obnovu.
- Kad obnova ne uspe: mikrofon ne staje, snima se do Stop-a. Na Stop se upisuje tekst sa okvira, a ceo zvuk sesije (Mac: rezervni snimak na disku, telefon: samo u memoriji) prepisuje se drugim putem (Gemini Live → Soniox ako ima ključ, pa Gemini bez prikaza; Soniox → Gemini). Deo koji fali iza upisanog teksta ide u **clipboard i istoriju**, ne u polje, jer posle Stop-a se u polje ne kuca ništa (pravilo 1.101). Uspeo rezervni prepis briše snimak; neuspeo ga ostavlja u Podešavanjima.
- Neuspelo lepljenje na Macu: tekst uvek ide u clipboard (i kad je „čuvaj u clipboard-u“ isključeno) uz poruku „Polje nije primilo tekst: tekst je u clipboard-u (⌘V) i u istoriji“. Telefon je to već radio („Kopirano“).
- Razlog: korisnik 2026-12-12T19:37Z: „nemojte da vas to nikada da tekst koji izgovaram bude izgubljen na bilo koji nacin neka na kraju krajeva ovo input polje ostane tako kako jeste a samo neka se nadogradi ono sto pricam“. Dokaz kvara: istorija prepisa sesije 20 (20:35:40) pala sa 346 na 8 znakova posle obnove iz 1.108.
- Cena odluke: na spoju posle obnove ume da se ponovi deo reči (npr. „Dru Drugi“), jer je ponavljanje manje loše od gubitka.
- Izvor: čet 82ffa7c9-b774-4934-b99d-3bf39bd38fa4 (podčet „Diktat: tekst se nikad ne gubi“), 2026-12-12.

## 2026-12-15, ispravka modela nije nova veza (1.110)
- Odluka (agent): `nastavak.Prikaz` smatra tekst novom vezom samo kad se prve 4 reči razlikuju ili je novi tekst kraći od pola starog; inače ga zamenjuje. Dopuna odluke 1.109: tekst se i dalje nikad ne gubi kad veza počne iz početka.
- Razlog: Gemini Transcribe Live 1 prepravlja sredinu prepisa, a pravilo od 40 znakova je svaku takvu ispravku dopisivalo kao ceo nov tekst (poruka 2026-12-15T19:15Z sa desetak ponavljanja).
- Cena: ako model prepravi baš prve 4 reči i promena je dublja od 40 znakova, tekst se dopiše kao ranije (ponavljanje, ne gubitak).
- Izvor: Agent Desk čet 401d91ca (podčet četa „EndLess sajt“), 2026-12-15.

## 2026-12-25, zaključavanje telefona zaustavlja snimanje (1.111, Android)
- Odluka (korisnik): zaključavanje telefona tokom snimanja prekida snimanje. Izvor: čet 2225a31a (podčet 658dac0a), 2026-12-25.
- (agent) Signal je `ACTION_SCREEN_OFF`, prijavljen dinamički samo dok se snima. Ponaša se kao Stop: u režimu uživo upisuje se prikazan tekst (pravilo 1.101), u ostalim se snimak prepisuje do kraja uz parcijalnu bravu procesora (3 min). U polje zaključanog ekrana (lozinka, systemui) tekst ne ide.
- (agent) Ekran se ne gasi sam dok se snima (`FLAG_KEEP_SCREEN_ON` na traci, `keepScreenOn` na glasovnoj tastaturi). Zašto: ranije je snimanje preživljavalo istek ekrana, a sada bi ga istek prekinuo. Zaboravljena pauza pušta ekran posle 10 min. `SttService` nema svoj prozor, pa koristi `SCREEN_DIM_WAKE_LOCK` (zastarela, ali radi), najviše 10 min.
- Nova dozvola `WAKE_LOCK` (obična, bez pitanja korisniku).

## 2026-12-28, mikrofon u zasebnom procesu (1.112, Mac)
- Odluka (agent, po zadatku glavnog četa): strim otvara pomoćni proces, po jedan za svako snimanje; posle 1 s bez izlaska gasi se silom.
- Razlog: `Pa_StopStream` se ponekad ne vrati, a nit u njemu ne može da se prekine. Manje rešenje (napustiti nit, pustiti sesiju) ne garantuje sledeći start, jer PortAudio u istom procesu ostaje u nepoznatom stanju, a mikrofon može da ostane upaljen.
- Cena: još jedan Python proces od oko 20 MB dok Diktat radi. Start nije sporiji.
- Stop, otkaz i nov pritisak važe i dok se mikrofon otvara; otkaz tada poništava nov start, a ne prethodni diktat čiji rep traje.
- Poništavanje: vratiti commit 1.112 i pokrenuti `./make_app.sh kod`.

## 2026-12-28, zaključan telefon ne pokreće snimanje (1.113, Android)
- Odluka (korisnik): dok je telefon zaključan ili je ekran ugašen, bočni taster ne pokreće diktat.
- (agent) Isto važi za pločicu, Record, glasovnu tastaturu i sistemsko prepoznavanje; zato ni odgovor iz obaveštenja na zaključanom ekranu ne može da se diktira. Stop i otkaz se nikad ne odbijaju.
- (agent) Bočni taster ne važi 1,5 s posle paljenja ekrana i 0,7 s posle otključavanja: držanje samo pali ekran, pa bi telefon bez zaključavanja ili sa brzim otključavanjem ipak počeo da snima. Cena: ko upali ekran i odmah drži taster, mora da ponovi. Paljenje prati servis Pristupačnosti; bez njega važi samo osnovna provera.
- Poništavanje: vratiti commit 1.113; rokovi su u `Pokretanje.kt`.

## 2026-12-29, ručna pauza diktata uklonjena (1.114, Mac i Android)
- Odluka (korisnik, 2026-12-29T19:12Z): „sto se tice diktat aplikacije da li mozes iskljuciti iz aplikacije to jest ukloniti totalno da ne postoji deo koji se tice pauziranja i na kompjuteru i na telefonu“. Razlog nije naveden. Zamenjuje deo odluke 1.104 o pauzi.
- Mac: pritisak prekidača dok snima je Stop već na pritisak, ne na puštanje. Držanje posle toga ne otvara meni i ne pokreće novo snimanje. Držanje 0,2 s dok ne snima i dalje otvara meni.
- Telefon: uklonjen je providan prozor koji je hvatao dodir, pa dodir na traku ide aplikaciji ispod; servis Pristupačnosti više ne čita klikove.
- (agent) Rok od 5 s za izgubljeno puštanje tastera računa se od poslednjeg ponavljanja, ne od pritiska. Bez toga bi `§` držan duže od 5 s posle Stop-a pokrenuo novo snimanje, jer je Stop sada na pritisak.
- Ostaje: prepoznavanje pauze u govoru, pauziranje plejera, obnova veze posle prekida i pravila 1.111 do 1.113.
- Poništavanje: vratiti commit 1.114.

## 2026-12-29, okvir uživo po uzoru na Agent Desk (1.115, Mac i Android)
- Odluka (korisnik, 2026-12-29T19:31Z): „ako analiziras agent desk aplikaciju sa ovim zaobljenim ivicama i slicne stvari da li to mozes primeniti i na diktat aplikaciju kada se prica zato sto ovo deluje mnogo nekako jeftino to mozes primeniti i za telefon i za mac taj novi izgled“.
- Zamenjuje odluke od 30.11. o oštrim i ravnim ivicama, punoj crnoj traci i celoj žutoj kutiji pri kašnjenju (1.98, 1.99, 1.101, 1.102). Razlozi iza njih ostaju: površina je neprovidna, bez senke i sivog pojasa; bez stakla, providnosti i crvene tačke.
- (agent) Kašnjenje je žuta ivica od 2 px i površina sa 15 % žute, da se vidi i krajičkom oka, a tekst ostaje isti i ne pomera se.
- (agent) Pala veza na Macu je ista kartica u crvenom, jer je ranije ličila na običan prepis.
- (agent) Telefon: kartica ispod statusne trake, 10 dp od ivica, najviše 640 dp širine u položenom ekranu. Statusna traka se više ne prekriva.
- (agent) Bez animacija: nema prelaza koji bi trebalo gasiti uz smanjeno kretanje.
- (agent) Panel glasovne tastature na telefonu nije menjan; ima svoj stil i nije deo zahteva.
- Poništavanje: vratiti commit 1.115; boje i uglovi su na vrhu `dictate/overlay.py` i u `Kartica.kt`.

## 2026-12-29 · Kompresija zvuka (1.116)
- Odluka (korisnik, 2026-12-29T20:45Z): kompresija na Macu i telefonu radi brzine, podrazumevano uključena, sa opcijom da se isključi; aplikacija Pozivi se ne dira.
- (agent) Soniox: Opus 32 kb/s u Ogg-u, sistemskim koderom, bez nove biblioteke. Na telefonu od Androida 10; stariji ostaju na PCM-u.
- (agent) Gemini Live ostaje na PCM-u jer server odbija ostalo; servis se ne menja ćutke, jer menja tačnost i trošak. Prekidač je tada zatamnjen, sa razlogom ispod.
- (agent) Posle neuspeha kompresije PCM ostaje do restarta aplikacije, da se greška ne ponavlja u svakom diktatu.
- Poništavanje: isključiti prekidač ili vratiti commit 1.116.

## 2026-12-29 · Potvrda upisa (1.117, Mac)
- (agent) Upis je potvrđen čim je tekst bar jednom viđen u polju, pa i ako ga Enter odmah zatim isprazni. Zamenjuje proveru samo na kraju unosa.
- (agent) Ispražnjeno polje bez viđenog teksta ostaje neuspeh: bolje suvišna poruka nego prećutan gubitak. Ponovnog lepljenja nema, da se tekst ne udvoji.
- (agent) Dnevnik beleži svaki upis (`upis ishod=…`), bez teksta i bez sadržaja polja.
- Poništavanje: vratiti commit 1.117.

## 2026-12-29 · Merenje poslatog zvuka (1.118)
- Odluka (korisnik, 2026-12-29T22:07Z): „da li mi mozes reci koliko prostora je zauzeo audio sa sony a koliko gemini od ovih sto smo snimali da li imas i te podatke ako nemas stavi da se debaguje i to“.
- (agent) Jedan red po sesiji; rezervni prepis ide u zaseban red po servisu, da se bajtovi dva servisa ne pomešaju.
- (agent) Broje se bajtovi predati vezi, bez TLS-a; kod Google-a i OpenAI bez HTTP zaglavlja.
- (agent) Telefon piše u svoj folder na deljenoj memoriji, bez nove dozvole i bez elementa u interfejsu; čita se preko kabla ili `adb`.
- Poništavanje: vratiti commit 1.118.

## 2026-12-29 · Stop uživo na telefonu završava istu vezu (1.119, Android)
- Zadatak (glavni čet, 2026-12-29T22:23Z): posle običnog Stop-a jedna veza, bez drugog slanja, bez rezervnog prepisa i bez promene clipboard-a; tekst se ne gubi (1.109), u polje posle Stop-a ne stiže ništa (1.101).
- (agent) Veza se na Stop više ne seče, nego pošalje poslednje komade i završi u pozadini, kao na Macu. Zakasneli tekst dopunjuje isti unos u istoriji. Razlog: samo sečenje bez ponovnog slanja bi izgubilo poslednje reči, a odluka 1.101 kaže da one idu u istoriju.
- (agent) Rezervni prepis kreće samo posle stvarnog pada: greška veze, Soniox bez `finished`, ili veza koja ne završi 30 s posle Stop-a. Sama tišina ga ne pokreće.
- (agent) Otkaz (dugme u aplikaciji) seče vezu i ništa se više ne šalje; tekst sa trake ostaje u istoriji i clipboard-u.
- (agent) Svaki diktat ima svoju vezu i zastavice, da kraj prethodnog ne dira nov diktat.
- Poništavanje: vratiti commit 1.119.

## 2026-12-29 · Soniox bez `finished` je pad (1.120, Mac)
- Zadatak (glavni čet, 2026-12-29T22:38Z): prekid pre kraja prepisa tretirati kao stvaran pad, po pravilima 1.109 i 1.101.
- (agent) Uspeh je samo prepis posle koga je server poslao `finished`, i kad zatvori vezu sa kodom 1000. Važi i za prepis celog snimka, jer se posle uspeha snimak briše.
- (agent) Tekst koji stigne između Stop-a i prekida ide samo u istoriju; dopuna za clipboard računa se od teksta koji je otišao u polje.
- (agent) Rok od 15 s teče od poslednje poruke servera, da dug snimak ne bude proglašen za prekid dok server još radi.
- Poništavanje: vratiti commit 1.120.

## 2026-12-29 · Zvuk za rezervni prepis samo u memoriji (1.121, Mac)
- (agent) Ispravlja 1.109, gde piše da Mac koristi snimak na disku: on je od 1.87 isključen. Zvuk se drži u memoriji dok traje sesija, kao na telefonu, jer glas ne treba da ostaje na disku.
- (agent) Cena: do 115 MB memorije za diktat od sat vremena (32 KB po sekundi). Ako padne i rezervni prepis, zvuk se ne može ponovo prepisati; prepoznat tekst ostaje u istoriji.
- Poništavanje: vratiti commit 1.121.

## 2026-12-30 · Prekinut prepis celog snimka nije uspeh (1.122, Android i Mac)
- Zadatak (glavni čet, 2026-12-29T22:51Z): isto pravilo kao 1.120 za rezervni prepis i glasovnu tastaturu; ostale servise popraviti ako imaju isti obrazac.
- (agent) Soniox: uspeh je samo `finished`, rok 15 s od poslednje poruke. Gemini nema takvu poruku: uspeh je tišina posle teksta ili uredno zatvaranje (1000), sve drugo je prekid.
- (agent) Tastatura posle prekida šalje ceo zvuk drugom servisu ako za njega postoji ključ, kao i diktat uživo (1.109). U polje ide samo ceo prepis, jednom.
- (agent) Ako padnu oba, prepoznat deo ide u istoriju i clipboard, uz poruku na tastaturi; sistemsko prepoznavanje vraća grešku. Zvuk se ne čuva na disku, pa se tada ne može ponovo prepisati.
- Poništavanje: vratiti commit 1.122.

## 2026-12-30 · Bočna traka i odredište pri Stop-u (1.123)

- Android koristi povlačenje preko praga i puštanje kao isti gest za Start i Stop. Prvo stanje je isključeno. Vidljivost ručice je nezavisna od dodirne zone. Prevlačenje po visini podešava položaj samo dok je panel otvoren.
- Ako platforma odbije pokretanje ili čitanje mikrofona, pokušaj se ponavlja najviše jednom kroz vidljivu aktivnost. Dnevnik beleži put, razlog odbijanja i signal. Tišina sama po sebi nije dokaz sistemske zabrane.
- Mac proverava AX pri Stop-u. Poznata neunosna uloga kopira ceo raspoloživi prepis. Nepoznata uloga zadržava postojeći pokušaj upisa i clipboard. Automatsko vraćanje clipboard-a važi dok prepis u njemu pripada Diktatu.

## 2026-12-30 · Podešavanja ivice i ishod upisa (1.124)

- Postojeći ključevi podešavanja ostaju, pa novi izgled preuzima sačuvane vrednosti. Početne vrednosti su desno, vidljiva ručica i uključena vibracija. Kad obe dozvole nedostaju, panel nudi oba sistemska puta.
- Mac koristi ishod već obavljene AX provere za „Kopirano“ samo u nesigurnom režimu bez potvrde. Pokušaj upisa i prikaz poruke ne prelaze u drugi prozor i nemaju dodatno čekanje.

## 2026-12-30 · Duža traka, boje aplikacije i engleski (1.125)

- Odluka (korisnik, 2026-12-30T15:48Z): duža traka, širina ostaje, boje kao u aplikaciji umesto zelenih, sve na engleskom.
- (agent) Izuzeće za Back je 200 dp oko sredine duže trake, umesto da sistem bira deo. Na sredini je potez najčešći.
- (agent) Boja je `colorPrimary` iz teme, ne upisana plava: tako prati aplikaciju i kad telefon promeni paletu. Na telefonima bez Material You (Android 11 i stariji) i aplikacija i ivica imaju podrazumevanu Material boju.
- (agent) Ručica je ista plava, prigušena u mirovanju, a puna dok se snima.
- (agent) `Diktat-live.log` je na engleskom jer iste redove prikazuje okvir uživo. `dnevnik.log` i `Diktat.log` ostaju na srpskom.
- (agent) Opisi dozvola u `Info.plist` (Mac) ostaju na srpskom: izmena paketa traži punu instalaciju i ponovno odobravanje mikrofona i Pristupačnosti. Prevesti ih uz prvu izmenu koja to ionako traži.
- Poništavanje: vratiti commit 1.125.

## 2026-12-30 · Telefon bez clipboard-a, panel, obe strane i providniji okvir (1.126)

- Odluka (korisnik, 2026-12-30): na telefonu se tekst ne kopira sam, čuva se u aplikaciji. Zamenjuje clipboard kao rezervu iz 1.99, 1.101 i 1.109 na Androidu; pravilo da se tekst ne gubi ostaje, a mesto je istorija. Na Macu kopiranje bez polja ostaje.
- Odluka (korisnik): potez i zadržavanje otvara poslednje diktate i dugme za podešavanja; traka je uvek na istom mestu, i uz tastaturu; može levo, desno ili obostrano, zajedno ili odvojeno; strana uz ivicu ekrana je ravna.
- Odluka (korisnik): odustalo se od pokretanja iz Samsung tastature. Ona pod Voice input nudi samo Samsung i Google. Glasovna tastatura Diktata ostaje.
- Odluka (korisnik): podloga okvira malo providnija na telefonu i Macu, i druga boja na Macu kad polje nije izabrano. Zamenjuje neprovidnu površinu iz 1.115. Bez stakla i zamućenja.
- (agent) Podloga je 85 %. Stara prigušena boja (999999) preko bele pozadine nije prolazila 4,5:1, pa je posvetljena na C4C4C4 umesto da podloga bude manje providna. Bez Pristupačnosti Android 12+ sam svodi prozor na oko 80 %, pa se tu 85 % ne dodaje.
- (agent) Na Androidu 12 i starijem polje koje već ima tekst ne dobija upis: SET_TEXT bi zamenio ceo sadržaj. Tekst je u istoriji.
- (agent) Polja za lozinku i PIN se nikad ne popunjavaju, i na otključanom telefonu.
- (agent) Posle razdvajanja strana izabrana kreće od zajedničkih vrednosti, a druga od svojih ranije sačuvanih, ako ih ima. Prvi put obe kreću od zajedničkih.
- (agent) Dva okidanja bočnog tastera u 0,4 s su jedan pritisak.
- (agent) Žuta na Macu znači dve stvari: samo ivica i oznaka su žuti kad polje nije izabrano, a i površina kad prepis kasni.
- Poništavanje: vratiti commit 1.126.

## 2026-12-30 · Dodir kroz bočnu traku (1.127)

- Potez koji krene vodoravno ka sredini od početka pripada Diktatu. Završeni običan dodir, dugo držanje i ostali pokreti idu aplikaciji ispod jednom, nakon puštanja. Uspravan potez dok su otvorena podešavanja i dalje menja visinu.
- Pre ponavljanja dodira izvorna traka postaje nedodirljiva. Čekaju se tri kadra za promenu prozora, a zastavice se vraćaju posle potvrde, otkaza, odbijanja ili roka. Predaja se odbacuje tek posle 300 ms, jer je zakasneo dodir bolji od izgubljenog. Jedan sledeći dodir čeka red. Ponavlja se samo gest koji je pao nazad na traku, i to jednom. Bez mogućnosti prosleđivanja efektivna širina je 12 dp uz sačuvanu korisničku vrednost.
- Na Androidu 12+ okvir i prikaz mikrofona kao obični preklopni prozori dele dozvoljenu ukupnu neprovidnost. Pristupačni preklopni prozori su pouzdani po pravilima za dodire i zadržavaju svoju boju.

## 2026-12-31 · Upis tokom govora i Stop posle slanja (Android 1.128)

- Nova opcija samo na telefonu vraća direktan upis na zahtev korisnika. Podrazumevano je isključena. Android 13+ predaje samo potvrđeni tekst preko aktivne veze sa urednikom. Privremeni rep je u okviru. Ako se izgubi tačno polje, okvir pokazuje ceo prepis, a nastavak upisa čeka isto polje. U nepoznato polje ide tekst samo ako u ovoj sesiji još nije bilo upisa. Promenjen ili nepouzdan prefiks posle obnove ostaje u okviru i istoriji.
- Izabrani tekst, aktivna kompozicija, lozinka, PIN i zaključan ekran blokiraju direktan upis. Ne menjamo vidljivi sadržaj ni poziciju kursora korisnika. Stop koristi samo zatečeni prepis. Zakasneli i dorađeni tekst dopunjuje istu stavku istorije. Pravila 1.101, 1.109, 1.111 i 1.126 ostaju osnova za kraj sesije i istoriju.
- Podopcija „Stop when the message is sent“ podrazumevano je uključena. Signal je isto polje koje ostane prazno najmanje 180 ms nakon upisa. Dugme za slanje samo ubrzava proveru. Postepeno brisanje i uočena selekcija ne pokreću Stop. Naglo brisanje celog sadržaja bez vidljive selekcije može izgledati kao slanje.

## 2026-12-31 · Lokalna pauza za Soniox (Android 1.129)

- Veza se posle 8 s tišine uredno zatvara i ponovo otvara tek kad lokalni detektor čuje govor. Nova veza dobija 1,5 s zvučnog uvoda. Sesija čuva jednu stavku istorije i završava se posle 10 min uzastopne tišine.
- Prekidač se objavljuje isključen. I sa nižim pragom najtiši sintetisani šapat nije otkriven. Buka sme da drži vezu otvorenu. Podešavanje se odnosi samo na Soniox. Mac čeka potvrdu rada na telefonu.

## 2026-12-31 · Prekidači na glavnoj strani i spisak diktata (Android 1.130)

- Odluka (korisnik): na dnu glavne strane vidi se pet poslednjih diktata, a ostali se skroluju unutar spiska.
- (agent) „Type into the field while speaking“ i „Stop when the message is sent“ stoje iznad „Lowercase“, a „Pause sending when I'm silent“ ispod Soniox ključa, samo kad je izabran Soniox. Razlog: u 1.128 i 1.129 bili su u kartici koju glavna strana ne prikazuje.
- (agent) Kad spisak dođe do kraja, potez nastavlja da pomera stranicu.
- (agent) Nov prekidač se proverava testom na pravoj glavnoj strani, ne samo kao zasebna komponenta.
- (agent) Spisak ima stalno vidljivu traku skrola, da se zna da ima još diktata. Nov diktat vraća spisak na vrh, a običan povratak u aplikaciju ostavlja mesto.

## 2026-12-31 · Prelazak u drugu aplikaciju prekida upis (Android 1.131)

- (agent, na osnovu korisnikove primedbe) Aplikacija i polje se vezuju na početku diktata, pre prve reči. Prelazak u drugu aplikaciju ili na početni ekran prekida upis do kraja tog diktata. Zamenjuje pravilo iz 1.128 da se upis nastavlja posle povratka u isto polje; ono sada važi samo unutar iste aplikacije.
- (agent) Diktat započet na početnom ekranu ne upisuje u aplikaciju otvorenu posle toga; tekst je u istoriji.
- (agent) Tastatura, zavesa, Diktatovi prozori, izbor aplikacije i dozvole nisu prelazak. Kad se prednji prozor ne zna, upis se ne prekida, ali tuđe polje i tada ne dobija tekst.
- (agent) Send zaustavlja tek kad je diktat nešto upisao u polje, kao i ranije. Polje je sada vezano pre prve reči, pa se to proverava posebno.
- (agent) Bez opcije „Type into the field while speaking“ ništa se ne menja.
- Poništavanje: vratiti komit 1.131.

## 2026-12-31 · Upis bez zastoja i prelazak u drugu aplikaciju (Android 1.132)

- Odluka (korisnik): kad promeni aplikaciju, tekst se ne vraća u okvir, a snimanje se nastavlja. Okvir je tada mala oznaka „Recording…“.
- (agent) Posle povratka u početno polje upisuje se sve izgovoreno u međuvremenu i upis se nastavlja. Zamenjuje trajni prekid iz 1.131.
- (agent) Povratak važi samo ako polje ima isti sadržaj kao pre odlaska ili sadrži naš poslednji upis. Inače ništa ne ulazi u polje, jer isto polje može da pripada drugom razgovoru. Prazno polje posle povratka nije slanje.
- (agent) Prati se sirov prepis umesto poravnavanja obrađenog teksta, jer sirov samo raste. Poravnanje po rečima služi samo kad obnova veze ponovo prepiše poslednje reči; kad nije pouzdano, upis staje i tekst je u istoriji.
- (agent) Poslednja reč ulazi i posle 1,2 s bez promene, da Send bez Stop-a ne pošalje poruku bez nje. Fraza presečena takvom pauzom ostaje neskraćena.
- (agent) Reč koja poraste posle upisa („progra“, pa „m“) dopisuje se samo ako je kursor još na njenom kraju.
- Poništavanje: vratiti komit 1.132.

## 2026-12-31 · Upis u dodirnuto polje i kraj posle Send-a (Android 1.133)

- Odluka (korisnik): posle Send-a sve nestaje odmah, bez poruke.
- (koordinator) Polje koje korisnik sam dodirne postaje cilj, i u drugoj aplikaciji. Zamenjuje „tuđe polje nikad“ iz 1.131 i 1.132. Prvo polje dobija sve, svako sledeće samo reči posle dodira.
- (agent) Dodir se dokazuje: klik koji javi sistem, ili polje koje je bilo na ekranu u trenutku dodira pa dobilo fokus, otvorilo tastaturu ili pomerilo kursor. Bez dokaza nema upisa.
- (agent) Isto važi za početnu aplikaciju kad je ekran već dodirnut, a polje još nije izabrano. Polje zatečeno na početku ne traži dodir.
- (agent) Granica je prikazan tekst u trenutku dodira. Reči izgovorene neposredno pre dodira, a još neprikazane, idu u novo polje.
- (agent) Slanje se potvrđuje posle 180 ms praznog polja, a uz dodir na Send posle 80 ms, da treptaj polja ne zaustavi diktat.
- (agent) Ručno kucan tekst poslat dugmetom zaustavlja diktat; bez vidljivog dodira na dugme ne zaustavlja.
- (agent) Stvarne greške prepisa i posle Send-a imaju poruku, jer se inače ne bi znalo da deo nedostaje.
- (agent) Okvir prati samo DA je ekran dodirnut. Mesto dodira Android ne daje, a dodir i dalje ide aplikaciji ispod.
- Poništavanje: vratiti komit 1.133.
