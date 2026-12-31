# Diktat

## Obavezno pravilo posle svake izmene

Posle svake izmene u ovom projektu **uvek** uradi ceo ciklus objave:
1. Podigni `versionCode` (+1) i `versionName` (sledeći broj, npr. `1.106`) u `android/app/build.gradle.kts`.
2. Pokreni testove: `./run.sh tests` i `cd android && ./gradlew testDebugUnitTest`.
3. Napravi Android release APK: `cd android && ./build.sh`.
4. Commituj relevantne izmene (kod, testovi, dokumentacija, beleške) i uradi `git push` na `main`.
5. Objavi novo GitHub izdanje sa APK-om na `milev051/diktat`:
   `gh release create vX.Y android/app/build/outputs/apk/release/app-release.apk -R milev051/diktat -t "Diktat X.Y" --target main`
6. Lokalno instaliraj izmene na Mac: `./make_app.sh kod` (posle objave, da instalirana kopija dobije tačnu oznaku verzije bez zastavice `LOKALNA-POPRAVKA`).

## 1.133: upis u dodirnuto polje i trenutan kraj posle Send-a (Android)

- Kad u drugoj aplikaciji, ili u istoj, dodirneš drugo polje, upis se nastavlja u njemu. Prvo polje u diktatu dobija sve do tada izgovoreno, a svako sledeće samo reči posle dodira. Reč koja je u toku ostaje cela u istoriji.
- Bez dodira se ne upisuje ništa, pa ni kad aplikacija sama postavi kursor. Prethodno polje se posle izbora drugog nastavlja tek kad ga ponovo dodirneš.
- Posle Send-a okvir i mikrofon se gase odmah. Ostatak teksta stiže u istoriju u pozadini, a nov diktat može odmah da krene.
- Send se prepoznaje i u polju dodirnutom usred diktata, i kad je u njemu samo ručno kucan tekst, ako se vidi dodir na dugme za slanje.
- Izbor nije siguran u Compose i Chrome poljima koja su već u fokusu uz otvorenu tastaturu, i na veoma velikim stranama. Tada se ne upisuje. Zatvori tastaturu pa dodirni polje, ili dodirni drugo mesto u tekstu.

## 1.132: upis bez zastoja i mala oznaka u drugoj aplikaciji (Android)

- Upis tokom govora prati sirov prepis, a obrada (skraćenice, interpunkcija, mala slova) ide samo nad delom koji se predaje. Ranije je stajao čim se reč dovrši ili dobije zarez, i posle obnove veze.
- Poslednja reč čeka sledeću reč, zatvoren segment, 1,2 s bez promene ili Stop. Fraze iz skraćenica čekaju da budu cele. Već upisan tekst se ne ispravlja; tačan ceo tekst je u istoriji.
- U drugoj aplikaciji snimanje teče, a okvir je samo mala oznaka „Recording…“. Povratak u početno polje upisuje sve izgovoreno u međuvremenu. Ako polje nema isti sadržaj kao pre odlaska, ne upisuje se ništa, a tekst je u istoriji. Stop u drugoj aplikaciji takođe ide u istoriju.
- U `dnevnik.log`: `upis zastoj=promena_aplikacije`, `polje_nije_isto` ili `tekst_promenjen`, i `upis nastavak=…`.

## 1.131: upis samo u aplikaciji u kojoj je diktat počeo (Android)

- „Type into the field while speaking“ se vezuje za aplikaciju i polje izabrano na početku, pre prve reči. Ako polja nema, važi prvo izabrano u istoj aplikaciji.
- Prelazak u drugu aplikaciju ili na početni ekran prekida upis do kraja tog diktata, i posle povratka. Snimanje se nastavlja, ceo tekst je u okviru, a na Stop ide u jednu stavku istorije. U `dnevnik.log` tada stoji `upis prekid=promena_aplikacije`.
- Tastatura, zavesa sa obaveštenjima, Diktatovi prozori i sistemski dijalozi nisu prelazak. Stop posle slanja radi kao ranije, ali tek kad je diktat nešto upisao.

## 1.130: prekidači na glavnoj strani i spisak diktata (Android)

- „Type into the field while speaking“ i „Stop when the message is sent“ su na glavnoj strani, iznad „Lowercase“. „Pause sending when I'm silent“ je ispod Soniox ključa, samo kad je izabran Soniox. U 1.128 i 1.129 bili su u kartici koja se ne prikazuje, pa nisu mogli da se uključe.
- Na dnu strane vidi se pet poslednjih diktata, a ostali (do 100) se skroluju unutar spiska. Na kraju spiska potez nastavlja stranicu. Dodir kopira diktat, a nov diktat vraća spisak na vrh.
- Nov prekidač se proverava na pravoj glavnoj strani (`GlavnaStranaTest`), ne samo kao zasebna komponenta.

## 1.129: lokalna pauza za Soniox (Android)

- Eksperimentalni prekidač „Pause sending when I'm silent“ je isključen dok se na telefonu ne potvrdi da vrlo tih govor pouzdano nastavlja upis. Posle osam sekundi tišine Soniox završava strim, a mikrofon nastavlja lokalno. Nastavak šalje najmanje 1,5 s zvuka ispred prepoznatog govora. Posle deset minuta tišine diktat se zaustavlja i prepis čuva u istoriji.
- Dnevnik odvaja ukupno trajanje snimljenog zvuka, trajanje otvorenih Soniox veza, pauze, bajtove i vreme prvog rezultata po nastavku. Ako je nastavaka više, `prva_rec_ms` je zbir vremena, a `nastavci` njihov broj. [Merenja i ograničenja](docs/soniox-pauza-tisine.md).

## 1.128: upis tokom govora (Android)

- „Type into the field while speaking“ je podrazumevano isključen. Na Androidu 13+ uz Pristupačnost, potvrđeni delovi se predaju aktivnom polju. Kad polje nestane, ceo prepis je ponovo u okviru. Posle prvog upisa samo isto polje dobija nastavak. Tekst se čuva u istoriji i nikad se ne kopira automatski.
- „Stop when the message is sent“ je vidljiv kad je uključen upis tokom govora. Diktat staje kad polje ostane prazno posle slanja. Aplikacije koje preuređuju polje ili korisničko brisanje u jednom koraku mogu da daju isti signal. Sa isključenom podopcijom diktat može da nastavi u istom praznom polju.
- Servisi koji dobiju snimak tek posle Stop-a nemaju tekst za upis tokom govora. U ovom režimu njihovi rezultati idu u istoriju. Zakasneli ili dorađeni tekst ne menja odredišno polje.

## 1.127: dodir ispod bočne trake (Android)

