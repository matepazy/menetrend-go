<p align="center">
  <img src="branding/menetrendgo-icon-rounded.svg" alt="MenetrendGO logó" width="112">
</p>

<h1 align="center">MenetrendGO</h1>

<p align="center">
  Tervezz utat, nézd meg, hol jár a busz vagy a vonat, és ne felejtsd el megújítani a bérleted.
</p>

<p align="center">
  <a href="https://github.com/matepazy/menetrend-go/releases/latest"><img src="https://img.shields.io/github/v/release/matepazy/menetrend-go?label=kiad%C3%A1s&color=2864D9" alt="Legújabb kiadás"></a>
  <a href="https://github.com/matepazy/menetrend-go/releases"><img src="https://img.shields.io/github/downloads/matepazy/menetrend-go/total?label=let%C3%B6lt%C3%A9sek&color=2864D9" alt="Letöltések"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin és Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licenc-CC%20BY--NC--SA%204.0-lightgrey" alt="Licenc CC BY-NC-SA 4.0"></a>
</p>

A MenetrendGO egy Android-app a hazai tömegközlekedéshez. A MÁVPlusz adataiból tervez útvonalat, élőben mutatja a járműveket a térképen, megállónként listázza az indulásokat, és szól, mielőtt lejár a bérleted. Nem kell hozzá fiók, nem gyűjt analitikát, és az adataid a telefonodon maradnak.

