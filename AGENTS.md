# SlowSole – Projekt-Anweisungen (`AGENTS.md`)

Diese Datei gilt **ausschließlich für dieses Projekt** (SlowSole). Sie hält alle Produkt-Entscheidungen, Architektur-Leitplanken und Qualitätsregeln fest, damit die App konsistent, akkuschonend und praxistauglich für das **Samsung Galaxy S24** entwickelt wird.

---

## 1. Zusammenarbeit & Kommunikation

- **Sprache:** Verständliches Deutsch ohne unnötiges Fachchinesisch. Wenn technische Begriffe nötig sind (z. B. *Foreground Service*, *Overpass API*, *Wake-Word*), kurz und klar erklären.
- **Eigenständigkeit:** Technische Details (Klassenstruktur, Bibliotheken, Fehlerbehandlung, UI-Feinschliff) selbstständig und sauber lösen. Bei spürbaren Produktänderungen vorher kurz rückfragen.
- **Praxis-Fokus Samsung S24 (One UI):** Android-14/15/16-Berechtigungen, Hintergrund-Startregeln und Samsungs Energiespar-Mechaniken („Tiefer Standby“) immer aktiv mitdenken und im Setup verständlich führen.
- **Immer testbar ohne Auto:** Der eingebaute **Demo-/Simulationsmodus (Teststrecke)** bleibt jederzeit funktionsfähig und bildet jede Kernfunktion (Warnstufen, Overlay, Töne, Radar-Hinzufügen per Sprache) realistisch ab.

---

## 2. Verbindliche Produkt-Spezifikation

### Zielgerät, App & Oberfläche
- **App-Name:** **SlowSole** (`com.slowsole.app`).
- **Zielgerät:** Samsung Galaxy S24 (Android 14+, One UI), Nutzung direkt am Handy-Display (kein Android Auto).
- **Theme:** **Dark Mode als Standard**, **Light Mode** umschaltbar.
- **Vollständige Benutzeroberfläche:**
  - Einrichtungs-Checkliste für alle Berechtigungen + Direktlink zu Samsungs Akku-Optimierungs-Einstellungen.
  - Auswahl eines oder mehrerer gekoppelter Fahrzeuge anhand des **Bluetooth-Namens** (keine manuelle MAC-Eingabe; MAC-Adresse wird intern für eindeutiges Matching mitgespeichert).
  - Einstellungsscreen für Schwellwerte, Warnkanäle, Sound-Auswahl inkl. Probehören, Audio-Ausgang, Spracheingabe und OSM-Cache.
  - Interaktiver **Demo-/Teststrecken-Screen** zum Testen ohne Auto.

### Automatischer Start & Stopp per Bluetooth
- `BluetoothReceiver` reagiert auf `BluetoothDevice.ACTION_ACL_CONNECTED` und `BluetoothDevice.ACTION_ACL_DISCONNECTED`.
- Kurzer Abgleich gegen die ausgewählten Auto-Bluetooth-Geräte (Name + gespeicherte Adresse).
- Startet bei Verbindung den `LocationService` (`foregroundServiceType="location"`) mit dauerhafter, minimaler Status-Benachrichtigung und beendet ihn beim Trennen sauber und vollständig.

### Zweistufige Warn-Logik
Alle Standardwerte sind in den Einstellungen anpassbar:
1. **Stufe 1 – Allgemeine Geschwindigkeitsüberschreitung (kein Radar in Warnzone):**
   - Auslösung ab **> 10 % über dem aktuellen Tempolimit**.
   - **Sehr unauffällige Tonwarnung** + aktivierte Warnkanäle.
2. **Stufe 2 – Radar-Warnung:**
   - Auslösung, sobald man sich **innerhalb von 500 m** einem vorausliegenden Radar (in Fahrtrichtung) nähert **UND > 5 % über dem Tempolimit** liegt.
   - Wer innerhalb von ≤ 5 % am Limit bleibt, wird nicht unnötig alarmiert.
   - **Deutlicher Signalton / Alarm** + aktivierte Warnkanäle.

### Warn-Kanäle, Töne & Audio-Routing
- **Frei wählbare Warn-Optionen (einzeln an-/abschaltbar):**
  - Blinkendes Warn-Overlay (Schild/Banner über anderen Apps)
  - Vibration
  - Ton / Sprachansage
