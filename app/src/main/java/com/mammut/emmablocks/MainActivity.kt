package com.mammut.emmablocks

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity

/**
 * Die einzige [AppCompatActivity] (Bildschirmseite) der App – die "Eingangstür".
 *
 * Android startet beim Antippen des App-Icons zuerst diese Klasse. Ihre einzige
 * Aufgabe ist es, den eigentlichen Spiel-View [TetrisView] zu erzeugen, ihn als
 * Bildschirminhalt zu setzen und ihn über den Lebenszyklus (Pause/Resume) sauber
 * an- und abzuschalten. Die gesamte Spiellogik liegt bewusst **nicht** hier,
 * sondern gekapselt in [TetrisView].
 *
 * Es gibt kein XML-Layout: Das Spielfeld wird vollständig selbst auf einen Canvas
 * gezeichnet, deshalb genügt ein einziger, bildschirmfüllender View.
 */
class MainActivity : AppCompatActivity() {

    /**
     * Referenz auf den Spiel-View. `lateinit`, weil das Objekt erst in [onCreate]
     * (nicht schon im Konstruktor) angelegt werden kann – vorher gibt es noch
     * keinen gültigen Activity-Context.
     */
    private lateinit var game: TetrisView

    /**
     * Wird von Android genau einmal beim Erzeugen der Activity aufgerufen.
     * Hier bauen wir den Spiel-View auf und hängen ihn als Bildschirminhalt ein.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bildschirm anlassen, damit er beim Spielen nicht in den Standby geht,
        // und Vollbild für ein echtes Spielgefühl (siehe hideSystemUi()).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        game = TetrisView(this)
        setContentView(game)   // Inhalt dieser App-Seite ist unser TetrisView
    }

    /**
     * Wird aufgerufen, sobald die App den Fokus gewinnt oder verliert (z. B. wenn
     * eine Systemleiste eingeblendet wurde). Bei zurückgewonnenem Fokus blenden wir
     * die System-Leisten wieder aus, damit das Vollbild erhalten bleibt.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    /**
     * Die App wandert in den Hintergrund (z. B. bei einem Anruf oder beim Wechsel
     * zur Startseite). Wir reichen das an den View weiter, der daraufhin das Spiel
     * anhält – so fällt kein Stein heimlich weiter, während niemand hinsieht.
     */
    override fun onPause() {
        super.onPause()
        game.pause()
    }

    /**
     * Die App kehrt in den Vordergrund zurück. Der View entscheidet selbst, ob er
     * fortsetzt: Eine vom Spieler über den Pause-Knopf gewählte Pause bleibt bestehen.
     */
    override fun onResume() {
        super.onResume()
        game.resume()
    }

    /**
     * Versteckt Status- und Navigationsleiste, sodass das Spiel den ganzen
     * Bildschirm nutzt ("Immersive Sticky"-Modus). Wischt der Spieler eine Leiste
     * herein, verschwindet sie nach kurzer Zeit von selbst wieder.
     *
     * Hinweis: Die hier verwendeten `systemUiVisibility`-Flags gelten als veraltet
     * (ab Android 11 gibt es `WindowInsetsController`), funktionieren aber weiterhin
     * zuverlässig und kommen ohne zusätzliche Bibliotheken aus – daher die bewusste
     * Unterdrückung der Deprecation-Warnung.
     */
    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN)
    }
}
