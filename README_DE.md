# VMAX Live (Android Studio-Projekt)

Zeichnet Fahrstufe, Geschwindigkeit, Leistung, Temperatur und Akkustand des VMAX VX2 Pro per
Bluetooth LE live als Kurven auf und schreibt sie als CSV nach `Downloads/VMax VX2 Pro/`.
Ab Android 12 (minSdk 31).

Programmiert mit Hilfe von Claude Sonnet 5.5

<img width="200" height="385" alt="VMAX Live Screenshot200" src="https://github.com/user-attachments/assets/a7f31a93-6de5-4098-8af5-7fa538aea281" />
<img width="200" height="385" alt="VMAX Live Screenshot200-2" src="https://github.com/user-attachments/assets/9c56e888-6f4f-4256-9d34-6623bcd40a01" />
<img width="200" height="385" alt="VMAX Live Screenshot200-3" src="https://github.com/user-attachments/assets/815e30c2-d2f6-43e5-beed-35c6d0361d3d" />

## Kompatibilität:
* Getestet auf meinem **VMAX VX2 Pro**, ich gehe davon aus, dass die App mit allen VX Varianten läuft, die den Zydtech/Hobbywing Controller haben.
* beim VX2 Extreme / VX4 (LT / ST / GT) bin ich mir nicht sicher, ob diese Version läuft.
* Die App läuft wahrscheinlich **nicht** auf neueren Modellen wie z.B. dem New VX2 HUB, New VX2 Gear, da diese einen V-Core Controller haben.
> **Hinweis:**Vor dem 1. Verbinden unten **Konfiguration** beachten

## Installation der APK auf dem Smartphone (ab Android 12)
1. Öffne die **Releases**-Seite dieses Repositories auf deinem Smartphone und lade die `.apk`-Datei herunter.
2. Tippe auf die heruntergeladene Datei in der Download-Benachrichtigung des Browsers oder in der App **Eigene Dateien / Downloads**.
3. Falls Android nachfragt, tippe auf **Einstellungen**, aktiviere **Aus dieser Quelle zulassen** für den Browser bzw. Dateimanager, gehe zurück und tippe auf **Installieren**.
4. Starte **VMAX Live** über die App-Übersicht und erlaube beim ersten Antippen von **Starten** die Berechtigung für Bluetooth / Geräte in der Nähe.

## Konfiguration
**Datenordner**\
Beim ersten Start zeigt die Live-Ansicht einen Hinweis mit "Ordner waehlen" (auch unter "Einstellungen"). Waehle dort
z. B. `Download/VMax VX2 Pro` (ggf. ueber "Neuen Ordner erstellen").
CSV, Rohdaten und `config.ini` liegen dann in diesem Ordner, und der Zugriff bleibt auch
nach Neuinstallation oder Wechsel des Signaturschluessels (Debug -> signiert) erhalten.

**Beim Ersten Start muss die Controlleradresse des e-Scooters eingestellt werden:**
1. Schalte den e-Scooter ein, öffne die original **VMAX connect** App und klicke ggf auf "ReScan". Es erscheint eine Kennung, beginnend mit z.B. "HW..." und darunter eine 12-stellige Adresse.
2. Notiere die beiden Zeilen, schliesse die VMAX App und öffne die VMAXLive App. 
3. Gehe zu den Einstellungen und trage bei "Bluetooth Name" die Kennung ein und bei "Bluetooth Adresse" die 12-Stellige Adresse.
4. Demo Modus ausschalten

## Sprache / Language
Die App ist zweisprachig (Englisch = Standard, Deutsch): 
Die Sprache waehlst du unter "Einstellungen" (Buttons System / Deutsch / English; wirkt sofort)

## Bedienung
* Die App startet **offline** (keine Bluetooth-Verbindung, keine Berechtigungsabfrage).
  Beim Start werden nur `config.ini` und die zuletzt aufgezeichnete CSV (falls vorhanden) geladen und angezeigt.
* **Starten** fragt bei Bedarf die Bluetooth-Berechtigung ab, liest `config.ini` neu ein, setzt die Anzeige auf 0
  und sucht den Scooter. **Beenden** schaltet Bluetooth wieder ab (offline).
* **Pause / Weiter**: haelt die Aufzeichnung an (keine neuen Punkte in Grafik und CSV, Bluetooth bleibt verbunden).
  Nach "Weiter" geht es in derselben CSV und Grafik weiter; die Pausenzeit zaehlt in der Zeitachse (ETIME) nicht mit,
  TIME (Uhrzeit) zeigt die Luecke. Bricht die Verbindung waehrend der Pause ab, bleibt die Pause bestehen, und "Weiter"
  verbindet bei Bedarf neu und setzt fort.
