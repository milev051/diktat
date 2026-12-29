# Koliko je zvuka poslato po diktatu (1.118)

Na kraju svake sesije, i kad se završi greškom ili otkazom, u dnevnik ide jedan red:

```
zvuk sesija=7 vrsta=diktat servis=soniox ishod=ok trajanje=16.5s format=ogg-opus pcm=528000 kodirano=70653 poslato=72100 veza=1 pad=0
```

(Primer je izmišljen, samo da pokaže oblik.)

**Gde je**

- Mac: `~/Library/Application Support/Diktat/dnevnik.log`
- Android: `Android/data/studio.room211.diktat/files/dnevnik.log` na telefonu. Čita se preko
  USB kabla ili sa `adb pull /sdcard/Android/data/studio.room211.diktat/files/dnevnik.log`.
  Posle 256 KB stari deo prelazi u `dnevnik.log.1`. Deinstalacija ga briše.

**Polja**

| Polje | Značenje |
| --- | --- |
| `sesija` | broj diktata od pokretanja aplikacije; `-` kad nije običan diktat |
| `vrsta` | `diktat`; `rezerva` (ponovni prepis posle pada veze, zaseban red po servisu); `sacuvan` (Mac, prepis sačuvanog snimka); `tastatura` i `fajl` (Android) |
| `servis` | `gemini_live`, `soniox`, `google`, `openai` |
| `ishod` | `ok`, `greska`, `otkazano` |
| `trajanje`, `pcm` | zvuk sa mikrofona: sekunde i sirovi bajtovi (16 kHz, 16 bita, mono). Kod `fajl` za OpenAI `pcm` je izračunat iz trajanja |
| `format` | šta je stvarno poslato: `pcm`, `ogg-opus`, `flac`, `wav`; `ogg-opus+pcm` posle pada; `-` ako ništa nije poslato |
| `kodirano` | zvuk posle kodiranja, zbir svih pokušaja |
| `poslato` | ukupno predato vezi, zbir svih pokušaja |
| `veza` | broj otvaranja WebSocket veze, odnosno HTTP zahteva koji su stigli do servisa |
| `pad` | 1 ako je Soniox pao sa Opusa na PCM |

**Šta `poslato` sadrži:** kod Gemini Live i Sonioxa sve što ide kroz WebSocket, dakle base64 i
JSON (Gemini), rukovanje, zaglavlja okvira i odgovore na ping. Kod Google-a i OpenAI telo HTTP
zahteva, bez HTTP zaglavlja. TLS i TCP zaglavlja nisu uračunata nigde. Primljeni podaci se ne broje.

`kodirano` ume da bude veće od `pcm`: Gemini na kraju dobija rep tišine, a posle obnove veze deo
zvuka ide ponovo. Zbir po servisu na Macu:

```
grep -h " zvuk " ~/Library/Application\ Support/Diktat/dnevnik.log* | awk '{delete p; for(i=1;i<=NF;i++){split($i,a,"=");p[a[1]]=a[2]} s[p["servis"]]+=p["poslato"]; t[p["servis"]]+=p["trajanje"]; n[p["servis"]]++} END{for(k in s) printf "%s: %d redova, %.0f s, %.2f MB\n",k,n[k],t[k],s[k]/1e6}'
```

U redu nema teksta diktata, zvuka ni ključeva. Kod: `dictate/potrosnja.py` i `Potrosnja.kt`.
