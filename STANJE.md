# Stanje
_2026-11-30_
- 1.105 (telefon): „Listening…” u traci od jednog reda više nije odsečen dole (TextView bez `includeFontPadding`). Mac nije imao problem. Otvoreno: provera na telefonu.
- 1.104 (Mac i telefon): pauza diktata (Mac: drži prekidač >0,2 s dok snima; telefon: dodir na polje za unos ili traku), Soniox veza se zatvara za vreme pauze; Mac meni na držanje 0,2 s; okvir raste red po red do 5. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.104; Mac instaliran. Otvoreno: provera uživo, posebno da li Chrome javlja klik na polje (ako ne, radi dodir na traku).
- Folder je sada `/Users/milev051/Desktop/Projects/Android apps/20260904 Diktat` (ranije „20260904 Google Speech to Text”). Mac Diktat radi iz novog izvora; stara putanja ostaje samo u potpisanom `diktat.sh` do sledećeg `./make_app.sh install`.
- 1.103 (telefon): traka uživo kao prozor pristupačnosti, potpuno neprovidna (Android 12+ je običan prozor zatamnjivao na ~80 %). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.103. Otvoreno: provera na telefonu.
- 1.102 (Mac): okvir uživo bez senke, neproziran crn prozor. Telefon nije menjan (uzrok tamo nije nađen; čeka snimak ekrana ako se ponovi). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.102; Mac instaliran.
- 1.101: Stop je kraj (Mac i telefon): upisuje se samo tekst sa okvira, ništa ne kasni u polje. Mac okvir crn, oštre ivice, dole na sredini. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.101; Mac instaliran. Otvoreno: provera uživo.
- 1.100 (telefon): Stop radi uvek (drugi pritisak tokom završavanja više ne pokreće novo snimanje), Stop u obaveštenju, dugme „Zaustavi i restartuj Diktat”, traka sama nestaje posle 3 s bez rada. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.100. Otvoreno: provera na telefonu.
- 1.99 (telefon): traka gore 5 redova, ravne ivice, potpuno crna; diktat kreće i bez polja, tada tekst ide u istoriju i clipboard („Kopirano”). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.99. Otvoreno: provera na telefonu.
- 1.98 (telefon): okvir uživo je crna traka gore preko statusne trake, 3 reda, reči ne skaču (varijanta A iz `prototipovi/okvir-gore`). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.98. Otvoreno: provera na telefonu (crno ispod statusne trake, vidljivost ikonica sistema, položen ekran, izrez kamere).
_2026-11-29_
- 1.97: telefon uvek završava upis jednim razmakom (Soniox i Gemini su ga gubili u `LivePrenos.ostatak`, koji trimuje). Mac nije imao problem. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.97. Otvoreno: provera na telefonu sa dva uzastopna diktata.
- 1.96: Mac zaglavljivanje posle Stop popravljeno: PortAudio brava sa rokom (osvežavanje 0,5 s, otvaranje 3 s), zatvaranje strima van brave; nov dnevnik `~/Library/Application Support/Diktat/dnevnik.log` (start/stop/oslobođen/greška, stek svih niti kad osigurač radi). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.96; Mac instaliran. Otvoreno: ako se ponovi, pročitati stek iz dnevnik.log.
_2026-11-28_
- 1.95: „Insert while speaking” uklonjen (Mac i telefon), tekst ide u polje tek na Stop. Soniox: endpoint detection, max_endpoint_delay_ms 500; izmereno: poslednja reč konačna 0,4 s posle govora umesto ~4,3 s. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.95; Mac instaliran. Otvoreno: živa provera mikrofonom.
- 1.94: Gemini Live snima najviše 10 min (Mac i telefon), Google i Soniox 1 h; nastavak Gemini sesije se ne radi. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.94; Mac instaliran.
- 1.93: Mac ikonica ključa gore desno (Gemini/Soniox ključ); „Insert while speaking” na Macu i telefonu (samo konačni delovi); limit 1 h (Gemini 14 min zbog granice sesije). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.93; Mac instaliran. Otvoreno: upis Soniox ključa preko ikonice.
_2026-11-27_
- 1.92: „Remove punctuation” (negacija, podrazumevano uključen) na Macu i telefonu; Mac: drži prekidač 0,5 s = meni; telefon: dugi pritisak na pločicu Diktata = meni. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.92; Mac instaliran. Otvoreno: provera dugog pritiska uživo.
- 1.91: telefon teget kao Mac; žuto samo kad izgovoren zvuk čeka prepis (ne u tišini); prekidač „Punctuation” na Macu i telefonu (podrazumevano isključen). Objavljeno https://github.com/milev051/diktat/releases/tag/v1.91 sa APK-om; Mac instaliran. Otvoreno: provera žutog i prekidača uživo na telefonu.
_2026-11-25_
- 1.90: telefon ima crnu karticu (95 %) fiksne širine, Mac ostaje teget. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.90 sa APK-om. Otvoreno: provera na telefonu.
- 1.89: okvir uživo ponovo teget kartica fiksne širine (kao 1.76) na Macu i Androidu; žuta pri kašnjenju ostaje. Objavljeno https://github.com/milev051/diktat/releases/tag/v1.89 sa APK-om; Mac instaliran. Otvoreno: provera na telefonu.
_2026-11-24_
- Soniox stt-rt-v6 dodat (Mac + Android 1.88). Mac instaliran i radi na Sonioxu; ključ u ~/.config/diktat/soniox_api_key. APK: Agent Desk data/prilozi/c075f8bd…/Diktat-1.88-soniox.apk, čeka ručnu instalaciju i upis ključa (ili dugme za ažuriranje na telefonu). 1.88 objavljena na GitHub-u: https://github.com/milev051/diktat/releases/tag/v1.88; Mac je vidi kao novu i zadržava Soniox. Otvoreno: živ diktat mikrofonom.
_2026-11-13_
- 1.87 objavljena na GitHub-u (commit 429912e, izdanje v1.87 sa APK). Telefon i Mac odsad nalaze nove verzije sami. Android 1.87: titl dole, bez Stop dugmeta.
- Android 1.86: dugme sa verzijom i proverom ažuriranja na vrhu ekrana. APK u Agent Desk data/prilozi/13f303fb…/Diktat-1.86.apk. Ažuriranje ne radi dok se na GitHub ne objavi novije izdanje od v1.76.
- Android 1.85 i Mac: ista podešavanja (Lowercase, Remove diacritics, Abbreviations, servis, ključ). Mac više nema „Remove punctuation”, interpunkcija se uvek uklanja. Telefon: servis i ključ uokvireni, istorija do 100 od ivice do ivice. APK u Agent Desk data/prilozi/13f303fb…/Diktat-1.85.apk. GitHub izdanje i dalje v1.76.
- Android 1.84: bez probe diktata i prekidača interpunkcije (uvek bez). APK u Agent Desk data/prilozi/13f303fb…/Diktat-1.84.apk. GitHub izdanje je i dalje v1.76, zato provera ažuriranja na telefonu ne nalazi ništa; otvoreno: objava izdanja.
- Traka titla: isti luft gore i dole u svakom redu. Mac instaliran; APK 1.83 u Agent Desk data/prilozi/13f303fb…/Diktat-1.83.apk. Python 386/386, Android 114/114.
- Okvir uživo u izgledu titla (centriran, crna traka 75 % po redu, žuta kad kasni), poslednji red se više ne krije. Mac instaliran `kod`; APK 1.82 u Agent Desk data/prilozi/13f303fb…/Diktat-1.82.apk čeka instalaciju. Python 386/386, Android 114/114.
- Okvir za snimanje doteran (Mac kartica sa crvenom tačkom, narandžasta i brža kad prepis kasni, bez poruke; Android kartica tekst + mali Stop, bez brojača, i za Google). APK 1.80 u data/prilozi/936a1d84…/Diktat-1.80.apk, čeka instalaciju na telefon. Mac instaliran (`kod`).
- Google (macOS): delovi se više ne upisuju usput; prepis stoji u okviru „Listening…” kao kod Gemini i lepi se ceo na Stop. 385/385, instalirano `kod`. Android nije menjan.
- macOS Diktat: prozor 272 px, checkboxovi na vrhu. Dugme miša i Quit na dnu.
- „Remove punctuation” uveden umesto „Punctuation” (negativna logika: uključen = uklanja interpunkciju).
- Pravila nezavisna: Lowercase, Remove punctuation, Remove diacritics, Abbreviations, Start at login.
- Istorija do 100, pet redova, bez klizača, unutrašnji razmak 10 px, levi natpis.
- Nema menu bara, brojača ni oznake verzije. Meni ostaje otvoren do Esc ili X. Ažuriranje automatsko.
- Gemini 3.5 Transcribe Live početni (prepis uživo), Google sa istim okvirom. Toggle, 600 s (otvoreno: ukidanje limita, Gemini sesija ima granicu ~15 min).
- Android: isti prekidači uključujući „Remove punctuation”, APK 1.79 složen.
- Testovi: Python 383/383, Android unit testovi prolaze. Instalirano: `./make_app.sh kod`.
- Sledeći korak / otvoreno: živa provera diktiranja mikrofonom; Android instalacija APK-a na uređaj.
- Izvorni čet: ae5ffb6a-4dfa-45f5-8291-3212e0e1972b.