- Uz uključenu Pristupačnost, dodir počinje na traci, a običan pritisak, dugo držanje i skrol se ponove aplikaciji ispod kad se prst pusti. Traka se nakratko učini nedodirljivom. Potez ka sredini i potez sa zadržavanjem ostaju komande Diktata. Uspravno pomeranje u podešavanjima i dalje namešta traku.
- Bez Pristupačnosti zona je široka 12 dp i dodir u njoj ne može da se prosledi. U podešavanjima piše kako da se uključi prosleđivanje. Dva nedodirljiva obična prozora, okvir i mikrofon, dele dozvoljenu neprovidnost na Androidu 12+.
- Ishod svakog prosleđenog dodira je red `dodir …` u `dnevnik.log` na telefonu, bez koordinata i teksta.
- Obična nadogradnja na standardnom Androidu ponovo povezuje servis i učitava novu mogućnost. Ako telefon posle ažuriranja ne prosleđuje običan dodir, proveriti da li je Diktat i dalje uključen u Pristupačnosti i jednom ga isključiti pa uključiti. Detalji i merenje su u [belešci o dodirima](docs/dodir-ispod-ivice.md).

## 1.126: panel na zadržavanje, obe strane i upis bez clipboard-a

- **Upis na telefonu:** Diktat više nikad sam ne piše u clipboard. Na Androidu 13+ tekst ide kroz vezu sa urednikom teksta koju servis Pristupačnosti dobija od sistema (`flagInputMethodEditor`), na kursor i preko selekcije. Na starijem Androidu, ili kad veze nema, upisuje se samo u prazno polje. Svaki diktat je pre upisa u istoriji; kad upis ne uspe, okvir kaže „Saved in history“. U polja za lozinku i PIN se ne upisuje. Clipboard se koristi samo na dodir „Copy“.
- **Zadržavanje:** potez sa ivice i miran prst 0,45 s otvaraju poslednje diktate uz istu ivicu. Dodir na stavku je upisuje u polje sa kursorom, ikonica je kopira, a „Settings“ otvara aplikaciju. Diktat se tada ne pokreće i ne zaustavlja. Panel ne uzima fokus, pa ne dobija ni taster Back; zatvara ga dodir van njega.
- **Strane:** Left, Right ili Both. Kod Both su položaj, dužina i širina zajednički, a mogu i da se odvoje po strani. Dok prst drži jednu traku, druga se ne računa.
- **Mesto i oblik:** traka stoji na istom mestu i kad je tastatura otvorena. Strana uz ivicu ekrana je ravna, a obojeno je tačno od početka do kraja zone. Sa uključenom Pristupačnošću traka je iznad tastature; samo sa „prikazom preko drugih aplikacija“ tastatura može da je prekrije.
- **Bočni taster:** svako okidanje ostavlja red `asistent …` u dnevniku. Ako posle pritiska za Stop reda nema, pritisak nije stigao do Diktata.
- **Okvir (telefon i Mac):** podloga je neprovidna 85 %, a tekst i ivica potpuno. Kontrast teksta je bar 4,5:1 preko svake pozadine, uz svetliju prigušenu boju.
- **Mac:** dok diktat traje, ivica i oznaka okvira požute kad polje sigurno nije izabrano (`boja_cilja.py`, dve iste provere zaredom). Nejasan fokus ostaje obične boje. Odluka o upisu na Stop nije menjana.

## 1.125: duža traka, boje aplikacije i engleski

- **Dužina trake:** od 40 dp do cele bezbedne visine ekrana (računa se po uređaju i orijentaciji). Širina je najviše 48 dp. Android potiskuje Back samo na 200 dp po ivici, pa je na dužoj traci zaštićeno 200 dp oko sredine; van toga Back može da preuzme potez, a tada se diktat ne pokreće i ne zaustavlja.
- **Boje:** ekran ivice, ručica i mikrofon koriste temu aplikacije (`colorPrimary` i srodne, Material You kad postoji) preko `Ui.tema`, i u prozoru preko drugih aplikacija. Nove boje ne upisuj ručno.
- **Jezik:** sav tekst koji korisnik vidi je na engleskom, na telefonu i na Macu. Uputstva modelima, pravila za srpski tekst i dnevnik ostaju na srpskom. `EngleskiTest.kt` pada ako se srpski vrati u Android; uputstva modelima stoje između oznaka `uputstvo modelu: početak` i `kraj`. Na Macu `dijagnostika.objasni` bira opis po tekstu poruke, pa se poruke i taj spisak menjaju zajedno.

## 1.124: podešavanja ivice i potvrda kopiranja

- **Android:** podešavanja ivice imaju prekidače, direktan izbor **Levo** ili **Desno** i klizače sa vrednostima uz nazive. Kad je glavni prekidač isključen, njegove opcije su zatamnjene. Ako bočni prozor nema potrebnu dozvolu, ekran vodi do Pristupačnosti ili prikaza preko aplikacija. Postojeće vrednosti ostaju u istim podešavanjima.
- **Mac:** kod nejasnog fokusa, ako aplikacija ne može da potvrdi upis, okvir kratko prikaže „Copied“. Uz potvrđeni upis nema te poruke.

## 1.123: diktat sa ivice i kopiranje bez polja

- **Android:** u Diktatu otvori **Start from edge** i uključi opciju. Početna traka je desno, sa vidljivom ručicom. Povuci ka sredini dok se mikrofon ne označi, pa pusti. Ponovi da zaustaviš. Kratko povlačenje nema efekta. Podešavaju se strana, visina, dužina, širina zone, vidljivost i vibracija. Dok su podešavanja otvorena, prevuci traku gore ili dole. Skrivena ručica zadržava zonu za gest, a mikrofon se vidi tokom povlačenja.
- **Mac:** Diktat bira način upisa pri Stop-u. Kad AX potvrdi da nema polja, ceo raspoloživi prepis ide u clipboard i prikazuje se „Copied“. Kod nejasnog fokusa postojeći pokušaj upisa se zadržava, a tekst ostaje i u clipboard-u. Prepoznato polje koristi postojeći način upisa. Ako korisnik kopira nešto drugo dok traje lepljenje, Diktat neće vratiti sadržaj iz vremena pre diktata.
- **Provera na telefonu:** Android 10+ može zadržati gest Nazad van trake. Na Androidu 8 i 9 radi dodirni prozor bez sistemskog izuzeća. Kad sistem odbije start mikrofona iz preklopnog prozora, Diktat proba jednom kroz kratku vidljivu aktivnost. Rezultat i prisustvo zvučnog signala beleže se u dnevniku. Prioritet Samsung Edge panela i pristup mikrofonu na stvarnom telefonu treba proveriti.

## Android: zaključan telefon ne pokreće snimanje (1.113)

Novo snimanje kreće samo uz upaljen ekran i otključan telefon. Pravilo je u `Pokretanje.kt`: bočni taster, pločica i dugme Record ga proveravaju pre nego što servis nastane (bez obaveštenja i trake), a servis, glasovna tastatura i sistemsko prepoznavanje neposredno pre otvaranja mikrofona. Stop i otkaz se ne odbijaju. Bočni taster ne važi ni 1,5 s posle paljenja ekrana i 0,7 s posle otključavanja, jer držanje samo pali ekran; za to treba uključena Pristupačnost. `AssistActivity` ima `showWhenLocked` da ne bi čekala otključavanje pa tada pokrenula snimanje.

## macOS: mikrofon u zasebnom procesu (1.112)

