# Emma programmiert APPs — Tetris

Der vollständige Quellcode der Tetris-App aus dem Buch
**„Emma lernt APP programmieren — Schritt für Schritt zum eigenen Tetris"**
von Martin Hintermayr.

*The complete source code of the Tetris app from the book
"Emma lernt APP programmieren" by Martin Hintermayr.*

---

## Über die App / About the app

Ein vollständiges, klassisches Tetris in reinem **Kotlin**, komplett selbst auf einen
`Canvas` gezeichnet — ohne Spiel-Engine und ohne XML-Layout:

- Spielfeld 10 × 20, sieben Tetrominos in den Standardfarben
- Drehung nach dem Super-Rotation-System (SRS) inklusive Wall-Kicks
- 7-Bag-Zufallsgenerator, Hold-/Next-Vorschau, Ghost-Piece
- pro Level steigende Fallgeschwindigkeit, klassisches Punktesystem
- Touch-Steuerung (Tippen, Ziehen, Wischen), Pause, dauerhafter Highscore
- selbst synthetisierter, abschaltbarer Sound (ohne Audiodateien)

## Projektstruktur / Project layout

| Datei | Inhalt |
|-------|--------|
| `app/src/main/java/com/mammut/tetris/MainActivity.kt` | Einstiegspunkt (Activity) |
| `app/src/main/java/com/mammut/tetris/TetrisView.kt`   | das gesamte Spiel |
| `app/src/main/java/com/mammut/tetris/Sfx.kt`          | Sound-Synthese |

Der Code ist ausführlich kommentiert und folgt Kapitel für Kapitel dem Buch.

## Bauen / Build

```bash
./gradlew :app:assembleDebug
```

In Android Studio: Projekt öffnen und auf **Run ▶** klicken (Emulator oder Gerät mit
Android 11 / API 30 oder neuer).

## Lizenz / License

© 2026 Martin Hintermayr. Der Quellcode darf zum Lernen frei verwendet werden.