* **Verbindungsabbruch waehrend der Aufzeichnung** (z. B. Scooter aus, Funkstoerung): die App sucht den Scooter weiter
  und setzt nach dem Wiederverbinden automatisch in derselben Grafik und CSV fort (wie bei "Pause" zaehlt die Zeit ohne
  Verbindung nicht in der Zeitachse; TIME zeigt die Luecke). Das gilt, bis "Beenden" gedrueckt wird. Eine neue CSV und
  die Grafik bei 0 gibt es nur nach "Beenden" und erneutem "Starten".
* Ausschnitt-Balken unter den Kurven: Griffe ziehen = Grenzen links/rechts, Balken ziehen = gezoomten Ausschnitt entlang der Zeitachse verschieben.
* Reiter "Datei": beliebige gespeicherte Mess-CSV ansehen. Reiter "Einstellungen": Werte bearbeiten.

## Testen ohne Scooter
"Demo Modus" in "Einstellungen": simulierte Werte, nach "Starten".

## CSV (`Downloads/VMax VX2 Pro/VMAX_VX2_Pro_<Datum>_<Zeit>.csv`)
UTF-8 mit BOM, Spalten in dieser Reihenfolge: `TIME` (hh:mm:ss) ; `ETIME` (mm:ss,d = mit Zehntelsekunde) ; `SPEED` ;
`POWER` ; `GEAR` ; `TEMP` ; `BATT`. Eine Zeile alle 500 ms (einstellbar). Das Format richtet sich nach der App-Sprache (beim Start der Aufzeichnung):
* Deutsch:  Spaltentrenner `;`  Dezimaltrenner `,`  ETIME `01:23,5`
* Englisch: Spaltentrenner `,`  Dezimaltrenner `.`  ETIME `01:23.5`
Beim Einlesen (Dateiansicht, letzte Aufzeichnung) werden beide Formate automatisch erkannt.

## Build
1. Ordner in Android Studio oeffnen (File > Open), Gradle-Sync abwarten (Internet noetig).
2. Handy: USB Debugging einschalten in den Entwickleroptionen, falls ausgegraut, bei "Sicherheit und Datenschutz" "Automatische Sperre" ausschalten
3. Texte in `app/src/main/res/values/strings.xml` (EN) und `values-de/strings.xml` (DE).\
Weitere Sprache: neuen Ordner `values-xx` mit uebersetzter `strings.xml` anlegen und `res/xml/locales_config.xml` ergaenzen.
4. Handy per USB anschliessen und "Run", oder Build > Build APK(s) (`app/build/outputs/apk/debug/`).

## Protokoll / Parser (`ScooterProtocol.kt`)
Entschluesselt aus dem Bluetooth log und der Analyse github.com/Ennar1991/ZydDash: Verbinden, MTU 251, Notifications auf `0000f1f2`/`0000f2f2`, 5x `A5 FF 00 00 00 00 00 5A`
auf `0000f1f1`, danach alle ~0,5 s `A5 02 FD 5A` (`poll_hex` in config.ini). Der Scooter sendet ~alle 120 ms
25-Byte-Pakete (`AB ..`, CRC16-MODBUS). Gelesen werden Fahrstufe, Akku %, Geschwindigkeit, Spannung x Strom (= Leistung)
und Temperatur. Es werden keine Konfigurationsbefehle gesendet. Details siehe Kommentar in der Datei.
Offen: Bedeutung von Paket 2 und von Byte 15/22; die Fahrstufe wurde nur mit den Rohwerten 0 und 2 beobachtet.

## Lizenz
Dieses Projekt steht unter der [MIT-Lizenz](LICENSE).\
Verwendete Drittanbieter-Bibliotheken (AndroidX, Jetpack Compose, Kotlin Coroutines) stehen unter der [Apache 2.0 License](THIRD-PARTY-LICENSES.md).

## Haftungsausschluss (Disclaimer)
- **Inoffizielles Projekt:** Dies ist ein unabhängiges, privates Hobbyprojekt und steht in keiner Verbindung zur VMAX Mobility GmbH oder deren Tochtergesellschaften und wird von diesen weder unterstützt noch autorisiert. „VMAX“ und „VX2 Pro“ sind Marken der jeweiligen Rechteinhaber.
- **Nutzung auf eigene Gefahr:** Die Software wird „wie besehen“ und ohne jegliche Gewährleistung bereitgestellt. Der Autor übernimmt keine Haftung für Schäden an Hard- oder Software sowie für Datenverluste, die aus der Nutzung dieser App entstehen.
- **Verkehrssicherheit:** Bediene oder betrachte dein Smartphone nicht während der Fahrt. Beachte stets die geltenden Verkehrsregeln und richte deine volle Aufmerksamkeit auf den Straßenverkehr.