Mikrofon otvara isključivo pomoćni proces `python -m dictate.mikrofon_proces`; Diktat ga vodi iz `dictate/mikrofon.py` i prima zvuk kroz cev. Jedan proces služi za jedno snimanje, a sledeći čeka zagrejan (oko 20 MB, mikrofon zatvoren), pa je normalno da uz `run.py` stoji još jedan Python. Ako se posle Stop-a ne ugasi za 1 s, gasi se silom (`SIGKILL`). Trag: `mikrofon_silom` u `dnevnik.log` i „mikrofon nije stao“ u `Diktat.log`. Kad se Diktat ugasi, proces izlazi sam. Testovi pišu u svoj dnevnik (`DIKTAT_DNEVNIK`, postavlja ga `run.sh`).

Na kraju svakog diktata dnevnik beleži koliko je zvuka stvarno poslato (red `zvuk …`), na Macu i telefonu. Polja, putanje i zbir po servisu: `docs/potrosnja-zvuka.md`.

Probe pravih servisa (Gemini, Soniox) pokreći sa podešavanjima instalirane aplikacije, `~/Library/Application Support/Diktat/app/config.json`, učitanim u procesu i bez ispisa. `config.json` u folderu projekta može da bude star i da nosi ključ koji više ne važi.

## Android: zaključavanje zaustavlja snimanje (1.111)

Zaključavanje telefona ili gašenje ekrana dok se snima (i tokom obnove veze) radi isto što i Stop: mikrofon se odmah gasi, a izgovoreno ide uobičajenim putem. Ako polje nije dostupno, tekst je u istoriji. Posle otključavanja snimanje se ne nastavlja samo. Dok se snima, ekran se ne gasi sam zbog isteka vremena. Kod: `Zakljucavanje.kt`.

## macOS: kompaktan meni, 2026-11-04