- **Overlay-Verhalten:** Im Normalbetrieb **komplett unsichtbar**; poppt **nur bei aktiver Warnung** (Stufe 1 oder Stufe 2) über anderen Apps auf und verschwindet danach automatisch wieder.
- **Mindestens 10 deutlich unterschiedliche Warntöne / Sprachansagen** (12 integrierte Optionen von sehr dezent bis sehr dringlich inkl. deutscher TTS-Sprachansagen), jeweils getrennt für Stufe 1 und Stufe 2 auswählbar und direkt probehörbar.
- **Audio-Ausgang (umschaltbar):**
  - **Autoradio (normales Bluetooth-Audio / Medien- & Navi-Kanal)**
  - **Handy-Lautsprecher** (auch bei bestehender Bluetooth-Verbindung explizit über den internen Lautsprecher routbar, Android 12+ `AudioDeviceInfo.TYPE_BUILTIN_SPEAKER`).

### Offene Datenquellen & Radar-Datenbank (ohne eigenen Server)
- **OpenStreetMap (Overpass API) + lokaler Cache:**
  - Automatischer Live-Abruf von Tempolimits (`maxspeed`) und stationären Blitzern (`highway=speed_camera`, `type=enforcement`) in **ca. 15×15-km-Kacheln** rund um die Position.
  - Lokale Speicherung in Room (SQLite) inkl. Nachbarkachel-Vorladen, sodass Tunnel und Funklöcher zuverlässig überbrückt werden.
- **Feste Blitzer melden:** Sofort lokal aktiv + Übermittlung an **OpenStreetMap** (OSM Note / Beitrag, inkl. Statusanzeige & Offline-Warteschlange bei fehlendem Netz).
- **Mobile Blitzer (24h-Variante):**
  - Werden lokal auf dem S24 in Room mit `expiresAt = createdAt + 24h` gespeichert und nach 24 Stunden automatisch entfernt/deaktiviert.
  - Saubere Repository-Schnittstelle (`MobileRadarSyncGateway`) vorsehen, damit später bei Bedarf ein eigenes Community-Backend angebunden werden kann.

### Zweistufige Spracheingabe („Hey Radar …“)
- **Aktiv nur während der Fahrt (bei Auto-Bluetooth-Verbindung) oder im Demo-Modus** – außerhalb des Autos 100 % aus (0 % Akkuverbrauch).
- **Stufe 1 (Sparsamer Standby):** Leichtgewichtige lokale Offline-Keyword-Erkennung (Vosk mit eingeschränktem Vokabular auf „Hey Radar“ / „Hey Rada“), die ohne Cloud-Traffic lokal auf das Aktivierungswort wartet.
- **Stufe 2 (Kommando-Aufnahme):** Nach erkanntem „Hey Radar“ ertönt ein kurzer Bestätigungston und die App hört für wenige Sekunden den eigentlichen Satz ab, z. B.:
  > *„Hey Radar, mobiler Blitzer vor 100 Metern, ich bin gerade daran vorbeigefahren, für 100 km/h“*
- **Natürlicher deutscher Command-Parser:**
  - Erkennt Typ (*mobil/Anhänger/Stativ* → 24h mobil; *fest/stationär/Ampel* → fest + OSM; ohne Angabe → konfigurierbarer Standard: mobil 24h).
  - Erkennt Distanz & Richtung (*„vor 100 m“ / „gerade vorbeigefahren“* → 100 m zurück entlang der aufgezeichneten GPS-Spur; *„in 100 m“ / „voraus“* → 100 m voraus in Fahrtrichtung; *„hier“* → aktuelle Position).
  - Erkennt Tempolimit (*„für 100 km/h“ / „Tempo 100“ / „100“*; Fallback: aktuelles OSM-Tempolimit).
  - Akustische Bestätigung per TTS nach dem Speichern.
- **Zusätzlicher Komfort/Fallback:** Im Demo-Modus und in der App auch per Tipp-Button oder Texteingabe testbar.

### Demo- & Simulationsmodus (virtuelle Teststrecke)
- Funktioniert komplett ohne Auto und ohne reale Bewegung.
- Simuliert eine realistische Fahrt entlang einer mehrstufigen Teststrecke mit wechselnden Tempolimits (z. B. 50 / 70 / 100 / 80 / 50 km/h) sowie festen und mobilen Radarsystemen.
- Steuerung für Geschwindigkeit (Slider + automatische Fahrt mit realistischen Phasen), Start/Pause/Reset, Live-Auslösung von Stufe-1- und Stufe-2-Warnungen (inkl. echtem Overlay, Vibration und Ton) sowie Hinzufügen eines neuen (bisher nicht eingetragenen) Radars per Sprache oder Test-Befehl – mit direkter Überprüfung auf dem weiteren Streckenverlauf.

