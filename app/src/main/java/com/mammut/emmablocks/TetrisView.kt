package com.mammut.emmablocks

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.random.Random

/**
 * Ein vollständiges, klassisches Tetris, gerendert auf einem eigenen Canvas.
 *
 * **Überblick.** Diese eine Klasse enthält das gesamte Spiel: den Spielzustand, die
 * Spielregeln, die Eingabe und das Zeichnen. Sie erbt von [View] (ein rechteckiger
 * Bereich auf dem Bildschirm) und implementiert [Choreographer.FrameCallback], um bei
 * jedem Bild (ca. 60-mal pro Sekunde) benachrichtigt zu werden.
 *
 * **Spielfeld.** 10 Spalten × 20 Zeilen. Der Zustand steckt in [grid]: `0` = leer,
 * `1..7` = belegt mit der jeweiligen Steinfarbe.
 *
 * **Steine.** Sieben Tetrominos (I, O, T, S, Z, J, L) in den Standardfarben. Jeder
 * Stein wird nicht fest als vier Formen gespeichert, sondern über seine vier
 * Spawn-Zellen ([SPAWN]) plus eine zur Laufzeit berechnete Drehung ([cellsOf]).
 *
 * **Drehung.** Nach dem *Super-Rotation-System* (SRS) inklusive Wall-Kicks
 * ([KICKS_JLSTZ], [KICKS_I]). Dazu kommen 7-Bag-Zufallsgenerator ([nextFromBag]),
 * Hold-/Next-Vorschau, Ghost-Piece, pro Level steigende Fallgeschwindigkeit
 * ([fallInterval]) und das klassische Punktesystem ([LINE_SCORE]).
 *
 * **Koordinaten.** Ein Stein wird durch `(curType, curRot, curRow, curCol)`
 * beschrieben: Typ, Drehung (0..3) und die Lage seiner Bounding-Box auf dem Feld.
 */
class TetrisView(context: Context) : View(context), Choreographer.FrameCallback {