Ovaj odeljak zamenjuje starija macOS uputstva ispod. Android ekran podešavanja prati isti skup: engleski, bez naslova grupa, Gemini Live ili Google, nezavisna pravila i istorija. Verzija se ne ispisuje.
- Prozor `Speech to Text` je na engleskom, u jednoj uskoj koloni (sadržaj 248 px, sa marginama 272 px) bez naslova nad kontrolama i grupama, sa razmakom od 4 px. Nema stavke ni brojača u menu baru. Podešavanja se otvaraju pri pokretanju aplikacije i ostaju dok se ne pritisne Esc ili X. Klik u drugu aplikaciju ih ne zatvara. Ponovno pokretanje i dalje zaustavlja staru instancu. Checkboxovi su prvi. Na dnu su, jedno pored drugog, dugme miša i Quit. Dugme miša ima okvir i natpis unutra, levo. Istorija ima levo poravnat natpis, skrol bez vidljivog klizača i 10 px unutrašnjeg razmaka. Nazivi mikrofona, servisa i ključa ostaju dostupni čitaču ekrana.
- Verzija se ne prikazuje i nema dugmeta za ažuriranje. Nova GitHub verzija se preuzima i instalira sama, tek kada nema snimanja ni teksta koji čeka upis.
- Početni servis je Gemini Transcribe Live 1 (`gemini-transcribe-live-1`). Može se izabrati i Google Speech-to-Text ili Soniox; izbor se pamti. Gemini 3.5 Transcribe Live je uklonjen u 1.107; ko je imao izabran bilo koji Gemini model (`gemini_live` ili `gemini_live_1`) automatski prelazi na Gemini Transcribe Live 1 sa istim ključem.
- Aktivacija je uvek prekidač. Neprekidno snimanje je uključeno, a oba servisa automatski staju posle 600 sekundi i traže novu aktivaciju.
- Oba servisa prikazuju prepis u okviru za snimanje. Od 1.115 je to tamna kartica (podloga od 1.126 na 85 %) po uzoru na Agent Desk, sa squircle uglovima i tankom ivicom: na Macu dole na sredini, na telefonu ispod statusne trake. Kad prepis kasni, ivica je žuta i površina blago žuta; kad je na Macu veza pala, ista kartica je crvena. Boje i uglovi su na vrhu `dictate/overlay.py` i u `Kartica.kt`.
- Jedno dugme `Record mouse button` stoji levo od `Quit`, u istom redu na dnu. Prikazuje snimljeno dugme ili taster unutar okvira. Natpis je poravnat ulevo. Ponovni klik snima drugo; Esc tokom snimanja briše prečicu i ostavlja prozor otvoren. Esc van snimanja zatvara prozor.
- Ostaju mikrofon, pojedinačna lokalna pravila, pokretanje pri prijavi i istorija teksta do 100 diktata. `Remove punctuation` uklanja interpunkciju kada je uključen (negativna logika); nema zajedničkog prekidača pravila.
- Taster § je uvek uključen, a ` isključen; njihovi izbori i ukupno snimljeno vreme se ne prikazuju. Snimljeni taster miša nosi naziv `Mouse: F18` ili odgovarajući naziv dugmeta.
- Oznaka uz Gemini ključ proverava pristup pri otvaranju menija, završetku unosa i kliku: `…` znači provera, zelena `✓` uspeh, crveno `×` neuspeh. Ishod nije potvrda preostale kvote niti uspešnog audio prepisa. Stari odgovor ne može obojiti novi ključ.
- Nema AI obrade teksta, Groq/OpenAI ključeva, izbora OpenAI transkripcije, utišavanja računara, pauziranja medija, direktnog Gemini upisa tokom snimanja, dijagnostike, čuvanja diktata u clipboard-u ni rezervnih audio snimaka na disku. Dok diktat uživo traje, zvuk je samo u memoriji, da se posle pada veze prepiše drugim servisom. Stari audio fajlovi se ovom izmenom ne brišu.
- `config.desktop_policy` primenjuje fiksno ponašanje i na postojeće instalacije. Svaka instalacija preko make_app.sh bira Gemini Live, bez izmene njegovog ključa. Izbor servisa se inače pamti između pokretanja. Gemini ključ ostaje lokalno.
- Provera: `./run.sh tests`. Instalacija izmena bez promene potpisa i dozvola: `./make_app.sh kod`.

Stariji moduli i njihovi testovi ostaju dostupni za ranije tokove i replay alate; uklonjene mogućnosti nisu dostupne u aktivnoj desktop aplikaciji.


> **English:** Push-to-talk speech-to-text dictation for macOS and Android: hold
> a key, speak, release, and the text is typed into whatever app is in focus.
> The macOS app is written in Python (rumps, PyObjC, sounddevice) and the
> Android app in Kotlin (accessibility service, floating timer); transcription
> uses the Google Web Speech endpoint or Gemini. The rest of this README is in Serbian.

Diktiranje govora u tekst, bez naloga i bez ključeva. Dva dela:

| | stanje |
|---|---|
| **macOS** (ovaj folder) | radi, u svakodnevnoj upotrebi |
| **[Android](android/)** | radi — bočni taster ili mikrofon na tastaturi |

Oba koriste isti Google Web Speech endpoint — onaj koji koristi Chromium.

Ako menjaš kod, pročitaj prvo **[CLAUDE.md](CLAUDE.md)** — tamo su odluke, razlozi
i greške koje su već napravljene.

---

## macOS

Diktiranje na macOS-u: **drži desni Option**, pričaj, pusti — tekst se pojavi u
aplikaciji u kojoj si trenutno. Bez naloga, bez ključeva, bez podešavanja.

```
00 spremno    01…30 snima (crveno od 15s)    žuto = nešto se obrađuje    ⚠️ greška
```

Prepoznavanje ide preko Google Web Speech endpointa — onog koji koristi Chromium,
istog koji zove `SpeechRecognition.recognize_google()`. Besplatan je i srpski mu
ide vrlo dobro (izmerena pouzdanost 0.93).

> Endpoint je nedokumentovan i koristi javni ključ. Radi godinama, ali ga Google
> može ugasiti bez najave. Ako se to desi, `./run.sh doctor` će to jasno reći.

### Izbor provajdera transkripcije

U **Podešavanja → Snimanje i tekst** biraš jedan od tri izvora; Google je podrazumevan.

| Izbor | Model | Ključ | Granica po zahtevu |
|---|---|---|---|
| **Transkripcija: Google** | Web Speech (Chromium) | ugrađen javni | ~30 s |
| **Transkripcija: OpenAI GPT** | `gpt-transcribe` | OpenAI | do 60 min |
| **Transkripcija: Gemini Transcribe Live 1** | `gemini-transcribe-live-1` | Gemini | 600 s |

OpenAI šalje jedan završen snimak tek posle Stop-a na Audio Transcriptions API;
potrebno je da uneseš svoj OpenAI API ključ u **AI → API ključevi → OpenAI API
ključ…**. Ovo je OpenAI Platform API, a ne ChatGPT pretplata.

Gemini Transcribe Live koristi **isti ključ kao AI obrada** (`polish_api_key`) i
na besplatnom nivou nema ni dnevnu ni minutnu granicu. Prednost nad besplatnim
Google endpointom: prima duže snimke, podržava `sr-RS` i dobija nagoveštaj
jezika — a Web Speech najviše greši baš na skraćenicama i stranim nazivima.

**Zvuk se šalje dok pričaš, ne posle Stop-a.** Zato na kraju nema čekanja:

| | zvuk 64.7s | čekanje posle Stop-a |
|---|---|---|
| slanje posle Stop-a | 64.7s | **15.6s** |
| slanje u toku (ovako radi) | 64.7s | **0.0s** |

Ono što je posle toga ostalo bilo je naše: server je gotov 0.5s posle Stop-a bez
obzira na dužinu diktata, a ostatak je bila tempirana pauza kojom se prepoznaje
da je utihnuo. Skraćena je sa 3.0s na 1.0s, uz duži rok kad je celina još u
letu — ukupno čekanje **3.5s → 1.5s**.

Na Mac-u su u **Podešavanja → Snimanje i tekst** dva nezavisna izbora:

- **Prikaži prepis uživo u okviru na ekranu** (podrazumevano uključeno): okvir
  pri dnu ekrana ispisuje prepis dok govoriš, uključujući i međurezultat.
  Okvir nikad ne uzima fokus i propušta klik, pa tekst i dalje ide u polje koje
  je bilo aktivno, a nestaje istog trenutka kad zaustaviš snimanje. Postoji zato što potvrđena celina od Gemini-ja stiže tek na
  pauzi: između dve potvrde inače nema nikakvog znaka da aplikacija čuje.
- **Upisuj tekst tokom snimanja u aktivno polje**: u običnom polju koje
  podržava Pristupačnost privremeni tekst se menja dok govoriš, a potvrđeni
  deo ostaje. Menja se samo rep koji je Diktat upisao. U drugim poljima
  potvrđene celine se kucaju na pauzi. Ovo radi i kad je okvir isključen.
  Ako je uključena AI obrada celog teksta, upis čeka kraj diktata.
- **Prikazuj dijagnostiku uživo**: u okviru pokazuje da li zvuk odlazi na
  mrežu, kada Gemini vraća tekst, koliko čeka red za upis i da li polje prima
  privremeni tekst. Radi i kada je prikaz prepisa isključen. Dugme **Otvori
  dnevnik uživo** otvara `~/Library/Logs/Diktat-live.log`; u njemu su vremena
  i razlozi, bez zvuka, izgovorenih reči i API ključa.

Lokalna instalacija iz projekta sa neuvedenim izmenama koda dobija oznaku
`LOKALNA-POPRAVKA`. Dugme i dalje preuzima novije GitHub izdanje. Posle
raspakivanja vraća lokalni folder `dictate/`, da nesnimljene Mac izmene
ne nestanu. Oznaka verzije postaje oznaka izdanja. Ažuriranje samo iz
foldera projekta i dalje ide kroz `./make_app.sh kod`.
Za povratak na zvanična izdanja oznaka se može ručno ukloniti iz instaliranog
foldera, uz svest da će sledeće izdanje zameniti lokalne izmene.

**Agent Desk na Mac-u:** Diktat prepoznaje njegovu native aplikaciju i u
režimu „auto“ i pri potvrdi živog prepisa koristi standardno lepljenje.
Privremeni prepis ostaje u okviru umesto direktne Accessibility izmene
Agent Deskovog web polja. Potvrđeni tekst se lepi na trenutnom mestu kursora;
prikazani tekst ostaje sačuvan u istoriji i kopijama nezavisno od uspeha unosa.

**Čuvanje prepisa na Mac-u:** svaki prepis se čuva pre nego što se prikaže.
Stop prvo stavlja ceo prikazani diktat u istoriju, pa tek onda
skriva okvir i čeka ostatak obrade. Ovo ne zavisi od lepljenja, aktivnog polja,
mreže ili reda prethodnih diktata. Završetak stare sesije ne briše prikaz nove.
Istorija poslednjih pet diktata opstaje posle ponovnog pokretanja aplikacije.

Nezavisni dnevnik svake verzije prepisa ostaje u
`~/Library/Application Support/Diktat/prepisi/` kao JSONL fajl sa poljem `text`.
Uz njega se atomski čuva `istorija.json`. Ako je glavni fajl oštećen ili je
proces pao tokom upisa, istorija se obnavlja iz ispravnih redova dnevnika.
Rezervne kopije teksta se ne brišu automatski. Ako upis na disk ne uspe,
tekst ostaje u memoriji i status prijavljuje neuspeh; audio se ne briše zbog
navodno uspešnog čuvanja teksta.

U **Podešavanja → Unos i clipboard** prekidač **Čuvaj diktat i u clipboard-u**
bira da li diktat ostaje i u clipboard-u. Početno je isključen: lepljenje
privremeno koristi clipboard, a zatim vraća prethodni sadržaj. Istorija i
rezervne kopije rade nezavisno od prekidača. Ako macOS ne može da pročita
aktivno polje kroz Accessibility, Diktat ipak pokušava unos. Ne ponavlja ga
naslepo, da ne bi duplirao tekst. Bez aktivnog polja ili potrebne dozvole
unos nije garantovan, ali prepis ostaje u istoriji.
Eksterni menadžeri clipboard istorije mogu zabeležiti i privremenu kopiju.

Na Androidu su prikaz uz tajmer i upis tokom govora zasebni izbori. Aplikacija
ima polje za direktan diktat i dugme **Završi**; isto dugme postoji na
plutajućem tajmeru pri diktiranju u drugim aplikacijama.

Mana: komadi sa mikrofona se čitaju samo jednom, pa neuspeo poziv nema šta da
ponovi. Na telefonu takav diktat propada. Mac zato usput čuva zvuk dok prepis
ne uspe (vidi **Sačuvani snimci** ispod).

> **Obična (ne-Live) transcribe varijanta je isprobana pa uklonjena.** Na
> besplatnom nivou ima 3 zahteva u minuti i **25 dnevno**, što za svakodnevni
> rad ne znači ništa. Live varijanta nema ni jednu ni drugu granicu.

Prepis stiže na **latinici** — endpoint za `sr-RS` vraća ćirilicu, i to
nedosledno, pa se pismo poravnava pre svega ostalog. Izmereno: snimak od 19s sa
dve pauze prepiše se za ~9s.

### Izbor modela za manipulaciju teksta

U **Podešavanja → Snimanje i tekst → AI obrada teksta** biraš **Gemini** ili
**Groq GPT-OSS 120B**. Na Androidu je isti izbor u AI kartici. Ovo je odvojeno
od transkripcije: izbor određuje samo podelu na pasuse, tačke, sređivanje i
ponavljanja. Groq-ov model koristi `openai/gpt-oss-120b` preko Groq
chat endpointa. Zvuk se Groq-u ne šalje.

---

## Instalacija

Najlakše: **dvoklik na `Instaliraj.command`** u Finder-u. Prvi put napravi
`/Applications/Diktat.app`, a svaki sledeći put zameni samo kod i pokrene
Diktat iznova, pa dozvole za Mikrofon i Accessibility ostaju.

Isto iz terminala:

```bash
./setup.sh              # venv + zavisnosti + config.json
./make_app.sh install   # ikona u Launchpad-u, pokretanje bez terminala
./make_app.sh azuriraj  # posle izmene koda; isto što radi Instaliraj.command
./run.sh doctor         # provera
```

Posle toga se Diktat otvara kao i svaka druga aplikacija: iz **Launchpad-a**,
iz **Spotlight-a** (cmd+razmak pa „Diktat") ili iz Finder-a, folder
**Applications**. Terminal više nije potreban ni za pokretanje ni za rad.
Ikonica je u traci menija, bez prozora i bez stavke u Dock-u.

`./make_app.sh` bez `install` pravi samo `Diktat.app` u ovom folderu, za rad
na kodu.

### Šta radi `install`

Kopira kod i Python okruženje u `~/Library/Application Support/Diktat` i pravi
`/Applications/Diktat.app` koji ih pokreće.

**Zašto kopija, a ne pokretanje odavde:** macOS aplikaciji pokrenutoj iz
Launchpad-a tiho zabranjuje čitanje foldera Desktop, Documents i Downloads.
Projekat stoji na Desktopu, pa je aplikacija pucala na prvom redu, bez ijednog
pitanja korisniku, i bez ičega u logu osim `PermissionError` na
`.venv/pyvenv.cfg`. U Application Support te zabrane ne važe.

Zbog toga **posle svake izmene koda ide dvoklik na `Instaliraj.command`**
(ili `./make_app.sh azuriraj`), inače instalirana aplikacija ostaje na
starom. Podešavanja i ključevi (`config.json`) se pri tome prenose i ne gube
se.

`install` svaki put pravi i potpisuje bundle iznova, a nov potpis poništava
dozvole za Mikrofon i Accessibility. `azuriraj` zato menja samo kod
(`./make_app.sh kod`), osim kad se promenio deo `make_app.sh` koji pravi
bundle (pokretač i `napravi_app`). Otisak tog dela se pamti pri instalaciji u
`~/Library/Application Support/Diktat/pokretac-otisak`, bez komentara, pa
izmena komentara ne traži novu instalaciju.

Ako nešto krene naopako, aplikacija javi prozorčićem, a ceo ispis stoji u
`~/Library/Logs/Diktat.log`.

Ikona se crta iz koda (`ikona.py`), pa u repozitorijumu ne stoji binarni fajl.

**Ponovni klik na Diktat ga pokreće iznova.** Ako je snimanje zaglavljeno,
dovoljno je da ponovo otvoriš Diktat iz Launchpad-a ili Spotlight-a: stara
instanca se ugasi (posle 2s i silom), a nova krene. Za to je glavni program
bundle-a mali Swift pokretač (`swiftc`, dolazi sa `xcode-select --install`),
jer macOS pokrenutoj aplikaciji na novi klik ne pokreće ništa iznova, samo joj
pošalje poruku, a bash skripta tu poruku ne ume da primi.

### Ažuriranje

Na drugom računaru se ništa ne povlači ručno. Aplikacija pri pokretanju i
jednom dnevno tiho pita GitHub koje je poslednje izdanje (isto koje koristi i
telefon). U podešavanjima nema natpisa verzije ni dugmeta za proveru ili
instalaciju. Nova verzija se i dalje preuzima sama.

Kad je izdanje novije, aplikacija sama preuzme kod, zameni instaliranu kopiju, doinstalira
biblioteke ako se `requirements.txt` promenio i ponovo pokrene Diktat.
`config.json` sa ključevima ostaje. Ako diktat traje, ažuriranje čeka da se
završi. Automatska provera se gasi sa `"update_check": false` u `config.json`.

Menja se samo kod u `~/Library/Application Support/Diktat/app`, a
`/Applications/Diktat.app` ostaje isti. Svaki novi potpis bundle-a poništava
dozvole za Accessibility i Mikrofon, pa bi se posle svakog ažuriranja morale
davati iznova. Izmena samog pokretača (`make_app.sh`) zato i dalje traži punu
instalaciju, koju `Instaliraj.command` sam prepozna.

Razvojna kopija (pokrenuta iz foldera projekta) se ne ažurira sama: tu važe
`git pull` pa dvoklik na `Instaliraj.command`.

**Objavljivanje nove verzije (obavezno posle svake izmene).** Mac i telefon čitaju isto izdanje, pa jedno
izdanje pokriva oba. Izdanje mora da nosi APK (telefon uzima prvi `.apk`), a
oznaka mora biti veća od prethodne i jednaka novom `versionName` u
`android/app/build.gradle.kts` (uz podignut `versionCode`):

```bash
# 1. podigni versionCode i versionName u android/app/build.gradle.kts
./run.sh tests && (cd android && ./gradlew testDebugUnitTest)
cd android && ./build.sh && cd ..
git add <relevantni fajlovi> && git commit -m "Diktat X.Y: ..."
git push origin main                      # kod mora biti na main pre izdanja
gh release create vX.Y android/app/build/outputs/apk/release/app-release.apk \
  -R milev051/diktat -t "Diktat X.Y" --target main
