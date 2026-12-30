# Dodir ispod Android trake

Diktat na puštanju prsta ponavlja dodir ili putanju jednim pozivom `AccessibilityService.dispatchGesture()`. Kratak dodir se ponavlja na početnoj tački kao potez od 16 ms. Za dugo držanje i skrol ponavlja se trajanje do 1.500 ms. Putanja skrola sadrži uzorkovane tačke, dok Android održava približno jednaku brzinu duž putanje. Skrol i dug pritisak zato stižu tek nakon puštanja, bez reakcije ispod prsta u prvom potezu i bez garancije iste inercije. Android može otkazati drugi gest koji je u toku kada servis preda svoj. [Android AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#dispatchGesture(android.accessibilityservice.GestureDescription,android.accessibilityservice.AccessibilityService.GestureResultCallback,android.os.Handler))

Izvorna traka postaje nedodirljiva (`FLAG_NOT_TOUCHABLE`) pre predaje. Promena prozora važi od narednog iscrtavanja, a sistem je onda još prenosi delu koji deli dodire, pa se čekaju tri kadra. Ako gest ipak padne nazad na samu traku (isto mesto, dok je predaja u toku), aplikacija ga nije dobila i ponavlja se tačno jednom. Ni jedan drugi ishod se ne ponavlja, pa dvostruki dodir ne nastaje.

Predaja se odbacuje tek ako je od puštanja prošlo preko 300 ms. Rok za vraćanje trake je 450 ms pre predaje i trajanje gesta plus 450 ms posle nje, dakle uvek posle poslednje moguće predaje. Drugi dodir dok je prvi u toku ide pravo aplikaciji ako traka već propušta. Ako ga je traka primila, prvi čeka da se prst digne, a drugi ide odmah za njim; čeka najviše jedan. Pravi dodir u kratkom razmaku dok gest traje može da ga prekine; to je u dnevniku `otkazano` i ne ponavlja se. Zaključavanje, drugi prst i dodir koji samo zatvori panel preskaču prosleđivanje.

Na 60 Hz tri kadra su oko 48 ms, uz 16 ms za ponovljeni dodir. To nije merenje na telefonu. Svaka predaja ostavlja red u `Android/data/studio.room211.diktat/files/dnevnik.log`, bez koordinata i sadržaja:

`dodir ishod=potvrdjeno predato=1 predaja_ms=48 ukupno_ms=70 gest_ms=16 ponovljeno=0`

- `potvrdjeno`: sistem je završio gest. To ne dokazuje da je aplikacija ispod reagovala.
- `otkazano`: sistem ga je prekinuo, najčešće zbog novog prsta.
- `bez_potvrde`: predat, a odgovor nije stigao do roka.
- `odbijeno razlog=…`: `nema_servisa`, `nema_dozvole_za_gest`, `sistem`, `prozor`, `vraceno_traci`.
- `odbaceno razlog=…`: `zastarelo`, `zakljucano`, `otvoren_panel`, `traka_uklonjena`, `nema_kadra`, `red_pun`.

Nema nijednog reda posle dodira: traka je 12 dp (nema prava na gestove) ili dodir nije ni pao na nju.

Manifest deklariše `canPerformGestures`. Dokumentacija ne traži ručno ponovno uključivanje pri ažuriranju. AOSP pri nadogradnji ponovo učitava metapodatke i povezuje već uključen servis. Ponašanje Samsung nadogradnje nije provereno. Ako servis posle ažuriranja prijavljuje staru mogućnost, traka se sužava na 12 dp, a podešavanja ivice traže da se Diktat u Pristupačnosti isključi i ponovo uključi. [Konfiguracija servisa](https://developer.android.com/guide/topics/ui/accessibility/service#configure) · [AOSP ponovno povezivanje](https://android.googlesource.com/platform/frameworks/base/+/aml_sdk_331812000/services/accessibility/java/com/android/server/accessibility/AccessibilityManagerService.java#605)

Prikaz mikrofona i okvir sa tekstom imaju `FLAG_NOT_TOUCHABLE`. Bez Pristupačnosti na Androidu 12+ oba koriste deo dozvoljene neprovidnosti, jer se pri preklapanju njihove vrednosti sabiraju po Android formuli. Klik unutar dodirljive trake bez Pristupačnosti i dalje pripada traci, koja se tad sužava na 12 dp. [Pravila o prozorima i neprovidnosti](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_TOUCHABLE)