    companion object {
        /** Spaltenzahl des Spielfelds (Breite). */
        const val COLS = 10
        /** Zeilenzahl des Spielfelds (Höhe). */
        const val ROWS = 20

        // Tetromino-Typen (als Index in BOX, SPAWN, COLOR_ID usw.)
        const val I = 0
        const val O = 1
        const val T = 2
        const val S = 3
        const val Z = 4
        const val J = 5
        const val L = 6

        /**
         * Kantenlänge der quadratischen Bounding-Box je Steintyp. I dreht in einer
         * 4×4-Box, O in 2×2, alle anderen in 3×3. Diese Zahl geht direkt in die
         * Dreh-Formel ein (n − 1 − r).
         */
        private val BOX = intArrayOf(4, 2, 3, 3, 3, 3, 3)

        /**
         * Die vier Zellen jedes Steins in Ausgangslage (Rotation 0), als (Zeile,
         * Spalte) **innerhalb** seiner Bounding-Box. Aus diesen vier Startzellen
         * werden per Drehformel alle vier Lagen berechnet.
         */
        private val SPAWN: Array<Array<IntArray>> = arrayOf(
            arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2), intArrayOf(1, 3)), // I
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1)), // O
            arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2)), // T
            arrayOf(intArrayOf(0, 1), intArrayOf(0, 2), intArrayOf(1, 0), intArrayOf(1, 1)), // S
            arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(1, 1), intArrayOf(1, 2)), // Z
            arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2)), // J
            arrayOf(intArrayOf(0, 2), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, 2))  // L
        )

        /** Farb-Index je Typ (+1, da 0 im Raster "leer" bedeutet). */
        private val COLOR_ID = intArrayOf(1, 2, 3, 4, 5, 6, 7)

        /**
         * Blockfarben, indiziert über den Rasterwert. Index 0 ist transparent (leer),
         * 1..7 sind die klassischen Tetris-Guideline-Farben der sieben Steine.
         */
        private val COLORS = intArrayOf(
            Color.TRANSPARENT,          // 0 leer
            Color.rgb(0, 240, 240),     // 1 I  - cyan
            Color.rgb(240, 240, 0),     // 2 O  - gelb
            Color.rgb(160, 0, 240),     // 3 T  - lila
            Color.rgb(0, 240, 0),       // 4 S  - grün
            Color.rgb(240, 0, 0),       // 5 Z  - rot
            Color.rgb(0, 0, 240),       // 6 J  - blau
            Color.rgb(240, 160, 0)      // 7 L  - orange
        )

        /**
         * Punkte je gleichzeitig gelöschter Zeilenzahl (werden noch mit dem Level
         * multipliziert). Index = Reihenzahl: 1→100, 2→300, 3→500, 4→800 ("Tetris").
         * Vier auf einmal bringen also mehr als doppelt so viel wie vier einzelne.
         */
        private val LINE_SCORE = intArrayOf(0, 100, 300, 500, 800)

        /**
         * SRS-Wall-Kick-Daten für J, L, S, T, Z.
         *
         * Beim Drehen würde ein Stein manchmal in Wand oder Stapel ragen. Dann wird
         * eine feste Liste von Ausweich-Verschiebungen durchprobiert ("Wall-Kicks");
         * die erste kollisionsfreie gewinnt. Struktur:
         * `[fromState][toState]` → Liste von `(dx, dy)` mit **dy nach oben positiv**.
         * Nicht benötigte Übergänge sind leere Listen.
         */
        private val KICKS_JLSTZ = arrayOf(
            // 0 -> (R=1 / L=3)
            arrayOf(
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(-1, 1), intArrayOf(0, -2), intArrayOf(-1, -2)), // 0->R (to 1)
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, -2), intArrayOf(1, -2))     // 0->L (to 3)
            ),
            // 1 (R)
            arrayOf(
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, -1), intArrayOf(0, 2), intArrayOf(1, 2)),     // R->0
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, -1), intArrayOf(0, 2), intArrayOf(1, 2)),     // R->2
                arrayOf<IntArray>()
            ),
            // 2
            arrayOf(
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(-1, 1), intArrayOf(0, -2), intArrayOf(-1, -2)), // 2->R
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, -2), intArrayOf(1, -2))     // 2->L
            ),
            // 3 (L)
            arrayOf(
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, 2), intArrayOf(-1, 2)),  // L->0
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, 2), intArrayOf(-1, 2)),  // L->2
                arrayOf<IntArray>()
            )
        )

        /**
         * SRS-Wall-Kick-Daten speziell für das I-Stück – es hat eigene, großzügigere
         * Ausweichversuche, weil es als einziges vier Felder lang ist. Gleiche
         * Struktur wie [KICKS_JLSTZ].
         */
        private val KICKS_I = arrayOf(
            arrayOf(
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-2, 0), intArrayOf(1, 0), intArrayOf(-2, -1), intArrayOf(1, 2)),   // 0->R (to 1)
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(2, 0), intArrayOf(-1, 2), intArrayOf(2, -1))    // 0->L (to 3)
            ),
            arrayOf(
                arrayOf(intArrayOf(0, 0), intArrayOf(2, 0), intArrayOf(-1, 0), intArrayOf(2, 1), intArrayOf(-1, -2)),   // R->0
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-1, 0), intArrayOf(2, 0), intArrayOf(-1, 2), intArrayOf(2, -1)),   // R->2
                arrayOf<IntArray>()
            ),
            arrayOf(
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(-2, 0), intArrayOf(1, -2), intArrayOf(-2, 1)),   // 2->R
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(2, 0), intArrayOf(-1, 0), intArrayOf(2, 1), intArrayOf(-1, -2))    // 2->L
            ),
            arrayOf(
                arrayOf(intArrayOf(0, 0), intArrayOf(1, 0), intArrayOf(-2, 0), intArrayOf(1, -2), intArrayOf(-2, 1)),   // L->0
                arrayOf<IntArray>(),
                arrayOf(intArrayOf(0, 0), intArrayOf(-2, 0), intArrayOf(1, 0), intArrayOf(-2, -1), intArrayOf(1, 2)),   // L->2
                arrayOf<IntArray>()
            )
        )
    }

    // ----- Spielzustand -----------------------------------------------------

    /** Das Spielfeld als Zahlen-Raster: `grid[zeile][spalte]`, 0 = leer, 1..7 = Farbe. */
    private val grid = Array(ROWS) { IntArray(COLS) }

    private var curType = 0   // Typ des aktuell fallenden Steins (I..L)
    private var curRot = 0    // Drehung des aktuellen Steins: 0, 1, 2 oder 3
    private var curRow = 0    // Zeilen-Offset der Bounding-Box auf dem Feld
    private var curCol = 0    // Spalten-Offset der Bounding-Box auf dem Feld

    private var nextType = 0      // nächster Stein (NEXT-Vorschau)
    private var holdType = -1     // geparkter Stein (HOLD), -1 = keiner
    private var holdUsed = false  // pro Stein nur einmal parken erlaubt

    /** Der "7-Bag": enthält die noch nicht gezogenen Steine der aktuellen Runde. */
    private val bag = ArrayList<Int>()

    /** Aktueller Punktestand. Von außen lesbar, aber nur intern setzbar. */
    var score = 0L
        private set
    /** Zahl der insgesamt gelöschten Reihen. */
    var lines = 0
        private set
    /** Aktuelles Level (steigt alle 10 Reihen). */
    var level = 1
        private set

    private var gameOver = false
    private var paused = false
    private var userPaused = false   // vom Spieler über den Pause-Knopf gewählt

    // Highscore (dauerhaft auf dem Gerät gespeichert)
    /** Kleiner, dauerhafter Schlüssel-Wert-Speicher für Highscore und Ton-Einstellung. */
    private val prefs = context.getSharedPreferences("tetris", Context.MODE_PRIVATE)
    /** Bestwert; wird beim Start geladen und bei neuem Rekord dauerhaft gespeichert. */
    var highScore = 0L
        private set

    // Ton
    private val sfx = Sfx()
    private var soundOn = true

    // Fall-Timing (alle Zeiten in Millisekunden)
    private var fallAccum = 0.0      // aufgelaufene Zeit seit dem letzten Fall-Schritt
    private var lockAccum = 0.0      // aufgelaufene Zeit, seit der Stein aufliegt
    private var resting = false      // liegt der Stein gerade auf (kann nicht tiefer)?
    private val lockDelay = 500.0    // Schonfrist vor dem endgültigen Einrasten
    private var lastFrameNanos = 0L  // Zeitstempel des letzten Frames (für dt-Berechnung)

    // ----- Layout / Rendering -----
    // Werden in onSizeChanged() berechnet, sobald die Bildschirmgröße bekannt ist.
    private var cell = 0f        // Kantenlänge einer Zelle in Pixeln
    private var boardLeft = 0f   // linke Kante des Spielfelds in Pixeln
    private var boardTop = 0f    // obere Kante des Spielfelds in Pixeln
    private var hudHeight = 0f   // Höhe der Kopfleiste (HUD) in Pixeln

    // Vorgefertigte "Farbtöpfe" (Paint). Einmal angelegt, oft wiederverwendet –
    // das Erzeugen von Paint-Objekten in onDraw() wäre verschwenderisch.
    private val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val bgPaint = Paint().apply { color = Color.rgb(12, 12, 20) }
    private val panelPaint = Paint().apply { color = Color.rgb(22, 22, 34) }
    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        isFakeBoldText = true
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 255, 255, 255)
    }
    private val overlayPaint = Paint().apply { color = Color.argb(200, 0, 0, 0) }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 44, 60) }
    private val buttonFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 232, 245) }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.rgb(232, 232, 245)
    }
    private val slashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.rgb(230, 90, 90)
    }
    private val playPath = Path()    // wiederverwendeter Pfad für das Play-Dreieck
    private val soundPath = Path()   // wiederverwendeter Pfad für den Lautsprecher

    // ----- Eingabe -----
    // Zustand der aktuellen Berührung (Finger), um Tippen/Ziehen/Wischen zu erkennen.
    private var downX = 0f           // Startpunkt des Fingers (X)
    private var downY = 0f           // Startpunkt des Fingers (Y)
    private var anchorX = 0f         // gleitender Bezugspunkt fürs seitliche Ziehen
    private var anchorY = 0f         // gleitender Bezugspunkt fürs Ziehen nach unten
    private var downTime = 0L        // Zeitpunkt des Aufsetzens (für Wisch-Tempo)
    private var movedWhileDown = false  // hat sich der Finger nennenswert bewegt?
    private var touchOnButton = false   // begann die Berührung auf einem Knopf?

    // Bildschirm-Bereiche der Knöpfe (werden beim Zeichnen gefüllt)
    private val pauseRect = RectF()
    private val soundRect = RectF()

    /** Konstruktor-Initialisierung: Einstellungen laden und erstes Spiel aufbauen. */
    init {
        isFocusable = true
        highScore = prefs.getLong("highscore", 0L)
        soundOn = prefs.getBoolean("soundOn", true)
        sfx.enabled = soundOn
        reset()
    }

    // ---------------------------------------------------------------- Lifecycle

    /** Der View hängt jetzt im Fenster: Taktgeber (Choreographer) starten. */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    /** Der View wird entfernt: Taktgeber abmelden und Ton-Thread freigeben. */
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Choreographer.getInstance().removeFrameCallback(this)
        sfx.release()
    }

    /** Ton-Knopf: schaltet die Geräusche an oder aus (dauerhaft gespeichert). */
    fun toggleSound() {
        soundOn = !soundOn
        sfx.enabled = soundOn
        prefs.edit().putBoolean("soundOn", soundOn).apply()
        invalidate()
    }

    /** Von der Activity gerufen, wenn die App in den Hintergrund geht. */
    fun pause() { paused = true }

    /**
     * Von der Activity gerufen, wenn die App zurückkommt. Eine vom Spieler selbst
     * gewählte Pause ([userPaused]) bleibt bestehen; sonst läuft es weiter.
     */
    fun resume() {
        paused = userPaused   // eine vom Spieler gewählte Pause bleibt bestehen
        lastFrameNanos = 0L
    }

    /** Pause-Knopf: hält das Spiel an oder setzt es fort. */
    fun togglePause() {
        if (gameOver) return
        userPaused = !userPaused
        paused = userPaused
        if (!paused) lastFrameNanos = 0L
        invalidate()
    }

    /** Spielende auslösen: Ton spielen und ggf. neuen Highscore dauerhaft speichern. */
    private fun triggerGameOver() {
        gameOver = true
        sfx.gameOver()
        if (score > highScore) {
            highScore = score
            prefs.edit().putLong("highscore", highScore).apply()
        }
    }

    /**
     * Die Spielschleife: Android ruft dies bei **jedem** neuen Bild auf.
     *
     * Wir bestimmen aus den Zeitstempeln die vergangene Zeit `dtMs`, rechnen die Welt
     * um genau diese Zeit weiter ([update]), fordern ein Neuzeichnen an ([invalidate])
     * und melden uns sofort für das nächste Bild wieder an.
     */
    override fun doFrame(frameTimeNanos: Long) {
        if (lastFrameNanos != 0L) {
            var dtMs = (frameTimeNanos - lastFrameNanos) / 1_000_000.0
            if (dtMs > 100) dtMs = 100.0 // Begrenzung nach Pausen
            if (!paused && !gameOver) update(dtMs)
        }
        lastFrameNanos = frameTimeNanos
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---------------------------------------------------------------- Spiel-Logik

    /** Setzt das komplette Spiel in den Ausgangszustand zurück (Neustart). */
    private fun reset() {
        for (r in 0 until ROWS) grid[r].fill(0)
        bag.clear()
        score = 0L
        lines = 0
        level = 1
        gameOver = false
        paused = false
        userPaused = false
        holdType = -1
        holdUsed = false
        fallAccum = 0.0
        lockAccum = 0.0
        resting = false
        nextType = nextFromBag()
        spawn()
    }

    /**
     * Zieht den nächsten Steintyp aus dem "7-Bag".
     *
     * Statt rein zufällig zu würfeln, legen wir alle sieben Steine in einen Beutel,
     * mischen ihn (Fisher-Yates) und ziehen einzeln. Ist der Beutel leer, wird neu
     * gefüllt. So kommt jeder Stein regelmäßig vor, aber nie langweilig vorhersehbar.
     */
    private fun nextFromBag(): Int {
        if (bag.isEmpty()) {
            val b = arrayListOf(0, 1, 2, 3, 4, 5, 6)
            // Fisher-Yates
            for (i in b.indices.reversed()) {
                val j = Random.nextInt(i + 1)
                val tmp = b[i]; b[i] = b[j]; b[j] = tmp
            }
            bag.addAll(b)
        }
        return bag.removeAt(0)
    }

    /**
     * Erzeugt den nächsten fallenden Stein oben in der Mitte. Stößt er schon beim
     * Erscheinen mit dem Stapel zusammen, ist kein Platz mehr → Game Over.
     */
    private fun spawn() {
        curType = nextType
        nextType = nextFromBag()
        curRot = 0
        curCol = when (curType) {
            O -> 4         // das schmale O startet eine Spalte weiter rechts
            else -> 3
        }
        curRow = if (curType == I) -1 else 0   // das flache I startet eine Zeile höher
        holdUsed = false
        resting = false
        lockAccum = 0.0
        if (collides(curType, curRot, curRow, curCol)) {
            triggerGameOver()
        }
    }

    /**
     * Berechnet die vier belegten Zellen eines Steins in **absoluten** Feldkoordinaten
     * für eine gegebene Lage.
     *
     * Dazu werden die vier Spawn-Zellen `rot`-mal im Uhrzeigersinn gedreht. Die
     * Drehformel innerhalb einer Box der Größe `n`: `(r, c) → (c, n − 1 − r)`.
     * Anschließend wird der Box-Offset `(row, col)` addiert.
     */
    private fun cellsOf(type: Int, rot: Int, row: Int, col: Int): Array<IntArray> {
        val n = BOX[type]
        val out = Array(4) { IntArray(2) }
        val spawn = SPAWN[type]
        for (i in 0 until 4) {
            var r = spawn[i][0]
            var c = spawn[i][1]
            // rot-mal im Uhrzeigersinn drehen: (r,c) -> (c, n-1-r)
            repeat(rot) {
                val nr = c
                val nc = n - 1 - r
                r = nr; c = nc
            }
            out[i][0] = row + r
            out[i][1] = col + c
        }
        return out
    }

    /**
     * Prüft, ob ein Stein in der gegebenen Lage irgendwo anstößt: an den Seitenwänden,
     * am Boden oder an bereits liegenden Steinen. Oben über dem Feld (r < 0) ist
     * erlaubt, damit frisch erschienene Steine teils noch außerhalb liegen dürfen.
     *
     * @return `true`, wenn die Lage **verboten** ist (Zusammenstoß), sonst `false`.
     */
    private fun collides(type: Int, rot: Int, row: Int, col: Int): Boolean {
        for (cellPos in cellsOf(type, rot, row, col)) {
            val r = cellPos[0]
            val c = cellPos[1]
            if (c < 0 || c >= COLS) return true         // links/rechts aus dem Feld
            if (r >= ROWS) return true                   // unten aus dem Feld
            if (r >= 0 && grid[r][c] != 0) return true   // Feld schon belegt
        }
        return false
    }

    /**
     * Rechnet die Welt um die vergangene Zeit [dtMs] weiter: Schwerkraft anwenden und,
     * falls der Stein aufliegt, die Schonfrist ([lockDelay]) bis zum Einrasten zählen.
     */
    private fun update(dtMs: Double) {
        val interval = fallInterval()
        fallAccum += dtMs
        if (fallAccum >= interval) {           // Zeit für einen Schritt nach unten?
            fallAccum = 0.0
            if (!collides(curType, curRot, curRow + 1, curCol)) {
                curRow++
                resting = false
                lockAccum = 0.0
            } else {
                resting = true
            }
        }
        // Unabhängig vom Takt: liegt der Stein (gerade) auf?
        if (collides(curType, curRot, curRow + 1, curCol)) {
            resting = true
        }
        if (resting) {
            lockAccum += dtMs
            if (lockAccum >= lockDelay) lockPiece()
        }
    }

    /**
     * Wartezeit zwischen zwei Fall-Schritten, abhängig vom Level.
     *
     * Verwendet die offizielle Guideline-Formel `(0.8 − (level−1)·0.007)^(level−1)`
     * Sekunden: In Level 1 fast eine Sekunde pro Schritt, in hohen Leveln nur noch
     * Sekundenbruchteile. Nach unten auf 16 ms (≈ ein Frame) begrenzt.
     */
    private fun fallInterval(): Double {
        // Guideline-Formel: (0.8 - (level-1)*0.007)^(level-1) Sekunden
        val l = level - 1
        val base = 0.8 - l * 0.007
        if (base <= 0) return 16.0
        var t = 1.0
        repeat(l) { t *= base }
        return (t * 1000.0).coerceAtLeast(16.0)
    }

    /**
     * Lässt den aktuellen Stein endgültig einrasten: seine Farbe wird fest ins [grid]
     * geschrieben, der Ton gespielt, volle Reihen werden geprüft ([clearLines]) und
     * ein neuer Stein erzeugt. Die Bereichsprüfung schützt davor, Zellen oberhalb des
     * Feldes (r < 0) zu schreiben.
     */
    private fun lockPiece() {
        for (cellPos in cellsOf(curType, curRot, curRow, curCol)) {
            val r = cellPos[0]
            val c = cellPos[1]
            if (r in 0 until ROWS && c in 0 until COLS) {
                grid[r][c] = COLOR_ID[curType]
            }
        }
        sfx.lock()
        clearLines()
        fallAccum = 0.0
        resting = false
        lockAccum = 0.0
        spawn()
    }

    /**
     * Sucht volle Reihen von unten nach oben, löscht sie und lässt alles darüber
     * nachrutschen. Danach werden Punkte, Reihen- und Level-Zähler fortgeschrieben und
     * der passende Ton gespielt.
     */
    private fun clearLines() {
        val oldLevel = level
        var cleared = 0
        var r = ROWS - 1
        while (r >= 0) {
            var full = true
            for (c in 0 until COLS) {
                if (grid[r][c] == 0) { full = false; break }
            }
            if (full) {
                // Alles darüber eine Zeile nach unten schieben
                for (rr in r downTo 1) {
                    grid[rr] = grid[rr - 1].copyOf()
                }
                grid[0] = IntArray(COLS)
                cleared++
                // gleiche Zeile erneut prüfen (jetzt neuer Inhalt)
            } else {
                r--
            }
        }
        if (cleared > 0) {
            score += LINE_SCORE[cleared] * level
            lines += cleared
            level = lines / 10 + 1
            if (score > highScore) highScore = score
            if (level > oldLevel) sfx.levelUp() else sfx.lineClear(cleared)
        }
    }

    // ---------------------------------------------------------------- Aktionen

    /** Verschiebt den Stein um [dCol] Spalten, falls dort Platz ist. */
    private fun tryMove(dCol: Int) {
        if (gameOver || paused) return
        if (!collides(curType, curRot, curRow, curCol + dCol)) {
            curCol += dCol
            onPieceMoved()
        }
    }

    /** Soft-Drop: ein Schritt schneller nach unten, gibt einen Punkt. */
    private fun softDrop() {
        if (gameOver || paused) return
        if (!collides(curType, curRot, curRow + 1, curCol)) {
            curRow++
            score += 1
            fallAccum = 0.0
            resting = false
            lockAccum = 0.0
        }
    }

    /** Hard-Drop: sofort ganz nach unten fallen (2 Punkte je Zeile) und einrasten. */
    private fun hardDrop() {
        if (gameOver || paused) return
        var dist = 0
        while (!collides(curType, curRot, curRow + 1, curCol)) {
            curRow++
            dist++
        }
        score += 2L * dist
        lockPiece()
    }

    /**
     * Dreht den Stein um 90°: [dir] > 0 im Uhrzeigersinn, sonst gegen den
     * Uhrzeigersinn. Das O-Stück dreht sich nicht. Aus der SRS-Tabelle werden die
     * Ausweichversuche (Wall-Kicks) der Reihe nach probiert; der erste freie gewinnt.
     * Funktioniert zu jedem Zeitpunkt – auch während der Stein fällt.
     */
    private fun rotate(dir: Int) {
        if (gameOver || paused) return
        if (curType == O) return
        val from = curRot
        val to = (curRot + if (dir > 0) 1 else 3) % 4
        val table = if (curType == I) KICKS_I else KICKS_JLSTZ
        val tests = table[from][to]
        if (tests.isEmpty()) return
        for (k in tests) {
            val dx = k[0]
            val dy = k[1]
            val nc = curCol + dx
            val nr = curRow - dy // dy nach oben positiv -> Zeile verringert sich
            if (!collides(curType, to, nr, nc)) {
                curRot = to
                curRow = nr
                curCol = nc
                sfx.rotate()
                onPieceMoved()
                return
            }
        }
    }

    /**
     * Parkt den aktuellen Stein im HOLD-Feld und holt den zuvor geparkten hervor
     * (bzw. den nächsten, falls HOLD noch leer war). Pro Stein nur einmal erlaubt
     * ([holdUsed]), sonst wäre das Spiel zu einfach.
     */
    private fun hold() {
        if (gameOver || paused || holdUsed) return
        val prevHold = holdType
        holdType = curType
        holdUsed = true
        if (prevHold == -1) {
            curType = nextType
            nextType = nextFromBag()
        } else {
            curType = prevHold
        }
        curRot = 0
        curCol = if (curType == O) 4 else 3
        curRow = if (curType == I) -1 else 0
        resting = false
        lockAccum = 0.0
        fallAccum = 0.0
        if (collides(curType, curRot, curRow, curCol)) triggerGameOver()
    }

    /**
     * Nach jeder erfolgreichen Bewegung/Drehung aufgerufen: Liegt der Stein noch auf,
     * wird die Einrast-Schonfrist zurückgesetzt – so belohnt das Spiel geschicktes
     * Nachjustieren in letzter Sekunde ("lock delay reset").
     */
    private fun onPieceMoved() {
        // Lock-Delay zurücksetzen, solange das Stück noch bewegt wird
        if (resting) lockAccum = 0.0
        if (collides(curType, curRot, curRow + 1, curCol)) {
            resting = true
        } else {
            resting = false
        }
    }

    // ---------------------------------------------------------------- Eingabe

    /**
     * Wertet Berührungen aus. Zuerst werden die Knöpfe (Ton, Pause) geprüft; danach
     * unterscheiden wir anhand von Weg, Richtung und Dauer der Geste zwischen Tippen
     * (= drehen), seitlichem Ziehen (= bewegen), Ziehen nach unten (= soft drop),
     * schnellem Wisch nach unten (= hard drop) und Wisch nach oben (= hold).
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (soundRect.contains(event.x, event.y)) {
                    toggleSound(); touchOnButton = true; return true
                }
                if (!gameOver && pauseRect.contains(event.x, event.y)) {
                    togglePause(); touchOnButton = true; return true
                }
                touchOnButton = false
                downX = event.x; downY = event.y
                anchorX = event.x; anchorY = event.y
                downTime = System.currentTimeMillis()
                movedWhileDown = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (gameOver || paused || touchOnButton) return true
                // Für jede überschrittene Zellenbreite ein Schritt zur Seite ...
                var dx = event.x - anchorX
                while (dx >= cell) { tryMove(1); anchorX += cell; dx -= cell; movedWhileDown = true }
                while (dx <= -cell) { tryMove(-1); anchorX -= cell; dx += cell; movedWhileDown = true }
                // ... bzw. ein Soft-Drop-Schritt je Zellenhöhe nach unten.
                var dy = event.y - anchorY
                while (dy >= cell) { softDrop(); anchorY += cell; dy -= cell; movedWhileDown = true }
            }
            MotionEvent.ACTION_UP -> {
                if (touchOnButton) { touchOnButton = false; return true }
                val totalDx = event.x - downX
                val totalDy = event.y - downY
                val dt = System.currentTimeMillis() - downTime
                if (gameOver) {
                    reset()
                    return true
                }
                if (paused) {   // einmal tippen setzt das Spiel fort
                    userPaused = false; paused = false; lastFrameNanos = 0L; invalidate()
                    return true
                }
                val tap = cell * 0.6f
                if (abs(totalDx) < tap && abs(totalDy) < tap && !movedWhileDown) {
                    rotate(1) // Tipp (ohne Wischen) = Drehung – jederzeit, auch im Fallen
                } else if (totalDy < -cell * 1.5f && abs(totalDy) > abs(totalDx)) {
                    hold() // Wisch nach oben = Halten/Tauschen
                } else if (totalDy > cell * 2f && dt < 220 && abs(totalDy) > abs(totalDx) * 1.5f) {
                    hardDrop() // schneller Wisch nach unten = sofort fallen
                }
            }
        }
        return true
    }

    // ---------------------------------------------------------------- Layout

    /**
     * Wird gerufen, sobald die Größe des Views feststeht. Hier berechnen wir die
     * Zellgröße so, dass das 10×20-Feld unter der HUD-Leiste passt, und zentrieren es.
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        hudHeight = h * 0.17f
        val availH = h - hudHeight
        val cw = (w - 2f * dp(8f)) / COLS
        val ch = (availH - 2f * dp(8f)) / ROWS
        cell = minOf(cw, ch)
        val boardW = cell * COLS
        boardLeft = (w - boardW) / 2f
        boardTop = hudHeight + ((availH - cell * ROWS) / 2f)
        textPaint.textSize = hudHeight * 0.26f
        labelPaint.textSize = hudHeight * 0.17f
    }

    /** Wandelt dp (dichteunabhängige Pixel) in echte Pixel des Geräts um. */
    private fun dp(v: Float) = v * resources.displayMetrics.density

    // ---------------------------------------------------------------- Rendering

    /**
     * Zeichnet ein komplettes Bild: Hintergrund, HUD, Spielfeldrahmen und -gitter, den
     * liegenden Stapel, dann (wenn kein Game Over) Ghost und aktiven Stein und zuletzt
     * ggf. die Pause- oder Game-Over-Einblendung. Die Reihenfolge bestimmt, was oben
     * liegt.
     */
    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(bgPaint)
        drawHud(canvas)
        drawBoardFrame(canvas)
        drawGrid(canvas)
        drawStack(canvas)
        if (!gameOver) {
            drawGhost(canvas)
            drawActivePiece(canvas)
        }
        if (paused && !gameOver) drawPause(canvas)
        if (gameOver) drawGameOver(canvas)
    }

    /** Halbtransparenter Schleier mit "PAUSE" und Hinweistext über dem Feld. */
    private fun drawPause(canvas: Canvas) {
        canvas.drawRect(boardLeft, boardTop, boardLeft + COLS * cell, boardTop + ROWS * cell, overlayPaint)
        val cx = boardLeft + COLS * cell / 2f
        val cy = boardTop + ROWS * cell / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            textSize = cell * 1.6f
        }
        canvas.drawText("PAUSE", cx, cy, p)
        p.textSize = cell * 0.7f
        p.color = Color.argb(200, 255, 255, 255)
        canvas.drawText("Tippen zum Fortsetzen", cx, cy + cell * 1.6f, p)
    }

    /**
     * Zeichnet die Kopfleiste (HUD): links die Statistik (SCORE, HIGH, LEVEL, LINES),
     * rechts die HOLD- und NEXT-Vorschau und dazwischen die Knöpfe für Pause und Ton.
     * Dabei werden auch [pauseRect] und [soundRect] für die Treffererkennung gesetzt.
     */
    private fun drawHud(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), hudHeight, panelPaint)

        val pad = dp(12f)
        labelPaint.color = Color.argb(180, 255, 255, 255)

        // Linke Spalte: Statistik (SCORE, HIGH, LEVEL, LINES)
        labelPaint.textSize = hudHeight * 0.15f
        canvas.drawText("SCORE", pad, hudHeight * 0.17f, labelPaint)
        canvas.drawText(score.toString(), pad, hudHeight * 0.42f, textPaint)
        canvas.drawText("HIGH  $highScore", pad, hudHeight * 0.60f, labelPaint)
        labelPaint.textSize = hudHeight * 0.17f
        canvas.drawText("LEVEL  $level", pad, hudHeight * 0.80f, labelPaint)
        canvas.drawText("LINES  $lines", pad, hudHeight * 0.97f, labelPaint)

        // Rechte Seite: HOLD und NEXT Vorschauen
        val boxSize = hudHeight * 0.6f
        val nextLeft = width - pad - boxSize
        val holdLeft = nextLeft - boxSize - dp(14f)
        val boxTop = (hudHeight - boxSize) / 2f + hudHeight * 0.08f
        drawPreview(canvas, "HOLD", if (holdUsed) -2 else holdType, holdLeft, boxTop, boxSize)
        drawPreview(canvas, "NEXT", nextType, nextLeft, boxTop, boxSize)

        // Knöpfe links neben den Vorschauen: Pause oben, Ton unten
        val bSize = hudHeight * 0.34f
        val bGap = dp(8f)
        val bLeft = holdLeft - bSize - dp(16f)
        val colTop = (hudHeight - (2f * bSize + bGap)) / 2f + hudHeight * 0.04f
        pauseRect.set(bLeft, colTop, bLeft + bSize, colTop + bSize)
        soundRect.set(bLeft, colTop + bSize + bGap, bLeft + bSize, colTop + 2f * bSize + bGap)
        drawPauseButton(canvas, pauseRect)
        drawSoundButton(canvas, soundRect)
    }

    /** Zeichnet den Ton-Knopf: Lautsprecher mit Schallwellen bzw. durchgestrichen. */
    private fun drawSoundButton(canvas: Canvas, r: RectF) {
        val radius = r.width() * 0.22f
        canvas.drawRoundRect(r, radius, radius, buttonPaint)
        canvas.drawRoundRect(r, radius, radius, gridPaint)
        val cx = r.centerX(); val cy = r.centerY(); val s = r.width()
        wavePaint.strokeWidth = s * 0.06f
        slashPaint.strokeWidth = s * 0.08f
        buttonFg.color = if (soundOn) Color.rgb(232, 232, 245) else Color.rgb(140, 140, 155)
        // Lautsprecher (Körper + Kegel)
        soundPath.reset()
        soundPath.moveTo(cx - s * 0.26f, cy - s * 0.10f)
        soundPath.lineTo(cx - s * 0.12f, cy - s * 0.10f)
        soundPath.lineTo(cx + s * 0.06f, cy - s * 0.24f)
        soundPath.lineTo(cx + s * 0.06f, cy + s * 0.24f)
        soundPath.lineTo(cx - s * 0.12f, cy + s * 0.10f)
        soundPath.lineTo(cx - s * 0.26f, cy + s * 0.10f)
        soundPath.close()
        canvas.drawPath(soundPath, buttonFg)
        if (soundOn) {
            // Schallwellen
            wavePaint.color = Color.rgb(232, 232, 245)
            for (rad in floatArrayOf(s * 0.20f, s * 0.33f)) {
                canvas.drawArc(cx + s * 0.06f - rad, cy - rad, cx + s * 0.06f + rad, cy + rad,
                    -42f, 84f, false, wavePaint)
            }
        } else {
            // durchgestrichen = aus
            canvas.drawLine(cx + s * 0.12f, cy - s * 0.22f, cx + s * 0.34f, cy + s * 0.22f, slashPaint)
        }
        buttonFg.color = Color.rgb(232, 232, 245)
    }

    /** Zeichnet den Pause-Knopf: zwei Balken (Pause) bzw. ein Dreieck (Fortsetzen). */
    private fun drawPauseButton(canvas: Canvas, r: RectF) {
        val radius = r.width() * 0.22f
        canvas.drawRoundRect(r, radius, radius, buttonPaint)
        canvas.drawRoundRect(r, radius, radius, gridPaint)
        val cx = r.centerX(); val cy = r.centerY(); val s = r.width()
        if (userPaused) {
            // Play-Dreieck = fortsetzen
            playPath.reset()
            playPath.moveTo(cx - s * 0.15f, cy - s * 0.22f)
            playPath.lineTo(cx - s * 0.15f, cy + s * 0.22f)
            playPath.lineTo(cx + s * 0.25f, cy)
            playPath.close()
            canvas.drawPath(playPath, buttonFg)
        } else {
            // zwei Balken = Pause
            val bw = s * 0.12f; val bh = s * 0.44f; val gap = s * 0.09f
            canvas.drawRect(cx - gap - bw, cy - bh / 2, cx - gap, cy + bh / 2, buttonFg)
            canvas.drawRect(cx + gap, cy - bh / 2, cx + gap + bw, cy + bh / 2, buttonFg)
        }
    }

    /**
     * Zeichnet eine kleine Vorschau-Box (HOLD/NEXT) mit dem jeweiligen Stein, zentriert
     * und passend skaliert. [type] < 0 lässt die Box leer (z. B. HOLD noch unbenutzt).
     */
    private fun drawPreview(canvas: Canvas, label: String, type: Int, left: Float, top: Float, size: Float) {
        labelPaint.color = Color.argb(180, 255, 255, 255)
        canvas.drawText(label, left, top - dp(4f), labelPaint)
        val bg = Paint().apply { color = Color.rgb(14, 14, 22) }
        canvas.drawRect(left, top, left + size, top + size, bg)
        canvas.drawRect(left, top, left + size, top + size, gridPaint)
        if (type < 0) return

        val pcell = size / 4.2f
        // Bounding-Box der Spawn-Zellen berechnen
        var minR = 9; var maxR = -9; var minC = 9; var maxC = -9
        for (c in SPAWN[type]) {
            minR = minOf(minR, c[0]); maxR = maxOf(maxR, c[0])
            minC = minOf(minC, c[1]); maxC = maxOf(maxC, c[1])
        }
        val wCells = (maxC - minC + 1)
        val hCells = (maxR - minR + 1)
        val offX = left + (size - wCells * pcell) / 2f
        val offY = top + (size - hCells * pcell) / 2f
        for (c in SPAWN[type]) {
            val x = offX + (c[1] - minC) * pcell
            val y = offY + (c[0] - minR) * pcell
            drawBlock(canvas, x, y, pcell, COLORS[COLOR_ID[type]])
        }
    }

    /** Dunkler Rahmen rund um das Spielfeld, damit es "eingefasst" wirkt. */
    private fun drawBoardFrame(canvas: Canvas) {
        val l = boardLeft - dp(3f)
        val t = boardTop - dp(3f)
        val r = boardLeft + cell * COLS + dp(3f)
        val b = boardTop + cell * ROWS + dp(3f)
        val frame = Paint().apply { color = Color.rgb(8, 8, 14) }
        canvas.drawRect(l, t, r, b, frame)
    }

    /** Zeichnet das feine Gitternetz: 11 senkrechte und 21 waagerechte Linien. */
    private fun drawGrid(canvas: Canvas) {
        for (c in 0..COLS) {
            val x = boardLeft + c * cell
            canvas.drawLine(x, boardTop, x, boardTop + ROWS * cell, gridPaint)
        }
        for (r in 0..ROWS) {
            val y = boardTop + r * cell
            canvas.drawLine(boardLeft, y, boardLeft + COLS * cell, y, gridPaint)
        }
    }

    /** Zeichnet alle bereits liegenden (eingerasteten) Steine aus dem [grid]. */
    private fun drawStack(canvas: Canvas) {
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val id = grid[r][c]
                if (id != 0) {
                    drawBlock(canvas, boardLeft + c * cell, boardTop + r * cell, cell, COLORS[id])
                }
            }
        }
    }

    /** Zeichnet den aktuell fallenden Stein (Zellen oberhalb des Feldes werden ausgelassen). */
    private fun drawActivePiece(canvas: Canvas) {
        val color = COLORS[COLOR_ID[curType]]
        for (cellPos in cellsOf(curType, curRot, curRow, curCol)) {
            val r = cellPos[0]; val c = cellPos[1]
            if (r >= 0) drawBlock(canvas, boardLeft + c * cell, boardTop + r * cell, cell, color)
        }
    }

    /**
     * Zeichnet das Ghost-Piece: den schwachen Umriss dort, wo der aktuelle Stein bei
     * sofortigem Fall landen würde. Dazu wird er gedanklich so weit wie möglich nach
     * unten geschoben und nur als Rahmen gemalt.
     */
    private fun drawGhost(canvas: Canvas) {
        var ghostRow = curRow
        while (!collides(curType, curRot, ghostRow + 1, curCol)) ghostRow++
        if (ghostRow == curRow) return
        ghostPaint.color = Color.argb(120, Color.red(COLORS[COLOR_ID[curType]]),
            Color.green(COLORS[COLOR_ID[curType]]), Color.blue(COLORS[COLOR_ID[curType]]))
        for (cellPos in cellsOf(curType, curRot, ghostRow, curCol)) {
            val r = cellPos[0]; val c = cellPos[1]
            if (r >= 0) {
                val x = boardLeft + c * cell
                val y = boardTop + r * cell
                canvas.drawRect(x + 2f, y + 2f, x + cell - 2f, y + cell - 2f, ghostPaint)
            }
        }
    }

    /**
     * Zeichnet einen einzelnen Block mit leichtem 3D-Bevel-Effekt: oben/links heller,
     * unten/rechts dunkler. Das lässt den Stein plastisch "erhaben" wirken wie im
     * Original.
     */
    private fun drawBlock(canvas: Canvas, x: Float, y: Float, size: Float, color: Int) {
        val inset = size * 0.04f
        blockPaint.color = color
        canvas.drawRect(x + inset, y + inset, x + size - inset, y + size - inset, blockPaint)

        val bevel = size * 0.16f
        lightPaint.color = lighten(color, 0.4f)
        darkPaint.color = darken(color, 0.4f)
        // Oben
        canvas.drawRect(x + inset, y + inset, x + size - inset, y + inset + bevel, lightPaint)
        // Links
        canvas.drawRect(x + inset, y + inset, x + inset + bevel, y + size - inset, lightPaint)
        // Unten
        canvas.drawRect(x + inset, y + size - inset - bevel, x + size - inset, y + size - inset, darkPaint)
        // Rechts
        canvas.drawRect(x + size - inset - bevel, y + inset, x + size - inset, y + size - inset, darkPaint)
    }

    /** Hellt eine Farbe um den Faktor [f] auf (Richtung Weiß) – für die Lichtkanten. */
    private fun lighten(color: Int, f: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    /** Dunkelt eine Farbe um den Faktor [f] ab (Richtung Schwarz) – für die Schattenkanten. */
    private fun darken(color: Int, f: Float): Int {
        val r = (Color.red(color) * (1 - f)).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * (1 - f)).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * (1 - f)).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    /**
     * Zeichnet die Game-Over-Einblendung: Schleier, "GAME OVER", erreichte Punkte,
     * Bestwert, bei Rekord ein gelbes "Neuer Highscore!" und den Neustart-Hinweis.
     */
    private fun drawGameOver(canvas: Canvas) {
        canvas.drawRect(boardLeft, boardTop, boardLeft + COLS * cell, boardTop + ROWS * cell, overlayPaint)
        val cx = boardLeft + COLS * cell / 2f
        val cy = boardTop + ROWS * cell / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
            textSize = cell * 1.4f
        }
        canvas.drawText("GAME OVER", cx, cy - cell * 0.8f, p)
        p.textSize = cell * 0.7f
        p.color = Color.argb(220, 255, 255, 255)
        canvas.drawText("Punkte:  $score", cx, cy + cell * 0.5f, p)
        canvas.drawText("Bestwert:  $highScore", cx, cy + cell * 1.4f, p)
        if (score >= highScore && score > 0) {
            p.color = Color.rgb(255, 220, 0)
            canvas.drawText("Neuer Highscore!", cx, cy + cell * 2.5f, p)
            p.color = Color.argb(220, 255, 255, 255)
        }
        canvas.drawText("Tippen zum Neustart", cx, cy + cell * 3.7f, p)
    }
}