---

## 3. Technische Architektur & Akkuschonung

- **Sprache & Frameworks:** Kotlin, Jetpack Compose, Material 3, Coroutines/Flow, Room, DataStore (Einstellungen), `FusedLocationProviderClient`, OkHttp für Overpass & OSM API, Vosk für Offline-Wake-Word.
- **Schichtentrennung:**
  - `data/` – OSM Overpass Client, 15×15-km-Kachel-Cache (Room), Radar-Repository (OSM + lokal + 24h-Ablauf), Settings (DataStore), OSM-Melde-Client.
  - `domain/` – Warn-Engine (10-%-/5-%-/500-m-Logik, Richtungsprüfung, Hysterese/Cooldown gegen Dauer-Spam), GPS-Spurpuffer (Breadcrumb-Track für „vor X Metern“), deutscher Sprachbefehl-Parser, Geo-Berechnungen.
  - `service/` – `BluetoothReceiver`, `LocationService` (Foreground Service), dynamische GPS-Intervallsteuerung.
  - `audio/` – 12 integrierte Warnsounds (synthetisierte PCM-Signale + deutsche TTS-Ansagen), Audio-Routing (Bluetooth vs. interner Lautsprecher), Vibrationsmuster.
  - `voice/` – Zweistufige „Hey Radar“-Pipeline (Standby-Wake-Word + Kommando-Erkennung + TTS-Quittung).
  - `overlay/` – `WindowManager`-Warn-Overlay (unsichtbar im Normalbetrieb, blinkendes Schild/Banner bei Warnung).
  - `simulation/` – Teststrecken-Simulator (speist dieselbe Domain-/Warn-/Overlay-/Audio-Pipeline wie echtes GPS).
  - `ui/` – Compose-Screens (Dashboard, Demo-Teststrecke, Radar-Liste & Meldungen, Bluetooth-/Geräteauswahl, Einstellungen, Berechtigungs-Assistent).
- **Akkuschonungs-Regeln (verbindlich):**
  - GPS-Update-Intervall während der Fahrt: **1.000–2.000 ms** (`Priority.PRIORITY_HIGH_ACCURACY` nur bei Bewegung).
  - **Dynamische Drosselung im Stillstand:** Bei Geschwindigkeit < 3 km/h über > 15 s Wechsel auf sparsameres Intervall (`PRIORITY_BALANCED_POWER_ACCURACY`, ca. 5.000–8.000 ms), sofortiges Hochschalten bei erneuter Bewegung.
  - **Keine dauerhaften WakeLocks** im `BluetoothReceiver` – kurzer Abgleich, Service-Intent absetzen, sofort beenden.
  - **Garantiertes Aufräumen beim Trennen:** `removeLocationUpdates`, Overlay schließen, Wake-Word/Mikrofon sofort stoppen, Audio-Ressourcen freigeben, `stopForeground` & `stopSelf`.

---

## 4. Qualitätssicherung & Build-Pflicht

Vor Abschluss jedes Entwicklungs-Meilensteins müssen folgende Prüfungen erfolgreich durchlaufen:
1. `./gradlew testDebugUnitTest` – verpflichtende Unit-Tests für:
   - Warn-Engine (allgemein > 10 %, Radar ≤ 500 m & > 5 %, kein Alarm bei ≤ 5 % in Radarzone, Richtungsfilter)
   - GPS-Spur-Rückrechnung („vor 100 m“ auf gekrümmter Strecke)
   - Deutscher Sprachbefehl-Parser (inkl. natürlicher Sätze wie *„hey rada mobiler Blitzer vor 100 m ich bin gerade daran vorbeigefahren für 100 kmh“*)
   - 24h-Ablauf mobiler Blitzer
   - 15×15-km-Kachel-Berechnung & Cache-Logik
   - Bluetooth-Matching (Name/Adresse)
2. `./gradlew assembleDebug` – baut eine saubere, direkt auf dem Samsung S24 installierbare Debug-APK.
