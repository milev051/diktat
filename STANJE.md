# Stanje
_2026-12-28_
- 1.113 (Android): na zaključanom telefonu ili uz ugašen ekran snimanje ne kreće ni sa jednog ulaza; Stop i otkaz rade uvek. Android 150/150, Python 458/458. Na telefonu nije provereno.
- Sledeći korak (telefon): držati bočni taster uz ugašen ekran, na zaključanom ekranu i odmah po otključavanju; ako običan pritisak ponekad ne krene, smanjiti `POSLE_PALJENJA_MS`.
- 1.112 (Mac): korisnik potvrdio 28.12. da uključivanje i isključivanje radi; zaglavljivanje mikrofona sa novom verzijom još nije viđeno uživo.
- 1.112 (Mac): mikrofon je u zasebnom procesu koji se gasi silom ako `Pa_StopStream` zapne; sesija se završava, tekst ostaje, sledeći pritisak kreće iz novog procesa. Stop i otkaz važe i dok se mikrofon otvara. Python 458/458, Android testovi prolaze (Android kod nije menjan).
- Sledeći korak: posle nekoliko dana rada u `dnevnik.log` tražiti `mikrofon_silom` (zaglavljivanje se desilo, a Diktat je nastavio) i `osigurac` (ne bi smeo više da se javi).
- 1.111 (Android): zaključavanje ili gašenje ekrana tokom snimanja radi kao Stop; ekran se ne gasi sam dok se snima. Python 448/448, Android 143/143. Na pravom telefonu nije provereno.
- Sledeći korak: proba na telefonu (zaključavanje tokom diktata, pauze i sa glasovne tastature; istek ekrana).
- 1.110 (Mac): ispravka sredine prepisa od Gemini Live 1 više ne dopisuje ceo tekst ponovo (`nastavak.Prikaz`). Halucinacije modela (strani engleski tekst) i dalje mogu da se pojave; ako se ponavljaju, probati Soniox. Python 448/448, Android 139/139.
- 1.109 (Mac i telefon): tekst se nikad ne gubi: obnova čuva sav prikazan tekst (i međurezultat), zastoj pokreće obnovu, posle pada mikrofon snima do Stop-a i ceo zvuk se prepisuje drugim putem (dopuna u clipboard i istoriju), neuspelo lepljenje ide u clipboard. Python 446/446, Android 139/139. Odluka u ODLUKE.md.
- 1.108 (Mac i telefon): prekid Gemini Live veze usred diktata (npr. „high demand") više ne briše tekst: veza se sama obnavlja, a ako ne uspe, prepoznat tekst ide u polje uz grešku. Python 434/434, Android 136/136.
- 1.107 (Mac i telefon): uklonjen Gemini 3.5 Transcribe Live; jedini Gemini izvor je **Gemini Transcribe Live 1** (`gemini-transcribe-live-1`, provajder `gemini_live`). Stari izbori `gemini_live` i `gemini_live_1` prelaze na njega, ključ ostaje. Python 428/428, Android 131/131.
- Sledeći korak: provera uživo na Macu i telefonu (Gemini Transcribe Live 1, dug diktat; u `Diktat.log` tražiti „obnova“, u `dnevnik.log` „rezervni_prepis“).
- Sesije koje se same otkažu 0,1 s posle starta (33, 34, 21–24) verovatno su zadržan prekidač od 0,2 s (otkaz i meni), ne kvar prepisa; otkaz se ne beleži u dnevnik, pa nije potvrđeno.
- Otvoreno: provera uživo za `gemini-transcribe-live-1` i ranija provera na telefonu (1.104–1.105: pauza diktata i tekst „Listening…“).
_Ranije (sažetak)_
- 1.106 (2026-12-11): dodat Gemini Transcribe Live 1 uz 3.5; stalno pravilo objave u `README.md` i `CLAUDE.md`.
- 1.105 (2026-11-30, telefon): popravljen donji rez teksta „Listening…“ u traci od jednog reda.
- 1.104 (2026-11-30, Mac i telefon): pauza diktata, okvir raste red po red do 5.
- Folder projekta: `/Users/milev051/Desktop/Projects/Android apps/20260904 Diktat`.
