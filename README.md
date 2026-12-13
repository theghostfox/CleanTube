# CleanTube (Android)

Nativer YouTube-Client für Android (Kotlin, Jetpack Compose, Media3/ExoPlayer, `NewPipeExtractor`) mit optionalem YouTube-Cookie/InnerTube-Login und allen Features aus **YouTube All-in-One Clean & Tweaks v2.2.1**.

## Enthaltene Features

- **Optionaler YouTube-Login:** Funktioniert komplett anonym oder per WebView-Login (`SAPISIDHASH` InnerTube) für personalisierte Startseite & Abo-Box.
- **Wunsch-Kanäle (Infusion):** Ungeschaute Videos deiner Lieblingskanäle ganz oben, Neueste-zuerst oder Round-Robin, Auto-Markieren nach X Sekunden, „✓ Geschaut“ + „↩ Rückgängig“, „+ Startseite“-Button auf Videoseiten.
- **Shorts & Ablenkung raus:** Keine Shorts, keine Ads, kein Shopping/Merch, kein „+ Erstellen“, keine Sprachsuche; eingehende `/shorts/`-Links konfigurierbar (Startseite oder normaler Player).
- **Startseiten-Limit:** Stoppt Infinite Scroll nach der eingestellten Video-Anzahl.
- **Player-Tweaks:** Original-Audiospur erzwingen (Anti KI-Synchro), Standard-Auflösung (4K/1440p/1080p/720p), echte Restzeit & End-Uhrzeit inkl. Playback-Speed, Hintergrundwiedergabe (`MediaSessionService`) & Picture-in-Picture (PiP).
- **SponsorBlock-Lite:** Farbige Segment-Balken in der Seekbar, Auto-Skip für alle 7 Kategorien + „Zurück“-Snackbar.
- **Return YouTube Dislike:** Zeigt die extrapolierte Dislike-Zahl am Dislike-Button.
- **Exaktes Upload-Datum:** Überall `TT.MM.JJJJ` statt relativer Angaben.
- **1-Klick-Transkript für KI:** Sauber formatiertes Markdown mit optionalen `[MM:SS]`-Zeitstempeln direkt in die Zwischenablage.
- **Kommentare rechts im Querformat:** Scrollbare Seitenleiste neben dem Video.
- **Lokale Blacklist:** Kanäle & Titel-Schlagwörter ausblenden + Schnell-Block-Button auf Karten.
- **1:1 Backup-Kompatibilität:** Export & Import im identischen `yt-aio-backup-*.json`-Format wie das Desktop-Userscript.

## GitHub-Veröffentlichung & automatischer APK-Release

```bash
cd CleanTube
git init -b main
git add .
git commit -m "Initial release: CleanTube v1.0.0"

gh repo create CleanTube --private --source=. --remote=origin --push

git tag v1.0.0
git push origin v1.0.0

gh run watch
gh release download v1.0.0 --pattern "*.apk"
```

Optional für konsistente App-Updates über Releases hinweg: Hinterlege in den Repository-Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` und `KEY_PASSWORD`. Ohne Secrets generiert GitHub Actions automatisch einen Signier-Key für den Build.
