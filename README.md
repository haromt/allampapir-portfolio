# Magyar Állampapír Portfóliókövető (Java Vastagkliens)

Ez egy teljes, futtatható Java 17+ asztali alkalmazás (Swing + FlatLaf + SQLite + Jsoup) magyar állampapírok követésére.

## Képernyőképek

A képek az alkalmazás demóadataival készültek.

### Portfólió összegzés
![Portfólió összegzés](screenshots/overview.png)

### Portfólió összetétele
![Portfólió összetétele](screenshots/composition.png)

### Kamat- és lejárati naptár
![Kamat- és lejárati naptár](screenshots/calendar.png)

### Vásárolható állampapírok
![Vásárolható állampapírok](screenshots/offers.png)

## Mit tartalmaz?
- **SQLite adatbázis (`portfolio.db`):** Automatikusan létrejön az első indításkor; az adatbázis elérési útja teszteléskor külön is megadható.
- **Első indítás:** Ha az alapértelmezett `portfolio.db` még nem létezik, a program valós sorozatokat (FixMÁP 2029/Q2, BMÁP 2032/R1, PMÁP 2036/I1 és EMÁP 2029/U_EUR) és kamatperiódusokat tartalmazó demo állományt hoz létre, állandó demo figyelmeztetést jelenít meg, és induláskor megmutatja a saját portfólió importálásának lépéseit. A korábbi demo-adatbázisok egyszer frissülnek ezekre a sorozatokra.
- **Kamatszámító motor (`BondCalculator`):** `ACT/365` / `ACT/ACT` alapú felhalmozott kamat, bruttó érték és visszaváltási díjjal csökkentett nettó kivehető érték számítása `BigDecimal` pontossággal. Az ÁKK aktuális BMÁP/PMÁP periódusadatait használja; a további támogatott sorozatoknál a kamatfizetési gyakoriságot és a lejáratot veszi alapul.
- **ÁKK-adatletöltő (`AllampapirPriceFetcher`):** `HttpClient`-tel tölti le a sorozat- és kamatperiódus-adatokat. Ez nem szolgáltat tényleges napi piaci árfolyamot.
- **Asztali felület (`MainFrame`):** Modern FlatLaf megjelenés, KPI kártyák, portfólió- és tranzakciós táblázatok, új sorozat és új tranzakció felvétele. Az összegzés értékpapír-táblázata külön HUF- és EUR-fülön, ezres tagolással és devizajelöléssel jelenik meg. A „Portfólió összetétele” nézet donut diagramon és kategóriánkénti listában mutatja az értékpapírok és a szabad HUF/EUR pénzegyenleg arányát; a diagram szelete fölé víve az egeret megjelenik a kategória, az arány és az érték. Az EUR tételek MNB árfolyammal kerülnek HUF-ra váltásra. A „Kamat- és lejárati naptár” három évre, évenként külön fülön mutatja a havi kuponokat, lejáró tőkét és az újrabefektetéssel számolt HUF/EUR egyenleget. Az „Újrabefektetési terv” a következő három év lejáró tőkéjéből választható összeget rövid, fix és változó részekre osztja; a rövid és fix részt 0–100% között csúszkával lehet állítani, a másik rész automatikusan csökken, ha a két arány együtt meghaladná a 100%-ot, a változó rész pedig automatikusan a fennmaradó összeg. Mindegyik rész kamata megadható, az eredmény pedig a portfólió aktuális súlyozott átlagkamatával hasonlítható össze. A WebKincstár táblázatából bemásolt, dátumozott sorozatonkénti értékelési árfolyam importálható; csak az értékelés napjával egyező árfolyamot használja piaci értékként, máskülönben a sor becslésként jelenik meg a legutóbbi import dátumával.
- **Visszaváltási csere kalkulátor:** A tartott kamatfizető állampapír megtartását hasonlítja össze a visszaváltással és egy azonos devizájú célpapír megvásárlásával. Megmutatja a becsült visszaváltási költséget, a megvásárolható névértéket, a kamatkülönbség megtérülési pontját, az időtáv végi értékkülönbséget és a devizán belüli mai súlyozott átlagkamat változását. A díj alapértelmezését a portfólióértékből becsüli, és kézzel módosítható. A hiányzó jövőbeli kamatokat megadható, állandónak feltételezett kamattal becsüli; a kuponokat és lejáró tőkét nem fekteti újra, és jövőbeli árfolyamváltozást nem modellez.
- **CSV-tranzakcióimport:** A hibás sorokat és ismeretlen típusokat sorszámmal jelzi; ugyanazon fájl ismételt importja nem veszi fel újra az azonos tranzakciókat.
- **Jelenlegi állomány importja:** Az „Adatbázis...” menüben található „Állomány CSV-sablon mentése...” `ISIN;Névérték` sablont készít, a „Jelenlegi állomány importálása...” pedig teljes pillanatképként kezeli a fájlt: az abban nem szereplő sorozatok aktuális állománya nullára igazodik. Korrekciós tranzakciókat rögzít az import napjára, így a korábbi vételek és teljesítményelőzmények nem állnak helyre; a szabad HUF/EUR pénzegyenleget külön kell megadni. Import előtt minden ISIN-nek szerepelnie kell az értékpapírtörzsben, és a CSV teljes állományt tartalmazzon.
- **Vásárolható állampapírok:** Külön nézet tölti le az ÁKK/allampapir.hu jelenleg forgalmazott lakossági sorozatait, és megjeleníti a típust, sorozatot, devizát, aktuális kamatot, EHM-et és futamidőt. Az 1–5-ös pontszám devizánkénti, relatív rangsor az EHM, ennek hiányában az aktuális kamat alapján; azonos hozamszint azonos pontszámot kap. A változó kamat és a visszaváltási feltételek bizonytalansága külön jelezve van; a pontszám nem személyre szabott befektetési tanács.
- **Importvédelem:** CSV-ben csak előzetesen felvett értékpapír-sorozat használható. A WebK-árfolyamimport jelzi a kihagyott nem árfolyamsorokat, a hibás árfolyamsorokat pedig mentés előtt visszautasítja.
- **Adatbázis:** Sémaverzióval, induláskori integritás-ellenőrzéssel és idegenkulcs-ellenőrzéssel működik. Az „Adatbázis...” menüből mentés készíthető, illetve visszaállításkor automatikus biztonsági másolat készül az aktív állapotról.
- **Előrejelzés:** A jelenlegi szabad pénzegyenleg, a beérkező kuponok és a lejáró tőke újrabefektetésével számol. Az újrabefektetési kamat devizánként a tartott névértékkel súlyozott, aktuális éves kamat; a becslés havi tőkésítést alkalmaz, és ezt a kamatot a teljes előrejelzési időszakban állandónak veszi. Jövőbeli tranzakciókat nem modellez. Ismeretlen kötvénykamatnál az utolsó ismert értéket használja; a MÁP+ lépcsőit csak az ÁKK-adatban elérhető, letöltött periódusokból veszi.

## Indítás
Szükséges: **Java 17+** és **Maven**.

```bash
mvn compile exec:java
```

## Önálló (futtatható) JAR építése
```bash
mvn clean package
java -jar target/allampapir-portfolio-1.0.0.jar
```
