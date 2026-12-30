# Stanje
_2026-12-30_
- 1.124: Android panel ivice prati odobreni izgled i usmerava na dozvole. Mac pokazuje „Kopirano“ i kad cilj pri Stop-u nije siguran, a upis nema potvrdu. Na fizičkom telefonu i u živom Mac toku nije provereno.
- 1.123 (Android): varijanta A, podesiva bočna zona, ručica može biti skrivena, sistemsko izuzeće na API 29+. Direktni start i jedan rezervni pokušaj kroz aktivnost. Na fizičkom telefonu otvoreno: mikrofon preko druge aplikacije, Samsung Edge panel, IME, rotacija, ceo ekran.
- 1.123 (Mac): Stop bez prepoznatog polja kopira ceo raspoloživi tekst i pokazuje „Kopirano“. Nepouzdan AX fokus zadržava pokušaj upisa i tekst u clipboard-u. Provereno lažnim clipboard-om i snimkom van ekrana.
- 1.122 (telefon i Mac): prekinut prepis celog snimka više ne prolazi kao ceo: rezervni prepis, glasovna tastatura i sistemsko prepoznavanje, Soniox i Gemini. Posle prekida ide drugi servis; ako i on padne, prepoznat deo ostaje u istoriji i clipboard-u (rezerva: istorija). Python 504/504, Android 210/210. Na telefonu nije provereno.
- 1.118 (Mac i telefon): red `zvuk …` u dnevniku na kraju svakog diktata: servis, format, sirov i kodiran zvuk, ukupno poslato (`docs/potrosnja-zvuka.md`). Python 491/491, Android 176/176. Na telefonu nije provereno.
- 1.119 (telefon): rešeno ponovno slanje zvuka posle Stop-a. Stop je sam prekidao vezu, a petlja je to čitala kao pad mreže. Sada ista veza završi, zakasneli tekst ide samo u istoriju. Python 491/491, Android 187/187. Na telefonu nije provereno: posle običnog Stop-a u dnevniku treba da piše `veza=1`, bez reda `vrsta=rezerva`.
- 1.121 (Mac): Soniox veza prekinuta pre kraja prepisa je pad (1.120), a rezervni prepis sada stvarno radi: zvuk sesije je u memoriji, ne na disku. Ranije na Macu nije kretao. Python 500/500, Android 187/187. Uživo prekid nije izazvan.
- Probe servisa pokretati sa `config.json` instalirane aplikacije; onaj u folderu projekta je star.
- 1.117 (Mac): lažna prijava „Polje nije primilo tekst“ uklonjena: polje se prati od početka lepljenja, pa brz Enter više ne izgleda kao neuspeh. Python 477/477, Android 168/168.
- 1.116 (Mac i telefon): prekidač „Compress audio“, podrazumevano uključen: Soniox prima Opus, Google i OpenAI FLAC, a Gemini Live samo PCM (piše uz prekidač). Brže samo na vrlo sporoj vezi; merenje u `docs/kompresija-zvuka.md`. Python 471/471, Android 168/168. Opus koder na telefonu nije proveren.
- 1.115 (Mac i telefon): okvir uživo je kartica po uzoru na Agent Desk: neprovidna tamna površina, squircle uglovi, tanka ivica; kašnjenje je žuta ivica i blago žuta površina, a pala veza (Mac) isto to u crvenom. Python 453/453, Android 155/155. Snimljeno van ekrana, na telefonu nije provereno.
- 1.114 (Mac i telefon): ručna pauza diktata iz 1.104 potpuno uklonjena iz koda. Mac: dok snima, svaki pritisak je Stop, ma koliko trajao; držanje dok ne snima i dalje otvara meni. Telefon: dodir na traku ili polje ne menja snimanje i ide aplikaciji ispod. Python 449/449, Android 149/149. Na telefonu nije provereno.
- 1.113 (Android): na zaključanom telefonu ili uz ugašen ekran snimanje ne kreće ni sa jednog ulaza; Stop i otkaz rade uvek. Android 150/150, Python 458/458. Na telefonu nije provereno.
- 1.112 (Mac): mikrofon je u zasebnom procesu koji se gasi silom ako zapne. Potvrđeno uživo: 29.12. u 20:44 `dnevnik.log` beleži `mikrofon_silom … ugasen`, a sledeća sesija je normalno krenula i završila se.
- 1.109 (Mac i telefon): tekst se nikad ne gubi: obnova čuva sav prikazan tekst (i međurezultat), zastoj pokreće obnovu, posle pada mikrofon snima do Stop-a i ceo zvuk se prepisuje drugim putem (dopuna u clipboard i istoriju), neuspelo lepljenje ide u clipboard. Python 446/446, Android 139/139. Odluka u ODLUKE.md.
- Sledeći korak: provera uživo na Macu i telefonu (Gemini Transcribe Live 1, dug diktat; u `Diktat.log` tražiti „obnova“, u `dnevnik.log` „rezervni_prepis“).
_Ranije (sažetak)_
- Folder projekta: `/Users/milev051/Desktop/Projects/Android apps/20260904 Diktat`.
