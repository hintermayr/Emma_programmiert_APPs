package com.mammut.emmablocks

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Kleine Sound-Engine für die Spielgeräusche.
 *
 * Statt fertige Audiodateien mitzuliefern, **errechnet** diese Klasse jeden Ton zur
 * Laufzeit selbst (Synthese): Eine Sinus- bzw. Rechteckschwingung wird Sample für
 * Sample berechnet und über [AudioTrack] – Androids direkte Leitung zum Lautsprecher –
 * abgespielt. Dadurch braucht die App keinerlei Ressourcen-Dateien für den Klang.
 *
 * Damit das Spiel beim Abspielen nie ins Stocken gerät, läuft die gesamte Tonausgabe
 * auf einem eigenen Hintergrund-Thread (siehe [exec]). Über das Flag [enabled] lässt
 * sich der Ton jederzeit komplett abschalten.
 *
 * Grundprinzip der Lautstärken: Jeder Effekt bekommt ein eigenes `vol` zwischen 0 und
 * 1, damit die Geräusche gegeneinander ausgewogen klingen.
 */
class Sfx {
    /** Abtastrate (Samples pro Sekunde). 44100 Hz ist CD-Qualität und Standard. */
    private val sr = 44100

    /**
     * Thread-Pool mit genau einem Hintergrund-Thread. Alle Töne werden hierhin
     * ausgelagert, damit der Haupt-(UI-)Thread – der das Spiel zeichnet und rechnet –
     * nie auf die Audioausgabe warten muss.
     */
    private val exec = Executors.newSingleThreadExecutor()

    /**
     * An/Aus-Schalter für den gesamten Ton. `@Volatile`, weil dieses Feld vom
     * UI-Thread gesetzt, aber vom Audio-Thread gelesen wird – so sehen beide Threads
     * stets den aktuellen Wert.
     */
    @Volatile var enabled = true

    // ----- Spiel-Geräusche --------------------------------------------------
    // Jedem Spielereignis ist ein eigener, wiedererkennbarer Klang zugeordnet.

    /** Kurzer heller Piep beim Drehen eines Steins. */
    fun rotate()        = blip(640.0, 55, vol = 0.30)

    /** Tiefer, "satter" Plumps (Rechteckwelle) beim Einrasten eines Steins. */
    fun lock()          = blip(170.0, 90, square = true, vol = 0.38)

    /** Aufsteigende Vierton-Fanfare beim Erreichen eines neuen Levels. */
    fun levelUp()       = arpeggio(doubleArrayOf(523.0, 659.0, 784.0, 1047.0), 70, vol = 0.40)

    /** Absteigende Tonfolge beim Spielende. */
    fun gameOver()      = arpeggio(doubleArrayOf(440.0, 349.0, 262.0, 196.0), 170, vol = 0.45)

    /**
     * Belohnungsklang beim Löschen von Reihen. Es erklingen **so viele Töne, wie
     * Reihen verschwinden** (1–4): ein einzelnes "pling" für eine Reihe, bis hin zu
     * einer kleinen Fanfare für einen Vierfach-"Tetris".
     *
     * @param n Anzahl gleichzeitig gelöschter Reihen (wird auf 1..4 begrenzt).
     */
    fun lineClear(n: Int) {
        val notes = doubleArrayOf(523.0, 659.0, 784.0, 1047.0)
        arpeggio(notes.copyOfRange(0, n.coerceIn(1, 4)), 85, vol = 0.40)
    }

    // ----- Synthese ---------------------------------------------------------

    /**
     * Spielt einen einzelnen Ton ab.
     *
     * @param freq   Frequenz in Hertz – bestimmt die Tonhöhe (höher = heller).
     * @param durMs  Dauer in Millisekunden.
     * @param square `true` = Rechteckwelle (härter, "chiptune"), sonst Sinus (weich).
     * @param vol    Lautstärke von 0.0 bis 1.0.
     */
    private fun blip(freq: Double, durMs: Int, square: Boolean = false, vol: Double = 0.35) {
        if (!enabled) return   // Ton aus? Dann einfach nichts tun.
        play(synth(freq, durMs, square, vol))
    }

