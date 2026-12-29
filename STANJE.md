# Stanje
_2026-12-29_
- 1.115 (Mac i telefon): okvir uživo je kartica po uzoru na Agent Desk: neprovidna tamna površina, squircle uglovi, tanka ivica; kašnjenje je žuta ivica i blago žuta površina, a pala veza (Mac) isto to u crvenom. Python 453/453, Android 155/155. Snimljeno van ekrana, na telefonu nije provereno.
- Sledeći korak: korisnik gleda nov izgled uživo; na telefonu posebno izrez kamere i položen ekran.
- Otvoreno: `make_app.sh kod` se trka sa automatskim ažuriranjem i ume da vrati prethodnu verziju; opis u HRONOLOGIJA.md 29.12.
- 1.114 (Mac i telefon): ručna pauza diktata iz 1.104 potpuno uklonjena iz koda. Mac: dok snima, svaki pritisak je Stop, ma koliko trajao; držanje dok ne snima i dalje otvara meni. Telefon: dodir na traku ili polje ne menja snimanje i ide aplikaciji ispod. Python 449/449, Android 149/149. Na telefonu nije provereno.
- 1.113 (Android): na zaključanom telefonu ili uz ugašen ekran snimanje ne kreće ni sa jednog ulaza; Stop i otkaz rade uvek. Android 150/150, Python 458/458. Na telefonu nije provereno.
- Sledeći korak (telefon): držati bočni taster uz ugašen ekran, na zaključanom ekranu i odmah po otključavanju; ako običan pritisak ponekad ne krene, smanjiti `POSLE_PALJENJA_MS`.
- 1.112 (Mac): mikrofon je u zasebnom procesu koji se gasi silom ako zapne. Potvrđeno uživo: 29.12. u 20:44 `dnevnik.log` beleži `mikrofon_silom … ugasen`, a sledeća sesija je normalno krenula i završila se.
- Sledeći korak: u `dnevnik.log` pratiti koliko često se javlja `mikrofon_silom`; `osigurac` ne bi smeo više da se javi.
- 1.111 (Android): zaključavanje ili gašenje ekrana tokom snimanja radi kao Stop; ekran se ne gasi sam dok se snima. Python 448/448, Android 143/143. Na pravom telefonu nije provereno.
- 1.110 (Mac): ispravka sredine prepisa od Gemini Live 1 više ne dopisuje ceo tekst ponovo (`nastavak.Prikaz`). Halucinacije modela (strani engleski tekst) i dalje mogu da se pojave; ako se ponavljaju, probati Soniox. Python 448/448, Android 139/139.
- 1.109 (Mac i telefon): tekst se nikad ne gubi: obnova čuva sav prikazan tekst (i međurezultat), zastoj pokreće obnovu, posle pada mikrofon snima do Stop-a i ceo zvuk se prepisuje drugim putem (dopuna u clipboard i istoriju), neuspelo lepljenje ide u clipboard. Python 446/446, Android 139/139. Odluka u ODLUKE.md.
- 1.108 (Mac i telefon): prekid Gemini Live veze usred diktata više ne briše tekst: veza se sama obnavlja, a ako ne uspe, prepoznat tekst ide u polje uz grešku.
- Sledeći korak: provera uživo na Macu i telefonu (Gemini Transcribe Live 1, dug diktat; u `Diktat.log` tražiti „obnova“, u `dnevnik.log` „rezervni_prepis“).
- Sesije koje se same otkažu 0,1 s posle starta (33, 34, 21–24) verovatno su zadržan prekidač od 0,2 s (otkaz i meni), ne kvar prepisa; otkaz se ne beleži u dnevnik, pa nije potvrđeno.
_Ranije (sažetak)_
- 1.104 (2026-11-30, Mac i telefon): okvir raste red po red do 5 (pauza iz iste verzije uklonjena u 1.114).
- Folder projekta: `/Users/milev051/Desktop/Projects/Android apps/20260904 Diktat`.
