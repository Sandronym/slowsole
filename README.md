<img src="assets/icon.svg" width="64" height="64" alt="SlowSole">

# SlowSole

Akkuschonender, Bluetooth-gesteuerter Geschwindigkeits- und Radar-Warner für Android (optimiert für das **Samsung Galaxy S24**).

## Kernfunktionen

- **Auto-Start & Stopp per Bluetooth:** Auswahl des Fahrzeugs per Bluetooth-Name, automatischer Start/Stopp des akkuschonenden `LocationService` (inkl. Stillstands-Drosselung).
- **Zweistufige Warn-Logik:**
  - **Stufe 1:** Allgemeine Geschwindigkeitsüberschreitung (> 10 % Standard) → sehr unauffälliger Hinweis.
  - **Stufe 2:** Radar-Zone (≤ 500 m voraus in Fahrtrichtung **und** > 5 % über Limit) → deutlicher Alarm.
- **Warn-Kanäle & Audio:** Blinkendes Overlay (im Normalbetrieb komplett unsichtbar), Vibration, **12 deutlich unterschiedliche Warntöne & deutsche Sprachansagen**, wahlweise über **Autoradio (Bluetooth)** oder **Handy-Lautsprecher**.
- **OpenStreetMap + 24h-Mobile-Blitzer:** Live-Abruf von Tempolimits (`maxspeed`) und festen Blitzern in **15×15-km-Kacheln** mit lokalem Room-Cache; feste Blitzer werden an OpenStreetMap gemeldet, mobile Blitzer laufen nach 24 Stunden automatisch ab.
- **Zweistufiges „Hey Radar …“:** Sparsamer lokaler Offline-Standby (Vosk) → Kommando-Aufnahme → GPS-Spur-Rückrechnung („vor 100 m“) → TTS-Bestätigung.
- **Demo-Teststrecke ohne Auto:** Interaktive virtuelle Fahrt mit Geschwindigkeitsregler, Autopilot, echten Overlay-/Sound-Tests und Live-Radar-Meldung.

## Build & Tests

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Die installierbare Debug-APK liegt danach unter `app/build/outputs/apk/debug/app-debug.apk`.