    /**
     * Spielt mehrere Töne direkt hintereinander als kleine Melodie (Arpeggio) ab.
     * Die einzelnen Tonpuffer werden dazu zu einem einzigen Puffer zusammengehängt.
     *
     * @param freqs  Die Frequenzen der Töne in Reihenfolge.
     * @param noteMs Dauer je Einzelton in Millisekunden.
     * @param vol    Lautstärke von 0.0 bis 1.0.
     */
    private fun arpeggio(freqs: DoubleArray, noteMs: Int, vol: Double) {
        if (!enabled) return
        val parts = freqs.map { synth(it, noteMs, false, vol) }
        val buf = ShortArray(parts.sumOf { it.size })
        var o = 0
        for (p in parts) { p.copyInto(buf, o); o += p.size }
        play(buf)
    }

    /**
     * Erzeugt die rohen Audio-Samples eines Tons.
     *
     * Ein Ton ist eine Schwingung: Für jedes Sample `i` berechnen wir den Momentanwert
     * der Sinuswelle `sin(2π · freq · i / sr)`. Bei `square` wird dieser Wert hart auf
     * +1/−1 gerundet (Rechteckwelle). Anschließend formt [env] die Hüllkurve, und das
     * Ergebnis wird auf den Wertebereich eines 16-Bit-Samples ([Short]) skaliert.
     *
     * @return Ein Puffer aus 16-Bit-PCM-Samples (Mono).
     */
    private fun synth(freq: Double, durMs: Int, square: Boolean, vol: Double): ShortArray {
        val n = sr * durMs / 1000           // Anzahl der Samples = Abtastrate · Sekunden
        val buf = ShortArray(n)
        for (i in 0 until n) {
            val s = sin(2.0 * PI * freq * i / sr)
            val w = if (square) (if (s >= 0) 1.0 else -1.0) else s
            buf[i] = (w * env(i, n) * vol * Short.MAX_VALUE).toInt().toShort()
        }
        return buf
    }

    /**
     * Hüllkurve (Envelope): kurze Einblendung, dann sanftes exponentielles Ausklingen.
     *
     * Ohne diese weiche Lautstärkeführung würde ein Ton abrupt beginnen und enden, was
     * als hässliches "Knacken" hörbar wäre. Die ersten 5 % der Samples blenden linear
     * von 0 auf volle Lautstärke auf; danach fällt die Lautstärke exponentiell ab.
     *
     * @return Ein Faktor zwischen 0.0 und 1.0 für das Sample an Position [i].
     */
    private fun env(i: Int, n: Int): Double {
        val attack = (n * 0.05).toInt().coerceAtLeast(1)
        return if (i < attack) i.toDouble() / attack
        else exp(-3.0 * (i - attack) / (n - attack).coerceAtLeast(1))
    }

    /**
     * Übergibt einen fertigen Sample-Puffer an das Audiosystem – auf dem
     * Hintergrund-Thread. Ein frischer [AudioTrack] wird aufgebaut, die Samples
     * geschrieben, abgespielt, und nach dem Ende wieder freigegeben.
     *
     * Sämtliche Fehler werden bewusst stillschweigend verschluckt: Ton ist ein
     * optionaler Komfort und darf das eigentliche Spiel niemals zum Absturz bringen.
     */
    private fun play(samples: ShortArray) {
        exec.execute {
            try {
                val track = AudioTrack(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                    AudioFormat.Builder()
                        .setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)   // 16-Bit-Samples
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)  // Mono genügt
                        .build(),
                    samples.size * 2,          // Puffergröße in Bytes (2 Byte je Sample)
                    AudioTrack.MODE_STATIC,     // kompletter Ton liegt fertig im Puffer
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
                track.write(samples, 0, samples.size)
                track.play()
                // Warten, bis der Ton durchgelaufen ist, bevor wir aufräumen.
                Thread.sleep(samples.size * 1000L / sr + 50)
                track.stop()
                track.release()
            } catch (_: Exception) {
                // Ton ist optionaler Komfort – Fehler dürfen das Spiel nie stören.
            }
        }
    }

    /**
     * Gibt den Hintergrund-Thread frei. Wird aufgerufen, wenn der View vom Fenster
     * getrennt wird, damit kein Thread zurückbleibt.
     */
    fun release() {
        exec.shutdownNow()
    }
}