> [!IMPORTANT]
> **Nem hivatalos alkalmazás.** A MenetrendGO független projekt, nem a MÁV-csoport vagy a Volánbusz terméke, és nem áll kapcsolatban velük. Az adatokat a MÁVPlusz webes utazástervezője által használt, nyilvánosan nem dokumentált végpontokról tölti le. Az adatok pontosságáért ezért nem vállalunk felelősséget, és ha a végpontok megváltoznak, az app előzetes figyelmeztetés nélkül leállhat. Pontos információért nézd meg a [MÁV-csoport](https://www.mavcsoport.hu) oldalait.
>
> **Jogtulajdonosoknak.** Ha az alkalmazás vagy a repó az Ön vagy cége jogait sérti (például az adatok felhasználásával), kérem, jelezze a [GitHub Issues](https://github.com/matepazy/menetrend-go/issues) oldalon vagy a [mate@pazmandi.net](mailto:mate@pazmandi.net) email címen, és az érintett tartalmat eltávolítom.

## Tartalom

- [Funkciók](#funkciók)
- [Telepítés](#telepítés)
- [Részletes leírások](#részletes-leírások)
  - [Megállók és indulási tábla](#megállók-és-indulási-tábla)
  - [Kezdőképernyős widget](#kezdőképernyős-widget)
  - [Offline menetrendek](#offline-menetrendek)
  - [Leszállási értesítés (béta)](#leszállási-értesítés-béta)
- [Adatkezelés](#adatkezelés)
- [Fejlesztés](#fejlesztés)
- [Projektfelépítés](#projektfelépítés)
- [Felhasznált térképek és források](#felhasznált-térképek-és-források)
- [Hibajelentés](#hibajelentés)

## Funkciók

| Funkció | Leírás |
| --- | --- |
| Tervezés | Megállókeresés, útvonaltervezés indulási vagy érkezési idő szerint, helyben mentett keresési előzmények. |
| Útvonalrészletek | Átszállások, köztes megállók, menetrendi és várható időpontok, késések, a kiválasztott útvonal a térképen. |
| Átszállási segítség | Figyelmeztet a szoros, nem elérhető vagy kimaradó csatlakozásra, és ha van, megmutatja a következő megfelelő járatot. |
| Forgalmi közlemények | A szolgáltató közleményei (például késés oka, terelés) az érintett járat alatt jelennek meg. |
| Leszállási értesítés | Helyalapú figyelmeztetés a leszállóhely előtt, lezárt képernyőn is frissülő értesítéssel. Béta funkció. |
| Térkép | Élő járműpozíciók, járatrészletek, megállók, járműtípusok. Alap, műholdas, hibrid és vasúti nézet. |
| Indulási tábla és widget | Megállónkénti indulási lista az alkalmazásban és a kezdőképernyőn. |
| Offline menetrendek | Letölthető magyar menetrendek arra az esetre, ha a MÁVPlusz nem érhető el. |
| Bérletek | Ország-, megye- és helyi bérletek rögzítése, lejárati emlékeztetők, tájékoztató érvényességi ellenőrzés az útvonalon. |
| Beállítások | Világos, sötét vagy rendszer szerinti téma, értesítések, helyi adatok kezelése, stabil és béta frissítések. |

Az élő járműadatok és a megnyitott járat előtérben 75 másodpercenként frissülnek, a keresési találatok pedig új kereséssel. Az apphoz alapesetben internet kell, de letöltött offline menetrendekkel a legtöbb funkció kapcsolat nélkül is megy.

### Átszállási segítség részletei

- A későbbi járat keresése figyelembe veszi a gyaloglást és két perc felszállási tartalékot.
- Csak azonos járműnemű járatot ajánl, amely eljut az eredeti következő leszállóhelyig.
- A menetrendi alternatíva külön jelölést kap.
- Normál vagy nem ellenőrizhető átszállásnál nem jelenik meg kiegészítő szöveg.
- Az adatok előtérben automatikusan frissülnek, háttérértesítés nincs.

A közlemény címére koppintva egy panel mutatja a teljes leírást, az érvényességi időt és a szolgáltató hivatkozását.

## Telepítés

1. Töltsd le a legfrissebb APK-t a [GitHub Releases oldalról](https://github.com/matepazy/menetrend-go/releases).
2. Androidon engedélyezd a telepítést abból az alkalmazásból, amellyel letöltötted.
3. Nyisd meg az APK-t és telepítsd.

A beépített frissítéskezelő ugyanezt a kiadási listát figyeli. Az induláskori ellenőrzés alapból be van kapcsolva, és a **Beállítások → Frissítések** alatt kikapcsolható. A letöltést és a telepítést mindig a felhasználó indítja el.

## Részletes leírások

### Megállók és indulási tábla

**Megállók megjelenítése.** A Térkép lap szűrőgombja megnyitja a **Járműszűrők** munkalapot. Itt a **Megállók és állomások** kapcsolóval állítható a megállójelölők láthatósága, a beállítás megmarad. Közelíts rá a megállókra, és koppints egy jelölőre, hogy megnyíljon az indulási tábla. Az állomások peronjait egy közös állomás fogja össze, az utcai megállók megtartják saját szolgáltatói azonosítójukat.

**A tábla felépítése.** Bal oldalon a járat jele és neve, jobb oldalon az indulásig hátralévő idő látható (**x perc**, egy percen belül **Most**). A MÁV-adatok előtérben 30 másodpercenként és kézi frissítéskor töltődnek be. A kimaradás és az ismert vágány vagy kocsiállás is megjelenik. Sikertelen frissítéskor a korábbi adatok mellett hibaüzenet jelenik meg.

**A visszaszámlálás színei.** Pontos időpont és külön felirat helyett a szín jelzi az adat állapotát.

| Szín | Jelentés |
| --- | --- |
| Fekete (sötét témában fehér) | Menetrendi adat |
| Zöld | Élő adat, késés nélkül |
| Sárga | Élő adat, 10 percnél kisebb késéssel |
| Piros | Élő adat, legalább 10 perc késéssel |

### Kezdőképernyős widget

**Hozzáadás.** Az indulási tábla **Widget a kezdőképernyőre** gombjával, vagy a kezdőképernyő widgetválasztójából, ahol kereséssel választható ki a megálló. Több widget különböző megállókat is követhet.

**Megjelenés.** A widget az alkalmazás indulási táblájával azonos elrendezést és járatjelöléseket használ. Lekerekített kártyák tagolják az indulásokat, és annyi teljes sor jelenik meg, amennyi a widget méretébe és a beállított szövegméretbe belefér. A widget átméretezhető, kézzel frissíthető, és koppintásra megnyitja a teljes indulási listát.

**Frissítés.**

- Egy adatfrissítés a következő tíz indulást tárolja.
- A visszaszámlálás a tárolt időkből, hálózati kérés nélkül frissül. Az elindult járat helyére a tárolt lista következő eleme kerül.
- Friss adatot ötpercenként kér (tízperces ütemezési határidővel), valamint akkor, ha a tárolt lista elfogyott, ha a widgetből megnyitod az alkalmazást, vagy ha megnyomod a frissítés gombot.
- Sikertelen kérés után legalább egy perc telik el az újrapróbálásig.
- Az Android energiatakarékossága vagy a kapcsolat hiánya késleltetheti a frissítést.

A widget mindig mutatja, mennyi idő telt el az utolsó frissítés óta. Ez háttérben frissülő nézet, nem folyamatosan élő kijelző.

### Offline menetrendek

A **Beállítások → Offline menetrendek** oldalon letölthetők a Transitous magyar menetrendjei (vasút, Volánbusz, városi közlekedés, hajók). Ugyanitt vonalanként és megállónként böngészhető a menetrend.

**Mikor használja az alkalmazás?** Csak akkor, ha a MÁVPlusz nem válaszol. Ilyenkor az indulási táblák, a widget, a járatok megállói és az útvonaltervezés is az offline adatokból működnek. Minden ilyen találatot „Offline menetrend” felirat jelöl.

> [!NOTE]
> Az offline adatok csak menetrend szerinti időket tartalmaznak. Késésről, kimaradásról és közleményekről offline nincs információ.

**Honnan jönnek az adatok?**

- A csomagok listája a Transitous forrásjegyzéke (`feeds/hu.json` a public-transport/transitous GitHub-repóban). Naponta legfeljebb egyszer frissül, kapcsolat nélkül a beépített másolat látszik.
- A letöltés a Transitous által ellenőrzött GTFS-másolatból történik (`api.transitous.org/gtfs/hu_<név>.gtfs.zip`). Ha ez nem érhető el, az alkalmazás a kiadó eredeti fájlját tölti le. Hitelesítést igénylő forrás csak a Transitouson keresztül érhető el.

**Feldolgozás és tárolás.**

- A készülék csak az előző nap és a következő 30 nap járatait, valamint a használt megállókat, vonalakat és szolgáltatókat tartja meg.
- A megállósorrendek közös mintákba kerülnek, az időpontok percre kerekítve, tömörített saját formátumban tárolódnak (`files/offline/*.mgtt`).
- A letöltött eredeti fájl a feldolgozás után törlődik. A Volánbusz helyközi menetrendje így kb. 9,5 MB letöltésből kb. 2 MB lesz.
- A feldolgozás az Android háttérfeladat-ütemezőjében fut. Az automatikus frissítés hetente, csak Wi-Fi-n és töltés közben keres változást.

### Leszállási értesítés (béta)

#### Bekapcsolás

> [!NOTE]
> A funkció béta, és alapból rejtett. A **Beállítások → Fejlesztői beállítások → Leszállási jelzés (béta)** kapcsolóval jeleníthető meg.

Kikapcsolásakor az aktív követés és a hozzá tartozó értesítések is leállnak.

#### Használat

1. Az **Utazás részletei** menetrendjében koppints a leszállóhely melletti csengőre.
2. A megnyíló **Leszállási jelzés** lapon felszálláskor indítsd el a jelzést.
3. Az aktív jelzés állapota ugyanennél a megállónál látszik. A csengővel bármikor újra megnyithatók a vezérlők.

Figyelmeztetési időt nem kell választani, a járatot a megérintett leszállóhely határozza meg. Egyszerre egy utazás követhető. A funkcióhoz pontos helyhozzáférés és engedélyezett értesítések kellenek. Android 16-tól támogatott eszközön Live Update értesítés jelenik meg, máshol hagyományos folyamatos értesítés. A kiemelést a rendszer és a felhasználói beállítások szabályozzák.

#### Mikor jelez?

A figyelmeztetés akkor érkezik, amikor belépsz a leszállóhely körüli körbe. A kör az utazás térképén és az általános térképen is látható.

| Járműnem | A kör sugara |
| --- | --- |
| Helyi járat | 100 m |
| Helyközi és vonatpótló busz | 150 m |
| Vasút és HÉV | 250 m |

- A jelzés nem függ az útvonalegyezéstől, a becsült érkezéstől vagy az élő érkezési időtől, ezért terelésnél is működik.
- Az útvonalhoz illesztés csak a megállószámot és a folyamatjelzőt egészíti ki. Eltéréskor légvonalbeli távolság jelenik meg.
- Hurkolt útvonalon, vagy ha a felszállóhely már a körön belül van, a cél korábbi megközelítése is kiválthatja a jelzést.
- A kör elérése szakaszonként egyszer figyelmeztet.
- A megérkezés külön feltétel. Ehhez két, legalább három másodperccel elválasztott, friss és lassú helyjel kell a cél 100 méteres környezetében.
- Élő érkezési idő csak akkor jelenik meg, ha a járat és a megálló egyezik a menetrendi előfordulással, egyébként menetrendi idő látható.
- A hangot és a rezgést a rendszer értesítési csatornája és a Ne zavarjanak mód szabályozza.

#### Helymeghatározás és pontosság

Csak friss, legfeljebb 100 méteres pontosságú helyjel számít, és a pontossági tartománynak is a körön belül kell lennie. Az irreális helyzetugrásokat az alkalmazás kiszűri.

> [!WARNING]
> Bizonytalan helyjelnél a jelzés késhet vagy elmaradhat. Kényszerített leállítás vagy kikapcsolt telefon mellett egyáltalán nincs jelzés, ezért ne hagyatkozz kizárólag erre a funkcióra.

A helyfrissítések sűrűsége a céltól mért légvonalbeli távolságtól függ, terelés közben is.

| Helyzet | Kért időköz |
| --- | --- |
| Távol a céltól | 20 másodperc |
| Közeledéskor | 10 másodperc |
| Közel a célhoz | 5 másodperc |
| Közvetlenül a kör előtt és benne | 2 másodperc |
| Első helyjelre várva | 5 másodperc |

A váltási távolságok a járműnem konzervatív felső sebességével számolnak. A hálózati helymeghatározás csak ritkább tartalékforrás. Ezek kért időközök, a tényleges gyakoriságot az Android és a vétel is befolyásolja.

#### Akkumulátor és adatforgalom

- Az értesítés csak akkor frissül, ha a látható tartalma változik.
- Élő érkezési adatot induláskor, majd a cél 5 km-es környezetében kér, legfeljebb percenként. A figyelmeztetés után és átszállásra várva nincs ilyen kérés.
- Az állapot kétpercenként mentődik, a jelzés és az átszállás állapota azonnal.
- A tényleges akkumulátorhasználat készülékfüggő.

#### Átszállás, leállítás és korlátok

- Átszálláskor a helyfrissítések szünetelnek, a következő járműre felszállást meg kell erősíteni.
- A végső leszállóhelynél a követés befejeződik. Kézzel az alkalmazásban vagy az értesítésből állítható le.
- A betöltött útvonal követése internet nélkül is működik.
- Az aktív útvonal és a kiküldött jelzés állapota helyben megmarad. Helyzetelőzmény nem kerül mentésre vagy feltöltésre.
- Ha a folyamat leáll, a rendszer esetenként helyreállítja a szolgáltatást. Ha nem, a szünetelő követés az alkalmazásban folytatható.
- Egy követés legfeljebb 18 óráig marad aktív.

## Adatkezelés

**Adatforrás.** Az alkalmazás közvetlenül, HTTPS-en éri el a MÁVPlusz OTP GraphQL- és megállókereső végpontjait. A lekérdezések és az adatfeldolgozás felépítése a [hovamegy.hu](https://github.com/matepazy/hovamegy.hu) megoldását követi.

**Mi marad az eszközön?** A bérletek, a keresési előzmények és a beállítások. Nincs felhasználói fiók és nincs analitikai SDK. A hozzávetőleges helyhozzáférés opcionális, csak a térkép középre igazítására szolgál.

**Mit látnak a szolgáltatók?**

- A MÁVPlusz megkapja a kereséshez szükséges adatokat.
- A térképszolgáltatók a csempekérésekből látják a megtekintett területet és a hálózati kapcsolat adatait.
- A frissítésellenőrzés a GitHub nyilvános API-ját hívja.
- Az Offline menetrendek oldal a forrásjegyzéket a GitHubról, a csomagokat a Transitousról vagy a kiadótól tölti le. Ezek a kérések nem tartalmaznak személyes adatot.

> [!WARNING]
> A bérletnyilvántartás nem jegytárca, a rögzített adatok nem igazolják az utazási jogosultságot. Az útvonalhoz jelzett bérletérvényesség tájékoztató jellegű, különösen határ menti szakaszokon, helyi járatokon és helyjegyköteles vonatokon.

## Fejlesztés

### Követelmények

- JDK 21
- Android SDK Platform 37 (a `targetSdk` jelenleg 36)
- Android Studio vagy parancssori Android SDK-eszközök
- Google Maps SDK for Android API-kulcs az alapértelmezett térképhez

A Gradle Wrapper a repó része, külön Gradle-telepítés nem kell. Az első fordításhoz internet kell a függőségek letöltéséhez. Szerver vagy GitHub-token nem szükséges.

### A projekt beállítása

```sh
git clone https://github.com/matepazy/menetrend-go.git
cd menetrend-go
```

Android Studióban válaszd a JDK 21-et Gradle JDK-ként. Parancssori fordításnál a `JAVA_HOME` mutasson a JDK 21-re. Az SDK útvonalát az `ANDROID_HOME` környezeti változóban vagy a repó gyökerében létrehozott `local.properties` fájlban add meg.

```properties
# Linux/macOS
sdk.dir=/path/to/Android/Sdk

# Windows
# sdk.dir=C:/Users/USERNAME/AppData/Local/Android/Sdk
```

A `local.properties` gépspecifikus, ezért a Git figyelmen kívül hagyja.

### Google Maps API-kulcs

Az Alap, Műhold és Hibrid térkép a Google Maps SDK for Androidot használja. A Vasúti és Saját térkép Leaflet-alapú, és WebView-ban fut.

1. A [Google Cloud Console](https://console.cloud.google.com/google/maps-apis/credentials) projektjében kapcsold be a **Maps SDK for Android** szolgáltatást és a számlázást, majd hozz létre API-kulcsot.
2. Add meg a kulcsot a `local.properties` fájlban az SDK útvonala alatt. Mintának a `local.properties.example` használható.

   ```properties
   MAPS_API_KEY=IDE_MASOLD_A_GOOGLE_MAPS_ANDROID_API_KULCSOT
   ```

3. Korlátozd a kulcsot a **Maps SDK for Android** API-ra, valamint a `hu.matepazy.menetrendgo` csomagnévre és az aláírókulcs SHA-1 ujjlenyomatára. A debug és a release aláírás ujjlenyomata eltér, mindkettőt a `.\gradlew.bat :app:signingReport` paranccsal listázhatod. Google Play App Signing esetén a Play Console alkalmazásaláíró tanúsítványa is kell.
4. Szinkronizáld a Gradle-projektet, majd fordítsd újra és telepítsd az alkalmazást.

> [!WARNING]
> A kulcs fordításkor kerül a manifestbe. Ne másold forráskódba vagy verziókövetett fájlba.

**Tudnivalók a kulcsról**

- CI-ben a `MAPS_API_KEY` környezeti változó is használható, és elsőbbséget élvez a helyi fájllal szemben.
- Kulcs nélkül a Google térkép beállítási üzenetet mutat, a Vasúti és Saját térkép továbbra is működik.
- A Google térképhez Google Play-szolgáltatásokat tartalmazó telefon vagy emulátor kell.
- Hitelesítési hibánál ellenőrizd a szolgáltatás engedélyezését, a számlázást és a korlátozásokat a [Google útmutatója](https://developers.google.com/maps/documentation/android-sdk/get-api-key) alapján.

### Fordítás és tesztek

A szokásos ellenőrzés lefordítja a debug APK-t, futtatja a JVM-teszteket és a lintet.

```sh
# Linux/macOS
sh ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

```powershell
# Windows PowerShell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

- A fejlesztői APK az `app/build/outputs/apk/debug/app-debug.apk` útvonalon jön létre, fejlesztői kulccsal aláírva.
- Csatlakoztatott telefonra vagy emulátorra a `:app:installDebug` feladat telepíti.
- A JVM-tesztek többek között az időpontkezelést, a bérletszabályokat, az állomás- és járműkeresést, a járatadatok feldolgozását és a verzió-összehasonlítást ellenőrzik.

### Release build

A debug APK fejlesztői eszközöket és optimalizálatlan könyvtárakat is tartalmaz, terjesztéshez a release APK-t használd. Ebben az R8 eltávolítja a nem használt kódot és erőforrásokat, köztük a fel nem használt Material ikonokat.

- Az `app/proguard-rules.pro` megőrzi a frissítéskezelő reflektíven olvasott adatmodelljeit és a térkép JavaScript-hídjának metódusait.
- Kiadás előtt a release buildben is ellenőrizd a frissítéslistát, a térképes járműkiválasztást és a fotók megjelenítését.
- Hibakereséshez őrizd meg a buildhez tartozó `app/build/outputs/mapping/release/mapping.txt` fájlt.

### Járműfotók

A járműfotók ellenőrzött, szabad licencű Wikimedia Commons-fájlok, és csak megnyitáskor töltődnek le.

- A gyorsítótár legfeljebb 12 képet és 12 MiB adatot őriz, a legrégebben megtekintett képeket törli.
- Egy letöltés legfeljebb 2 MiB lehet.
- Az ismertetők, az adatforrások és a fotók szerzői és licencadatai offline is elérhetők.
- A képek URL-jeit és licenceit a `node scripts/refresh-fleet-photo-urls.mjs` parancs ellenőrzi újra a Commons API-n keresztül. A program csak a katalógusban már kiválasztott képeket kezeli, típusfotót nem választ automatikusan.

### Saját kiadás készítése

1. Hozz létre kiadási kulcsot az Android Studio **Generate Signed App Bundle or APK** eszközével vagy a JDK `keytool` parancsával.
2. Hozz létre egy `signing/` könyvtárat a repó gyökerében, és tedd bele a kulcstárat.
3. Másold a `signing.properties.example` fájlt `signing/signing.properties` néven, és add meg benne a kulcstár útvonalát, a jelszavakat és a kulcs aliasát. A `storeFile` útvonala a repó gyökeréhez képest értendő, Windows alatt is használhatsz `/` elválasztót.
4. Futtasd a kiadási feladatot.

   ```sh
   # Linux/macOS
   sh ./gradlew :app:exportReleaseApk
   ```

   ```powershell
   # Windows PowerShell
   .\gradlew.bat :app:exportReleaseApk
   ```

5. Az elkészült fájl az `artifacts/releases/menetrendgo-v<verzió>.apk` útvonalra kerül.

A `signing/` könyvtár, a kulcstárak és a fordítási kimenetek nincsenek a Gitben. Aláírási beállítások nélkül a release build aláíratlan APK-t készít, közzétételhez saját kulccsal aláírt APK kell.

**Új verzió kiadása**

1. Növeld a `versionCode` és `versionName` értékét az `app/build.gradle.kts` fájlban.
2. Készíts GitHub release-t `v1.0.1` vagy `v1.1.0-beta.1` formájú taggel. A béta kiadást jelöld előzetes kiadásként.
3. Csatold az exportált APK-t.

> [!WARNING]
> A meglévő telepítések csak azonos alkalmazásazonosítóval és aláírókulccsal frissíthetők. Ha elveszted a kulcstárat, a felhasználóknak újra kell telepíteniük az appot, ezért készíts róla biztonsági mentést.

**Fork esetén** a frissítési forrást a `VersionUpdater.kt`, a projekt hivatkozását és a térkép User-Agentjét a `NearbyScreen.kt` fájlban állítsd át a saját repódra.

## Projektfelépítés

| Útvonal | Tartalom |
| --- | --- |
| `app/src/main/java/hu/matepazy/menetrendgo/` | Compose-felület, állapotkezelés, adatkapcsolat, bérletek és frissítések |
| `app/src/main/assets/` | Leaflet-térkép, megyehatárok és a hozzájuk tartozó licencinformációk |
| `app/src/main/res/` | Android-erőforrások és ikonok |
| `app/src/test/` | JVM-egységtesztek |
| `branding/` | Vektoros logók és ikonváltozatok |
| `scripts/generate_branding.py` | SVG-k és Android-vektorok generálása közös forrásból |
| `DESIGN.md` | A felület vizuális és komponensszabályai |

Az ikonokat a repó gyökeréből a `python scripts/generate_branding.py` paranccsal lehet újragenerálni. Ehhez Python 3 kell, külső csomag nem.

## Felhasznált térképek és források

- [Google Maps SDK for Android](https://developers.google.com/maps/documentation/android-sdk) az Alap, Műhold és Hibrid térképhez.
- [Leaflet](https://leafletjs.com/), a beágyazott példány licence az `app/src/main/assets/leaflet-LICENSE.txt` fájlban.
- OpenStreetMap, Esri és OpenRailwayMap, a térképen feltüntetett forrásmegjelölésekkel. A szolgáltatók használati feltételei a saját példányokra is vonatkoznak.
- Megyehatárok, az eredetük és felhasználási feltételeik a [hungary-counties-LICENSE.md](app/src/main/assets/hungary-counties-LICENSE.md) fájlban.
- [Transitous](https://transitous.org/sources/), az offline menetrendek forrásjegyzéke és ellenőrzött GTFS-másolatai. Az egyes menetrendek licencét a kiadójuk adja meg, az alkalmazás minden csomagnál feltünteti.

## Hibajelentés

Hibát a [GitHub Issues](https://github.com/matepazy/menetrend-go/issues) oldalon jelezhetsz. Írd meg az app és az Android verzióját, és hogy milyen lépésekkel jön elő a hiba. Ha egy menetrend tér el, add meg a keresés dátumát és a járatot is.

> [!WARNING]
> Az issue-k nyilvánosak. Aláírókulcsot, jelszót vagy személyes bérletadatot ne csatolj.
