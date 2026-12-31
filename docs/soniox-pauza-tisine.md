# Lokalna pauza za Soniox na Androidu

Pauza završava Soniox strim praznom porukom i čeka da servis potvrdi kraj. Mikrofon i dalje daje zvuk telefonu. Sledeća veza dobija najmanje 1,5 s prethodnog tihog zvuka i sve kasnije komade, uključujući ono što mikrofon primi dok se veza otvara. Ne čuva se zvuk na disk. Pauza nema status pada veze. Posle deset minuta tišine Stop čuva ceo prepis u istoriji.

## Merenje detektora

Mac `say`, engleske sintetičke glasove Samantha i Whisper, dali su isti tekst u PCM16 mono od 16 kHz. Svaki primer je imao 60 s determinističkog digitalnog šuma pre fraze. Meren je stvarni Kotlin `PauseDetector` i `peakLevel` na komadima od 100 ms. Nivoi su relativni prema punoj skali.

| Govor / vrh šuma | Stari prag, prozori govora | Prag za pauzu, prozori govora | Prvi prozor posle početka uzorka |
| --- | ---: | ---: | ---: |
| Tih govor 0,010 / 0,00060 | 0 | 34 | 0 ms |
| Šapat 0,004 / 0,00060 | 0 | 37 | 100 ms |
| Vrlo tih šapat 0,00055 / 0,00020 | 0 | 0 | Nema okidanja |
| Govor 0,010 / šum 0,007 | 0 | 39 | Veza ostaje otvorena, svih 600 prozora šuma tretira se kao zvuk |

Osetljiviji prag i prethodni zvuk smanjuju rizik od sečenja, ali ceo veoma tih šapat može da ostane ispod praga. Zato je opcija isključena. Fizička proba treba da obuhvati normalan i tih govor, šapat i tihi početak reči posle pauze, sa i bez okolne buke.

## Merenje veze i potrošnje

Test sa dva lažna strima na 16 kHz i 100 ms po komadu koristi 13,2 s zvuka. Pošalje 326.400 B sirovog PCM-a umesto 422.400 B, uključujući ponovljen tihi uvod. Razlika je 96.000 B (22,7 %); ovo nisu bajtovi Opusa ili WebSocketa. Virtuelni sat daje 530 ms do prvog lažnog prepisa, uz 230 ms nametnutih pri otvaranju. Stvarno kašnjenje i trajanje obračuna moraju da se izmere na Soniox-u sa telefona.

Soniox cenu ulaznog zvuka vezuje za trajanje strima. Po njihovom primeru sat otvorenog strima bez teksta iznosi približno 0,06 USD samo za ulazne tokene. Ušteda zavisi od stvarno zatvorenog vremena, bez tekstualnih izlaznih tokena. [Soniox cene](https://soniox.com/pricing) · [Soniox kraj i održavanje veze](https://docs.soniox.com/stt/rt/connection-keepalive)

Gemini Live i Google nemaju ovu opciju. Gemini dokumentuje tarifiranje prema kontekstu i nastavak samo uz odgovarajući protokol i stanje sesije. Google naplaćuje obrađeni zvuk i dokumentuje ručno premošćavanje između tokova. Kontinuitet konteksta i konkretan obračun u režimima koje Diktat koristi nisu potvrđeni. [Gemini Live sesije](https://aistudio.google.com/docs/live-api/session-management) · [Gemini naplata](https://aistudio.google.com/docs/live-api/best-practices#pricing-billing) · [Google cene](https://cloud.google.com/speech-to-text/pricing) · [Google striming](https://docs.cloud.google.com/speech-to-text/docs/v1/transcribe-streaming-audio)