./make_app.sh kod                         # lokalna instalacija na Mac sa novim tagom
```

Mac iz izdanja uzima kod sa `main` u trenutku objave, telefon APK.

---

## Dozvole

macOS traži dve. Pokreni Diktat jednom, pa odobri:

| Dozvola | Gde | Čemu služi |
|---|---|---|
| **Microphone** | System Settings → Privacy & Security → Microphone | snimanje govora |
| **Accessibility** | System Settings → Privacy & Security → Accessibility | čitanje desnog Option-a i lepljenje |

Posle instalacije se dozvole traže za **Diktat**, ne za Terminal. Ako je
aplikacija ranije bila odobrena kao Terminal, obe stavke treba dodati iznova,
sada na ime Diktat.

**Zašto `.app` a ne `./run.sh`:** iz terminala macOS veže dozvole za Terminal,
pa ti hotkey pukne čim promeniš terminal ili ga apdejtuješ. `Diktat.app` je
potpisan i ima svoj identitet, pa dozvole drže. Pošto se bundle pri ponovnoj
instalaciji ne menja (kod stoji izvan njega), jednom date dozvole ostaju.

Automatsko pokretanje pri prijavi na Mac je podrazumevano uključeno. U
**Podešavanja → Pokretanje** možeš ga isključiti ili ponovo uključiti.
(uzmi onaj iz foldera Applications).

---

## Korišćenje

- **Drži desni Option**, pričaj, **pusti** → tekst se zalepi gde ti je kursor.
- **Taster `§`** (levo od jedinice) radi isto, ako je uključen u Podešavanjima.
  Dok je uključen, taj znak se **ne upisuje** nigde; uz modifikator (Shift+§ za
  „±", Cmd+§) taster radi kao i pre.
- **Taster `` ` ``** (levo od Z, pored levog Shift-a) isto, uz zaseban prekidač u
  Podešavanjima, podrazumevano isključen. I on se tada ne upisuje; Shift+` i
  dalje daje „~".
- **Dugme miša** (srednje ili bočno): u Podešavanjima klikni **Snimi dugme
  miša** i pritisni željeno dugme; **Isključi** ga gasi. Snimljeno dugme se
  guta, pa srednji klik više ne otvara linkove, a bočno ne vraća stranicu.
  Bočna dugmad sa podrazumevanim Logi podešavanjem **Back/Forward** rade
  direktno (klik pali, sledeći gasi), a Back/Forward se tada ne izvršava.
  Snima se i taster koji softver miša šalje umesto dugmeta. Esc otkazuje.

Dva nezavisna podešavanja:

- **Režim** — *Drži taster* ili *Prekidač* (podrazumevano prekidač: pritisneš da
  počneš, pritisneš da završiš)
- **Neprekidno** (podrazumevano uključeno) — ukida granicu od 30s, seče na
  **svakoj pauzi** i šalje delove dok pričaš dalje, pa tekst stiže usput.
  Ostatak ide kad zaustaviš.

- **U običnom režimu snimanje staje na 30 sekundi** i tekst ide na obradu; nastavak traži
  nov pritisak. Tako slučajno pokrenut diktat ne može da snima satima. Do tada se ne seče —
  ceo diktat se prepoznaje odjednom. Brojač u menu baru postaje crven na 15s, a žut dok se prethodni tekst obrađuje.
- **Možeš odmah da kreneš u sledeći diktat dok se prethodni još obrađuje.**
  Mikrofon se oslobađa čim pustiš taster. Tekst se lepi **po redosledu snimanja**,
  i kad se kraći drugi snimak prepozna pre dužeg prvog.
- **Snimanje se ne prekida naglo kad pustiš taster** — nastavlja još `tail_seconds`
  (0.8s), jer se taster pušta tačno na kraju poslednje reči pa bi se ona izgubila.
- Ako umesto diktata pritisneš **prečicu** (Option+E i slično), snimanje se otkazuje
  i ništa se ne ubacuje. Desni Option i dalje kuca specijalne znake normalno.
- **Brz start pa odmah stop** se više ne gubi. Pokretanje čeka da se mikrofon
  oslobodi (do ~1.5s), pa je STOP u tom prozoru ranije padao u prazno i snimanje
  je nastavljalo bez kraja. Sada se zapamti i izvrši čim snimanje krene. Dok
  se snima, klik na ikonicu služi kao rezervno **Zaustavi snimanje**.

### Provera da li prepoznavanje radi

```bash
./run.sh test 20           # snimi 20s SA PAUZAMA i ispiši šta je čuo
./run.sh replay ~/x.wav    # pusti postojeći WAV kroz isti put
```

Oba idu kroz **izabrani izvor**, isti koji koristi i aplikacija. Ispis nosi i
broj reči na sekundu zvuka: kratak prepis za dug snimak znači da se nešto
izgubilo usput.

**Testiraj sa pauzama.** Snimak od pet sekundi ima jednu izgovorenu celinu i
prolazi i kad je duži diktat pokvaren — tako je jedan bug (prepis staje na prvoj
pauzi) dugo prolazio neprimećeno.

`replay` ne traži mikrofon: nad istim WAV fajlom se ista greška ponavlja i
posmatra bez slučajnosti. Putanja se navodi ručno. Sačuvan snimak neuspelog
diktata (`~/Library/Application Support/Diktat/snimci/*.wav`) radi i ovde.

### Sačuvani snimci

Dok diktat traje, Mac usput upisuje zvuk u WAV fajl. Kad prepis uspe, fajl se
odmah briše. Kad ne uspe (pala mreža, zaglavljen servis, pad aplikacije), fajl
ostaje i vidi se u Podešavanjima pod **Sačuvani snimci**, sa dugmadima
**Prepiši** i **Obriši**. Prepis ide u clipboard i u istoriju, pa ga nalepiš
sa ⌘V gde treba. Ako je snimak ostao od pre pokretanja, Podešavanja se otvore
sama. Neiskorišćen snimak se briše posle 24 h. Isključuje se prekidačem
„Čuvaj snimak dok se ne prepiše".

Klik na ikonicu otvara **Podešavanja**, a drugi klik ih sklanja; tokom snimanja
isti klik zaustavlja diktat. Istorija, mikrofon, izbor
izvora, tekstualna pravila i ostale opcije nalaze se u prozoru Podešavanja.

---

## Podešavanja (`config.json`)

| Ključ | Podrazumevano | Objašnjenje |
|---|---|---|
| `language` | `sr-RS` | uvek srpski; drugi kod se pri čitanju vraća na `sr-RS` |
| `api_key` | `""` | prazno = ugrađeni javni ključ |
| `transcription_provider` | `gemini_live` | `google`, `gemini_live` (Gemini Transcribe Live 1) ili `soniox`; stari `gemini_live_1` se prevodi u `gemini_live` |
| `openai_api_key` | `""` | OpenAI Platform ključ; ne čuvati ga u repozitorijumu |
| `openai_output_script` | `auto` | `auto`, `cyrillic` ili `latin` |
| `openai_long_recording` | `true` | dugi OpenAI diktat, sa sigurnosnim limitom |
| `openai_max_seconds` | `3600` | gornja granica OpenAI diktata, 60 minuta |
| `gemini_live_insert` | `false` | potvrđene Gemini celine odmah u aktivno polje na Mac-u |
| `recorded_seconds` | `0` | ukupno vreme uhvaćenog zvuka na računaru |
| `lowercase` | `true` | sva slova mala, nezavisno od interpunkcije |
| `strip_punctuation` | `true` | ukloni znakove; separatori `10:30`, `3,5`, `2.0` ostaju |
| `samo_zarezi` | `false` | tačke postaju zarezi, ostaju samo zarezi i upitnici; važi dok je `strip_punctuation` ugašen |
| `profanity_filter` | `false` | `true` bi maskirao psovke (`sranje` → `s*****`) |
| `compress_audio` | `true` | prekidač „Compress audio“: Soniox Opus, Google FLAC (bez `ffmpeg`-a PCM); Gemini Live prima samo PCM. Merenje: `docs/kompresija-zvuka.md` |
| `text_style` | `spoken` | stil koji traži AI; lokalni prekidači za mala slova i interpunkciju su odvojeni |
| `abbreviations` | `true` | „ne znam" → „nzm", „je li" → „je l", „svejedno"/„sve jedno" → „svj"; „15 minuta" → „15min" |
| `abbreviation_rules` | `""` | prazno = ugrađena lista; format `fraza=skraćenica`, jedno po redu |
| `ascii_diacritics` | `false` | `č ć ž š đ → c c z s dj`; menja se i u Podešavanjima |
| `auto_segment` | `false` | seci dug snimak na pauzama i slati u delovima |
| `segment_after_seconds` | `10` | samo uz `auto_segment` |
| `pause_seconds` | `0.7` | koliko tišine znači „kraj misli" |
| `max_request_seconds` | `30` | **snimanje staje ovde**; servis odbija duže |
| `max_seconds` | `290` | gornja granica jednog pritiska tastera |
| `tail_seconds` | `0.8` | koliko još snima pošto pustiš taster |
| `utisaj_zvuk` | `false` | utišaj ceo računar dok snimaš, pa vrati |
| `pauziraj_plejer` | `false` | pauziraj muziku ili video koji svira, pa nastavi |
| `input_device` | `null` | `null` = sistemski; ili ime uređaja |
| `hotkey` | `alt_r` | desni Option; `cmd_r`, `ctrl_r`, `f13`… |
| `hotkey_section` | `true` | i taster `§` pokreće diktat; znak se tada guta |
| `hotkey_grave` | `false` | i taster `` ` `` pokreće diktat; znak se tada guta |
| `mouse_button` | `null` | snimljeno dugme miša (Quartz broj, 2 = srednje); snima se u Podešavanjima |
| `mouse_key_vk` | `null` | ili snimljen taster koji softver miša šalje (79 = F18) |
| `mouse_swipe` | `null` | ili Logi bočno dugme: `back` ili `forward` |
| `mode` | `toggle` | način aktivacije: `hold` (drži) ili `toggle` (pritisni) |
| `continuous` | `true` | bez granice; seče na svakoj pauzi |
| `continuous_max_seconds` | `3600` | sigurnosna granica i za neprekidni režim |
| `segment_after_seconds` | `0` | `0` = seci na svakoj pauzi, ma koliko kratka celina |
| `min_seconds` | `0.35` | kraći pritisak = obična prečica, ne diktat |
| `insert_method` | `auto` | `auto` = kuca tekst i ne dira clipboard (prelazi na lepljenje samo za tekst sa novim redom); `type` \| `paste` \| `clipboard_only` | `paste`, `type` (znak po znak), `clipboard_only` |
| `save_clipboard` | `false` | ostavi diktat i u clipboard-u; isključeno vraća prethodni sadržaj, istorija se uvek čuva |
| `history_size` | `100` | koliko poslednjih tekstova čuvati; prozor pokazuje pet, ostalo se skroluje |
| `show_overlay` | `false` | mala kartica stanja sa vremenom preko ekrana |
| `live_preview` | `true` | okvir sa prepisom uživo (Gemini Live) |
| `overlay_position` | `top-right` | `top-right` ili `bottom` |
| `text_model` | `gemini` | model za manipulaciju teksta: `gemini` ili `groq` |
| `groq_api_key` | `""` | Groq ključ; ne čuvati ga u repozitorijumu |

Posle ručne izmene fajla treba restart; izmene iz Podešavanja rade odmah.

---

## AI obrada teksta

**Podešavanja → Snimanje i tekst**. Prekidač *Uključi AI obradu* je prečica nad alatima
ispod: gašenje pamti zatečen izbor i sklanja ih sa ekrana, paljenje ih vraća.
Izabran alat sam po sebi znači da se AI koristi. Ceo diktat se sačeka, pa se **jednim pozivom**
pošalje jezičkom modelu. Dok se čeka odgovor, u menu baru stoji plavo **AI**.

Traži ključ za trenutno izabrani model: Gemini koristi `polish_api_key`, a Groq
koristi `groq_api_key`. Bez odgovarajućeg ključa obrada se ne može uključiti.

Alati ispod su **nezavisni** — uputstvo se sklapa od izabranih. Sređivanje je
samo jedan od njih, pa možeš tražiti kraći tekst ili emotikon, a da model
interpunkciju i kvačice **ne dira**:

| alat | podrazumevano | šta radi |
|---|---|---|
| Sredi tekst | isključeno | tačke i velika slova; usput i gramatička neslaganja |
| Bez kvačica | isključeno | `č ć ž š đ → c c z s dj`, primenjuje se na kraju |
| …podeli na pasuse | uključeno | prazan red između smisaonih celina |
| Sažmi u tačke | isključeno | spisak tačaka; isključuje pasuse |
| Izbaci ponavljanja | isključeno | udvojena reč ili fraza ostaje jednom |

Ako nijedan alat nije izabran, poziva nema — tekst se lepi kao i inače.

Kad nijedan izabrani alat **ne sme** da menja reči (npr. samo emotikon), izlaz
se poredi sa ulazom reč po reč; ako se razlikuje, lepi se naš tekst. Izmišljena
reč je gora od izostalog emotikona.

Bez *sredi tekst* izlaz modela ide **ponovo kroz tvoja podešavanja** — velika
slova, interpunkcija i kvačice se skidaju po `lowercase`, `strip_punctuation` i
`ascii_diacritics`. Model naime sređuje tekst čim prepisuje rečenice, koliko god
mu se to zabranilo u uputstvu; pasusi i emotikoni pri tom ostaju.

| ključ | podrazumevano | |
|---|---|---|
| `polish_api_key` | `""` | Gemini ključ; potreban samo ako je izabran Gemini |
| `text_model` | `gemini` | `gemini` ili `groq` za manipulaciju teksta |
| `polish_model` | `""` | prazno = `gemini-flash-lite-latest` |
| `polish_prompt` | `""` | prazno = ugrađeno uputstvo |
| `polish_bullets` | `false` | sažmi u spisak tačaka; isključuje pasuse |
| `polish_dedupe` | `false` | izbaci slučajno udvojene reči i fraze |
| `polish_paragraphs` | `true` | deli tekst na pasuse, prazan red između |
| `polish_count` / `polish_count_day` | — | brojač poziva za tekući dan, upisuje ga aplikacija |

Zašto jednim pozivom na kraju a ne po segmentu: model bi inače video krhotine i
izmišljao krajeve rečenica, a broj poziva bi za deset minuta diktata skočio sa
jednog na oko sto pedeset.

Ako model zakaže, lepi se **nedoteran** tekst — model je dodatak, ne uslov.

Kod prolazne greške transkripcije (mreža, timeout, 429 ili 5xx) Google i OpenAI
automatski pokušavaju još **5 puta**. Nevažeći ključ i neispravan zahtev se ne
ponavljaju. Posle poslednjeg pokušaja na telefonu diktat propada, a Mac
zadrži zvuk pod **Sačuvani snimci** (vidi niže).

Kad je *sredi tekst* uključeno, posle modela se i dalje primenjuju lokalni
prekidači `lowercase`, `strip_punctuation`, `join_thousands` i
`ascii_diacritics`. Tako se željeni oblik izlaza može zadati nezavisno od toga
šta je model vratio.

### Kvota i rezervni plan

Google **ne nudi** način da se vidi koliko je zahteva preostalo — ni u API-ju ni
u AI Studio-u. Zato aplikacija sama broji pozive; brojač se resetuje u ponoć.
`gemini-flash-lite-latest` na besplatnom ključu ima
red veličine 500 poziva dnevno, a jedan diktat je jedan poziv.

Šta se dešava kad nešto pukne:

| slučaj | ponašanje |
|---|---|
| potrošena kvota (429) | lepi se nedoteran tekst, poruka kaže zašto |
| podešeni model ukinut ili preimenovan (404) | automatski se ponovo pokušava sa `gemini-flash-lite-latest` |
| i podrazumevani nestao | isključi formalni režim; diktat radi kao pre, model je samo dodatak |
| filter odbije tekst | lepi se nedoteran tekst |

Prepoznavanje govora ne zavisi od ovog ključa — formalni režim može da otkaže u
celini, a diktat i dalje radi.

## Provera snimka drugim modelom (uklonjeno)

Mac je ranije mogao da pošalje isti snimak još jednom (Gemini sluša snimak,
odnosno Groq Whisper uz spajanje preko GPT-OSS) i da ispravi prvi prepis.
Uklonjeno je 22.09.2026: izlaz je često bio lošiji od prvog prepisa, a zvuk je
išao dva puta. Kako je radilo, uputstva modelima i merenja su u
[docs/provera-snimka.md](docs/provera-snimka.md).

Ostala su dva ključa koja su služila i tome:

| ključ | podrazumevano | |
|---|---|---|
| `vocabulary` | `AI, API, Gemini, …` | pojmovi koje Gemini Live dobija kao pomoć pri prepoznavanju |
| `compress_audio` | `true` | isti prekidač, vidi gore; bez dejstva uz Gemini Live |

## Testovi

```bash
./run.sh tests     # pravila nad tekstom, uputstva modelu, tok diktata
```

Ne traže ni mikrofon ni mrežu ni ključ. Android testovi: `cd android && ./gradlew testDebugUnitTest`.

## Ako se ne prepozna sve što si rekao

Uključi **Detaljan log obrade** u Podešavanjima. Zatim se pojavljuje
**Otvori poslednji log…**. Svaki diktat se čuva u `~/Diktat-debug`:

```
2026-08-04_15-31-07.txt        izveštaj
2026-08-04_15-31-07-full.wav   ceo diktat, neisečen
2026-08-04_15-31-07-01.wav     prvi segment
```

Izveštaj sam presuđuje gde se gubi:

```
[02] segment    2.3s  ...-02.wav
     ''   <-- PRAZNO, tekst se izgubio

[CEO DIKTAT]   5.6s
     segmenti pokrivaju 5.6s od 5.6s -> sav zvuk je poslat
     praznih segmenata: 1
```

- **Segmenti ne pokrivaju ceo diktat** → zvuk se gubi pri sečenju.
- **Pokrivaju ga, ali ima praznih** → servis nije prepoznao taj deo; pusti taj
  `.wav` i čuj šta je unutra.
- **Nema ga ni u `full.wav`** → gubi se u snimanju, ne u prepoznavanju.


Ne upisuju se API ključevi ni sirovi HTTP zahtevi. Ako je uključen i postojeći
Gemini tekstualni prolaz, i njegov prompt i rezultat se zapisuju kao poseban
`[AI PROLAZ]`.

Ne zaboravi da isključiš — snima svaki diktat na disk.

---

## Ako nešto ne radi

Prvo uvek `./run.sh doctor`. Za proveru samo mikrofona i prepoznavanja, bez
hotkey-a i lepljenja: `./run.sh test 5`.

**Hotkey ne reaguje** → nema Accessibility dozvole. Ako si već dodao aplikaciju,
izbaci je iz liste (`−`) pa dodaj ponovo — macOS ume da zapamti stari potpis.

**Tekst se lepi dvaput** → verovatno ti rade dve instance. `pkill -f run.py` pa
pokreni jednu.

**Tekst se ne lepi** → probaj `"insert_method": "type"`. Neki terminali i Java
programi ne primaju sintetički Cmd+V. Tekst je uvek i u **Istoriji** u Podešavanjima.

**Vađenje/vraćanje slušalica** → lista uređaja se osvežava sama pred svaki diktat
(~2ms). Spisak mikrofona se osvežava i kada otvoriš Podešavanja.

**Servis vraća 403 ili prazno** → Google je verovatno stegao endpoint. Snimak
se ne čuva, pa taj diktat treba ponoviti; u logu stoji koliko je sekundi govora
ostalo bez prepisa.

---

## Struktura

```
android/       probna Android aplikacija (vidi android/README.md)
dictate/
  app.py       pokretanje, stanje, traka menija (AppKit samo iz glavne niti)
  snimanje.py  start, stop, osigurač, sesija diktata, izbor servisa
  tok_google.py  Google: sečenje na pauzama, segmenti
  tok_openai.py  OpenAI: ceo snimak posle Stop-a
  tok_gemini.py  Gemini Live: strim dok snimaš, pregled uživo
  upis.py      redosled i upis teksta, istorija
  obrada.py    lokalna pravila i AI obrada
  prozor_akcije.py  šta rade dugmad i prekidači u Podešavanjima
  prepis_sacuvanog.py  Prepiši / Obriši za sačuvane snimke
  azuriranje_ui.py  dugme i provera ažuriranja
  rezerva.py   rezervni snimak diktata na disku
  azuriranje.py  preuzimanje i instalacija izdanja sa GitHub-a
  hotkey.py    detekcija desnog Command-a + otkazivanje na prečice
  audio.py     mikrofon → 16 kHz PCM komadi + detekcija pauze
  webstt.py    Google Web Speech endpoint
  insert.py    lepljenje/kucanje u aktivnu aplikaciju
  overlay.py   kartica uživo i mala kartica stanja (podrazumevano isključena)
  settings_window.py  prozor Podešavanja (tri kolone na jednom ekranu)
  azuriranje.py  provera i instalacija novog izdanja sa GitHub-a
  debugdump.py snimanje zvuka i teksta radi poređenja (samo uz `debug: true`)
  config.py    config.json
doctor.py      dijagnostika
selftest.py    snimi 5s i ispiši šta je čuo
run.py         ulazna tačka
ikona.py       crta ikonu aplikacije (poziva je make_app.sh)
make_app.sh    pravi Diktat.app; `install` ga stavlja u /Applications
```
