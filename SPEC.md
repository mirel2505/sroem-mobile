# SroEM Mobile — sarcină de lucru (v1)

## Ce este
Aplicație Android pentru serverul de joc **SroEM** (Silkroad Online pe motorul OpenSRO, Cap 90).
Jocul rulează în browser (WebGPU); aplicația îl împachetează cu controale touch și un panou de control nativ.

## Baza de cod (nu porni de la zero)
- Fork/import din aplicația comunității: https://github.com/Eslamasabry/opensro-mobile
  (Android, Kotlin/Jetpack Compose, WebView peste clientul web OpenSRO, bot NIX integrat, panou de control nativ, gamepad, PiP, pauză desenare pentru baterie; release verificat: v2.10.7)
- Importă codul ei în acest repository (`mirel2505/sroem-mobile`), cu istoricul și licența ei.
- Licență: **AGPL-3.0-or-later** — păstrează LICENSE, THIRD_PARTY_NOTICES și mențiunea **„Powered by OpenSRO"** pe ecranul de încărcare. Botul NIX inclus e GPL-2.0-or-later.

## Schimbările cerute pentru v1 (doar acestea)
1. **Nume aplicație:** „SroEM Mobile" (app label).
2. **applicationId nou:** `com.sroem.mobile` — aplicația trebuie să se instaleze **alături** de original, fără să-l înlocuiască.
3. **Server implicit:** la prima pornire, presetul de server e **Custom Server** cu adresa deja completată:
   `https://sroem.ddns.net`
   (Adresa finală din v0.1.1: https pe portul standard, fără `:5180` — pe http simplu browserul/WebView-ul bloca grafica jocului, context nesigur. Vechea adresă `http://sroem.ddns.net:5180` nu se mai folosește ca implicită.)
   (În codul de bază: `AppSettings.kt` → `ServerPreset.CUSTOM`, `customUrl`; implicit aplicația pornește pe „Play OpenSRO" — asta se schimbă.)
   Adresa rămâne modificabilă de utilizator din panou (pagina **Server**), ca acum.
   Nu e nevoie de logică cu două adrese: numele DNS merge și pe Wi-Fi acasă, și pe date mobile.
4. **Iconiță:** icon adaptive — monograma **„EM"** cu litere aurii în stil Silkroad (ca logo-ul SroEM de pe site), pe fundal închis.
5. **Versiune:** versionName `0.1.0`, versionCode `1`.
6. **Deep link de pe site:** în AndroidManifest, pe activitatea principală, un intent-filter: action VIEW, categoriile DEFAULT + BROWSABLE, data scheme=`sroem` host=`play`. Când un link `sroem://play` e apăsat în browser, aplicația se deschide. (Site-ul folosește asta la butonul Play Now pe mobil: deschide aplicația dacă e instalată, altfel duce la descărcarea APK-ului. Jocul web nu se deschide pe telefon.)

## Ce NU se schimbă
- Logica jocului, botul NIX, panoul de control și modul lui de deschidere (liniuța de pe marginea stângă a ecranului) rămân exact ca în baza de cod.
- Macro există deja în joc (fereastra Experimental) — nu se construiește altul.
- Fără funcții noi în v1.

## Livrare
- Adaugă un workflow GitHub Actions „Build APK" (manual, `workflow_dispatch`, și la push pe `main`) care construiește APK-ul de release și îl publică ca artefact + atașat la un GitHub Release.
- Numele fișierului APK trebuie să conțină versiunea: `SroEM-Mobile-v0.1.0.apk`.
- **Link de descărcare permanent (pentru site):** fiecare Release conține și o copie a aceluiași APK cu numele fix `SroEM-Mobile.apk`. Linkul stabil, care nu se schimbă niciodată la versiuni noi, e `https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk` — site-ul integrează doar acest link.
- **Semnare cu cheie fixă:** generează un keystore propriu al proiectului și pune-l în GitHub Secrets; toate build-urile se semnează cu aceeași cheie. NU folosi cheia debug generată de runner — se schimbă la fiecare build, iar versiunile noi nu s-ar mai instala peste cele vechi (ar cere dezinstalare).
- La final, în issue-ul de lucru: linkul la Release/APK + lista scurtă a fișierelor schimbate față de baza de cod.

## v0.1.1 — branding (după proba v0.1.0)
- În ecranul de pornire al aplicației (`GameChrome.kt`, `BootScreen`): titlul mare „OpenSRO" devine **„SroEM"**, iar rândul mic de sub el, „Powered by OpenSRO", devine mesajul de mulțumire **„Thank you, OpenSRO, for the open-source engine!"**. Creditul către OpenSRO rămâne vizibil pe ecranul de încărcare (obligația licenței AGPL) — doar formularea e de mulțumire. Restul ecranului rămâne identic.
- Mențiunea „Powered by OpenSRO" din joc (clientul web, separat de aplicație) nu se atinge aici.
- **Adresa jocului (nouă, obligatoriu în 0.1.1):** serverul implicit devine `https://sroem.ddns.net` (rădăcină, fără `:5180`, fără `/play`). Varianta `/play` a fost încercată pe 24 dec și abandonată în aceeași zi: rupea încărcarea fișierelor jocului („Asset worker failed"). Dacă utilizatorul are salvată o adresă veche (`http://sroem.ddns.net:5180` sau `https://sroem.ddns.net/play`) dintr-o versiune anterioară, aplicația o migrează automat la noua adresă la prima pornire după update.
- **Auto-update:** la pornire, aplicația verifică o singură dată ultima versiune (`https://api.github.com/repos/mirel2505/sroem-mobile/releases/latest`, câmpul `tag_name`) și o compară cu versiunea instalată. Dacă e mai nouă: dialog cu versiunea nouă și butoanele „Actualizează" / „Mai târziu". „Actualizează" descarcă APK-ul de pe linkul permanent (`.../releases/latest/download/SroEM-Mobile.apk`) și deschide instalatorul Android (permisiunea `REQUEST_INSTALL_PACKAGES`); confirmarea instalării o dă utilizatorul în fereastra de sistem — complet silențios nu permite Android în afara Play Store. Verificarea e silențioasă când nu e nimic nou sau nu e net. În plus, un buton „Verifică actualizări" în panou, pagina System. Fără serviciu de fundal, fără verificări repetate.
- Versiune: versionName `0.1.1`, versionCode `2`. Semnare cu aceeași cheie; Release nou cu ambele asseturi (`SroEM-Mobile-v0.1.1.apk` + copia fixă `SroEM-Mobile.apk`), ca linkul permanent să ducă la noua versiune.

## Actualizări de la dezvoltatorul original (procedură permanentă)
Aplicația NU se actualizează niciodată direct din repository-ul original — APK-ul original e semnat cu cheia lor (nu se instalează peste al nostru) și ar aduce înapoi adresa și numele lor. Fluxul corect: versiune nouă la original → integrată în repository-ul nostru, cu modificările noastre păstrate → publicată ca versiune SroEM → jucătorii o primesc prin auto-update-ul nostru.

**Lista modificărilor noastre față de baza v2.10.7 (se păstrează la orice integrare):**
1. applicationId `com.sroem.mobile`, nume „SroEM Mobile", iconița EM
2. Server implicit `https://sroem.ddns.net` (Custom) + migrările de adrese vechi
3. BootScreen: titlul „SroEM" + „Thank you, OpenSRO, for the open-source engine!"
4. Deep link `sroem://play`
5. Auto-update spre `mirel2505/sroem-mobile` (NU spre repository-ul original)
6. Workflow-ul nostru de build + cheia noastră de semnare (secretul SROEM_SIGNING)

**Procedura la o versiune nouă a originalului:** se aduce codul nou în repository (remote `upstream`), se rezolvă conflictele păstrând lista de mai sus, se rulează testele + build-ul, se semnează cu cheia noastră și se publică următoarea versiune SroEM.

## Comutarea pe domeniul nou — adresa finală a jocului: play.sroem.ro
Site-ul stă la `sroem.ro`, **jocul la `play.sroem.ro`** (decizia lui Mirel, 24 dec noaptea, chatul 1). Versiunea 0.1.4 a apucat să iasă cu `https://sroem.ro` ca implicită — corecția iese direct ca **1.0.0** (prima versiune oficială; seria 0.1.x a fost de construcție):
- Serverul implicit devine `https://play.sroem.ro` (https, fără port).
- Migrare automată la prima pornire după update: adresele salvate `https://sroem.ro`, `https://sroem.ddns.net` (și cele mai vechi: `http://sroem.ddns.net:5180`, `https://sroem.ddns.net/play`) se înlocuiesc cu `https://play.sroem.ro`.
- Deep link-ul `sroem://play` NU se schimbă (ține de schemă, nu de domeniu).
- Versiune: **1.0.0** (versionCode 6), aceeași cheie, ambele asseturi în Release (`SroEM-Mobile-v1.0.0.apk` + copia fixă `SroEM-Mobile.apk`).

## Automatizare upstream (construită 25 dec 2026)

Veghea `opensro-mobile-upstream-watch` (zilnică) nu mai anunță doar în chat. La o versiune nouă upstream, fluxul automat este:
1. Comparare în trei: diferența upstream între tagul integrat și cel nou, fișierele schimbate, suprapunerile cu lista noastră de modificări semnalate ca posibile conflicte, textele vizibile noi extrase separat pentru tradus.
2. Se propune următoarea versiune SroEM (minor +1, versionCode +1).
3. Se compune promptul complet pentru GPT (noutăți, fișiere, conflicte, texte de tradus, regulile fixe ale proiectului).
4. **Email pe sroem.ro@hotmail.com** cu rezumatul + promptul, prin Resend (expeditor noreply@sroem.ro, prin VPS, ca la server). La eșecul trimiterii, promptul complet se postează în chatul 7-SroEM Mobile și se spune clar că emailul nu a plecat.
5. Anunț scurt și în chat. Programul NU construiește și NU publică — GPT rămâne constructorul (decizia lui Mirel, 25 dec).

## v1.3.0 — ordinea la pornire: întâi versiunea aplicației, apoi datele jocului

(Cerut de Mirel, 25 dec, din proba v1.2.0.)

Problemă: când e disponibilă o versiune nouă a aplicației ȘI datele jocului nu sunt descărcate, cele două procese rulează unele peste altele (actualizarea aplicației și descărcarea datelor se suprapun și se încurcă).

Regulă: la pornire, aplicația verifică ÎNTÂI propria versiune. Dacă există o versiune nouă, fluxul de actualizare a aplicației se termină primul; descărcarea/sincronizarea datelor jocului NU pornește până nu e confirmat că aplicația instalată e ultima versiune.

## v1.2.0 — flux de primă deschidere: prezentare, termeni, alegerea modului de joc

(Cerut de Mirel, 25 dec, după proba v1.1.0.)

### Reparație obligatorie în aceeași versiune (bug din proba v1.1.0 pe telefon)

Verificarea datelor trece, jocul începe încărcarea și se blochează la ecranul de loading cu Hotan: `UI image unavailable; retrying: /assets/images/Media_extracted/interface/loading/loading_hotan.texture: Error: TypeError: Failed to fetch` — rămâne pe retrying la nesfârșit. Circumstanțe: descărcarea inițială era încă în curs (~413/1904 MB), jocul pornit în fundal. Observat o dată și la textura europeană de loading, plus un episod „Connection interrupted - retrying". Cauza probabilă: pentru fișierele încă nedescărcate, servirea locală nu lasă cererea să treacă pe rețea, ci o întoarce ca eroare. **Regula de reparat: orice fișier care nu e prezent local TREBUIE preluat transparent de pe server; interceptarea nu are voie să producă niciodată un fetch eșuat.** Se găsește cauza reală în cod, nu se ghicește.

Ordinea la prima deschidere (și până la acceptare):

1. **Prezentare + Termeni și condiții** — un ecran scurt de prezentare a jocului, apoi Termenii și condițiile (textul de mai jos, maxim o pagină, derulabil), cu butoanele „Am citit și accept" / „Nu accept" (închide aplicația). Se arată o singură dată; se reafișează doar dacă se schimbă versiunea termenilor.
2. **Alegerea modului de joc** — ecran cu explicații simple și două opțiuni:
   - **„Joacă direct"** — joci imediat, fișierele se încarcă pe parcurs (ca acum); merge pe Wi-Fi și pe date mobile, dar pe conexiune slabă pot apărea întreruperi și încărcări lente.
   - **„Descarcă jocul" (recomandat)** — o singură descărcare de ~1,9 GB (mărimea exactă din index), apoi jocul merge din telefon: fără căderi și întreruperi de la netul slab, pe date mobile circulă doar legătura cu serverul.
3. **Reguli de descărcare:** pe Wi-Fi, după alegerea „Descarcă jocul", descărcarea pornește automat. Pe date mobile, pornește DOAR cu acordul explicit al utilizatorului, după un avertisment cu mărimea (1,9 GB) și recomandarea de a se conecta la Wi-Fi. Fără acord → rămâne „Joacă direct".
4. **Buton „Joacă în timpul descărcării"** pe ecranul de descărcare: activ după descărcarea nivelurilor esențiale (interfață, luptă, sunete — primele tiers din lista de instalare); jocul pornește, descărcarea continuă în fundal. Integritatea nu e afectată: fișierele se verifică prin SHA-256 înainte de folosire, iar ce nu e încă descărcat se ia de pe server, o singură dată (plasa de siguranță din v1.1.0). Singurul efect posibil pe net slab: descărcarea durează mai mult, pentru că împarte viteza cu jocul.
5. Alegerea se poate schimba oricând din panou, pagina System (buton „Descarcă jocul" pentru cine a ales „Joacă direct"). Aceeași regulă de acord pe date mobile se aplică și sincronizărilor ulterioare cu diferențe mari.

### Termeni și condiții (textul din aplicație, verbatim)

**Termeni și condiții — SroEM**

Prin instalarea și utilizarea aplicației SroEM Mobile, acceptați următorii termeni:

1. **Natura serviciului.** SroEM este un server de joc privat, oferit gratuit și întreținut din donații voluntare. Aplicația și jocul sunt furnizate „ca atare", fără garanții de niciun fel privind disponibilitatea, continuitatea sau funcționarea fără erori.
2. **Limitarea răspunderii.** Nu ne asumăm răspunderea pentru nicio pierdere sau prejudiciu rezultat din utilizarea sau din imposibilitatea utilizării jocului, inclusiv pierderea contului, a personajelor, a obiectelor virtuale sau a progresului, indiferent de cauză: întreruperi, erori tehnice, opriri ale serverului ori alte situații similare.
3. **Contul de utilizator.** Sunteți responsabil pentru păstrarea confidențialității datelor de acces. Nu răspundem pentru accesarea contului de către terți ca urmare a neglijenței dumneavoastră.
4. **Reguli de conduită.** Sunt interzise utilizarea programelor sau a metodelor de trișare, exploatarea erorilor jocului și orice comportament care afectează experiența celorlalți jucători. Încălcarea regulilor poate duce la suspendarea sau la ștergerea contului, fără notificare prealabilă.
5. **Donații.** Donațiile sunt voluntare și nerambursabile. Acestea nu conferă avantaje în joc și nu garantează continuitatea serviciului.
6. **Drepturi de proprietate intelectuală.** SroEM este un proiect neoficial, fără afiliere cu deținătorii drepturilor asupra jocului Silkroad Online. Motorul jocului este OpenSRO, software liber publicat sub licența AGPL.
7. **Date cu caracter personal.** Aplicația nu colectează date cu caracter personal în afara celor strict necesare pentru funcționarea contului de joc.
8. **Modificarea termenilor.** Ne rezervăm dreptul de a modifica acești termeni în orice moment. Continuarea utilizării aplicației după modificare constituie acceptarea noilor termeni.

### Textele ecranelor din flux (verbatim, română corectă și profesională)

- **Prezentare:** „Bine ai venit pe SroEM! Un server clasic de Silkroad Online (Cap 90), tradus în română și deschis tuturor. Călătorește pe Drumul Mătăsii, negustorește și luptă alături de jucători din toată țara."
- **Titlul alegerii:** „Cum doriți să jucați?"
- **Opțiunea A:** „Joacă direct" — „Intrați imediat în joc. Fișierele se descarcă pe parcurs, în timpul jocului; pe o conexiune slabă pot apărea pauze și întreruperi."
- **Opțiunea B:** „Descarcă jocul (recomandat)" — „Descărcați o singură dată aproximativ 1,9 GB, iar jocul rulează apoi din memoria telefonului: fără întreruperi cauzate de conexiunea slabă și fără consum suplimentar de date."
- **Avertisment date mobile:** „Sunteți pe date mobile. Descărcarea are aproximativ 1,9 GB și poate consuma semnificativ din traficul inclus în abonament. Vă recomandăm conectarea la o rețea Wi-Fi." Butoane: „Descarcă acum" / „Mai târziu".
- **Buton în timpul descărcării:** „Joacă în timpul descărcării".

### Calitate vizuală (cerința lui Mirel)

Ecranele noi se construiesc îngrijit, în stilul aplicației (culori, font, butoane): aliniere, spații și ierarhie vizuală corecte, fără elemente aruncate la întâmplare. Toate textele vizibile sunt în română corectă gramatical și formulată profesional — textele de mai sus se folosesc verbatim.

## v1.1.0 — datele jocului descărcate o singură dată, local
Motiv: pe date mobile jocul merge greu pentru că WebView-ul descarcă fișierele jocului întruna. Modelul e cel al launcherului PC (același server, același set de fișiere): descărcare completă o dată, apoi doar diferențele.
Backup înainte de lucru: ramura `backup/v1.0.0` (starea exactă a versiunii 1.0.0) — nu se umblă la ea.
- **Descărcare inițială:** la prima pornire fără date locale, aplicația descarcă întregul set de fișiere al jocului de la serverul configurat (implicit `https://play.sroem.ro`), folosind mecanismul real al serverului (verificat în fișierele live, 25 dec):
  - Lista de instalare: `https://play.sroem.ro/assets/delivery/background-install.json` — 4 niveluri (tiers) doar cu căi, 33.450 fișiere; dă ordinea/prioritatea.
  - Indexul de pachete: `https://play.sroem.ro/assets/packs/manifest.json` — format `sro-asset-pack-index` v3; `assets` (38.344 intrări) cu `{path, packPath, offset, length, mime, sha256, group}` (+ `stored` când e gzip), `groups`, `aliases`. Aici sunt mărimile + SHA-256.
  - Legătura se face prin `path`: conținutul se citește din pachetul `.bin` la offset, se verifică lungime + SHA-256 și se stochează **după SHA-256** (prezență = hash-ul curent din index). Varianta HD: `/hd/packs/manifest.json`.
  - **Mărimi reale, măsurate din indexul live (25 dec 2026):** descărcarea efectivă (194 de pachete, comprimate) = **1.903.179.523 bytes (~1,9 GB)**; spațiul ocupat pe telefon (conținut decodat, unic după hash) = **3.699.682.197 bytes (~3,7 GB)**. Doar fișierele clientului, fără baza de date. Aplicația afișează mărimile calculate din index la zi, nu cifre fixe. Ecran cu progres (număr fișiere + MB), reluare automată la întreruperi. Dacă telefonul e pe date mobile, se arată mărimea totală și descărcarea pornește doar la apăsarea utilizatorului.
- **Joc din local:** fișierele jocului se servesc din stocarea aplicației (interceptare în WebView). Comunicarea cu serverul (login, joc propriu-zis) rămâne online, neschimbată.
- **Sincronizare la pornire:** înainte de joc, comparație manifest server vs local (hash/mărime): se descarcă doar fișierele schimbate sau lipsă. Așa modificările jocului de pe server (ex. limba) ajung automat pe telefon.
- **Siguranță:** orice fișier local lipsă, corupt sau nesigur se ia de pe server — datele locale nu au voie să blocheze sau să strice jocul.
- **Fără buton de ștergere/redescărcare** (decizia lui Mirel, 25 dec): sincronizarea după amprentă face singură tot — fișierul schimbat sau corupt e prins și înlocuit automat, deci butonul e inutil. (Cine vrea spațiul înapoi poate șterge datele aplicației din setările Android.)
- Neschimbate: auto-update-ul aplicației, brandingul, adresa implicită, deep link-ul, botul, controalele.

## Criterii de acceptare
- APK-ul se instalează pe Xiaomi 14T Pro, alături de aplicația originală.
- La prima pornire se deschide direct serverul SroEM (nu opensro.online).
- Login cu contul de test `m/m`, jocul se încarcă și se poate juca.
- Adresa serverului se poate schimba în continuare din panou (Server → Custom Server).
- Un link `sroem://play` apăsat în browserul telefonului deschide aplicația.
