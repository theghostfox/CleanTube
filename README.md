# CleanTube (Android)

Nativer YouTube-Client für Android (Kotlin, Jetpack Compose, Media3/ExoPlayer, `NewPipeExtractor`). Funktioniert komplett anonym oder mit optionalem YouTube-Login.

## Funktionen

**Startseite**
- „Weiterschauen“ ab der letzten Stelle
- Wunsch-Kanäle ganz oben: ungesehene Videos, neueste zuerst oder Kanäle abwechselnd
- Kompakte Listen (abschaltbar), alle Aktionen im ⋮-Menü oder per langem Druck
- Obergrenze gegen endloses Scrollen

**Bibliothek** – liegt nur auf dem Gerät
- Verlauf mit Suche, „Später ansehen“ und Playlists

**Suche & Kanäle**
- Suchvorschläge, Suchverlauf, Nachladen beim Scrollen
- Kanalseiten mit Videos und Livestreams
- Abos ohne Konto

**Player**
- Kapitel in der Zeitleiste und als Liste
- Warteschlange, Autoplay (standardmäßig aus)
- Nur-Audio-Modus, Sleep-Timer, Hintergrundwiedergabe, Bild-in-Bild
- Original-Tonspur erzwingen (gegen KI-Synchro), Standard-Auflösung bis 4K
- Restzeit und End-Uhrzeit passend zum Tempo
- SponsorBlock mit farbigen Abschnitten und „Zurück“
- Kommentare im Querformat neben dem Video

**Ruhe & Kontrolle**
- Keine Shorts, keine Werbung; Kanäle und Titelwörter ausblenden
- Dislike-Zahlen (Return YouTube Dislike)
- Exaktes Upload-Datum statt „vor 3 Wochen“
- Transkript mit einem Tipp als Markdown in die Zwischenablage
- Backup im selben `yt-aio-backup-*.json`-Format wie das Desktop-Userscript, zusätzlich mit der Bibliothek

## Bauen

Jeder Push auf `main` führt die Tests aus, baut die APK und veröffentlicht sie als Release `v<versionName>` (aus `app/build.gradle.kts`).

Lokal (JDK 17, Android SDK 35, Gradle 8.11):

```bash
gradle testDebugUnitTest assembleDebug
```

## Signierung

Android installiert ein Update nur dann über die vorhandene App, wenn beide mit demselben Schlüssel signiert sind. Dafür braucht das Repository einmalig einen festen Schlüssel in **Settings → Secrets and variables → Actions**:

| Secret | Inhalt |
| --- | --- |
| `KEYSTORE_BASE64` | Keystore-Datei, Base64-kodiert |
| `KEYSTORE_PASSWORD` | Passwort des Keystores |
| `KEY_ALIAS` | Name des Schlüssels |
| `KEY_PASSWORD` | Passwort des Schlüssels |

Die Namen mit `ANDROID_` davor funktionieren ebenfalls. Fehlen die Secrets, entsteht trotzdem eine APK, aber jedes Mal mit einem neuen Wegwerf-Schlüssel; Workflow und Release weisen darauf hin.

Umstieg auf den festen Schlüssel:

1. In der installierten App ein Backup exportieren.
2. Secrets hinterlegen und den Workflow neu starten (**Actions → Build CleanTube APK → Run workflow**).
3. Alte App deinstallieren, neue APK installieren, Backup importieren.

Danach lassen sich neue Versionen einfach darüber installieren. Den Keystore gut aufbewahren: Geht er verloren, ist wieder eine Neuinstallation nötig.
