# Kompresija zvuka ka servisu za prepis (1.116)

Prekidač „Compress audio“ (`compress_audio`), podrazumevano uključen, Mac i Android.

| Servis | Šta se šalje | Kompresija |
| --- | --- | --- |
| Gemini Transcribe Live 1 | PCM 16 kHz (base64) | ne, server je odbija |
| Soniox | Ogg/Opus 32 kb/s, paketi od 20 ms | da |
| Google Web Speech | FLAC, ceo segment odjednom | da, od ranije (Mac: ako ima ffmpeg) |
| OpenAI (samo Android) | FLAC | da, od ranije; nije mereno, nema ključa |

## Merenje (29.12.2026, Mac)

Govor od 16,5 s, sintetički hrvatski glas (macOS „Lana“), izmišljen tekst, pravi pozivi u
realnom vremenu. Sporu vezu pravi posrednik samo za te pozive (`alati/meri_kompresiju.py`):
1 Mb/s uz 40 ms i 200 kb/s uz 100 ms. Medijana, u zagradi opseg.

**Soniox, od Stop-a do konačnog teksta:**

| Veza | PCM | Opus | n |
| --- | --- | --- | --- |
| normalna, serija 1 | 0,56 s (0,54 do 0,80) | 0,52 s (0,51 do 0,53) | 3 |
| normalna, serija 2 | 0,69 s (0,53 do 0,71) | 0,59 s (0,49 do 0,77) | 4 do 5 |
| 1 Mb/s, serija 1 / 2 | 0,70 / 0,82 s | 0,82 / 0,83 s | 3 / 4 do 5 |
| 200 kb/s, serija 1 / 2 | 7,21 / 7,27 s | 0,91 / 0,93 s | 3 / 4 do 5 |

Prvi tekst: normalna 1,38 / 1,72 s naspram 1,19 / 1,49 s; 1 Mb/s 1,64 / 2,01 naspram
2,27 / 2,09; 200 kb/s 3,53 / 3,71 naspram 2,52 / 2,54. Poslato 522 KB naspram 76 KB.
Tačnost (n=3 po slučaju): čist govor 1/49 grešaka u oba, sa šumom 2/49 u oba, isti tekst.
Kodiranje: prosečno 1,5 ms, najviše 4 ms na 100 ms zvuka.

**Google, ceo segment (vreme zahteva), PCM naspram FLAC:** normalna 5,58 s (2,01 do 13,02)
naspram 3,50 s (2,62 do 5,23), n=6, rasipanje je preveliko za zaključak; 1 Mb/s 7,13 naspram
6,18 s, n=2; 200 kb/s 24,0 naspram 15,4 s, n=2. Isti broj grešaka (2). 530 KB naspram 310 KB.

**Gemini Live, samo PCM (n=3):** od Stop-a 1,94 s na normalnoj, 2,91 s na 1 Mb/s,
17,29 s na 200 kb/s (n=2). Poslato 792 KB.

**Zaključak:** na normalnoj vezi i na 1 Mb/s kompresija ne daje merljivo ubrzanje. Velika je
razlika samo na vrlo sporoj vezi, i to za Soniox i Google.

## Zašto ne za Gemini Live

Za ogg, opus, webm, flac, aac, mp3 i mulaw server zatvara vezu (1007): „Unsupported
realtime_input.audio mime_type … use audio/pcm;rate=<hz>“. Dokumentacija takođe traži sirov
16-bitni PCM. Kompresiju WebSocket poruka (`permessage-deflate`) ne prihvataju ni Gemini ni
Soniox. Uzorkovanje nije spuštano, a servis se ne menja ćutke. Kompresija se uz Gemini koristi
samo u rezervnom prepisu preko Sonioxa posle pada veze.

## Prelazak na PCM

Koder je sistemski (AudioToolbox na Macu, `MediaCodec` od Androida 10), bez nove biblioteke.
Kad koder zakaže, server odbije format ili vrati prazan prepis za jasan govor, otvara se nova
veza sa PCM-om. Zvuk ide od poslednje potvrđene reči, a do restarta aplikacije ostaje PCM.
Probano pravim pozivima sa prekidom kodera posle 4,5, 7, 9 i 11 s: 0, 0, 1 i 0 grešaka na 39 reči
(na spoju ume da se pojavi suvišan uzvik).

Soniox kontrolni token `<end>` stiže sa vremenom 0. Ko računa granicu mora da ga preskoči,
inače se rečenica ponovi.

Nije provereno: Opus koder na stvarnom telefonu.
