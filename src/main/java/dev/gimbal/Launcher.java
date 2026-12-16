package dev.gimbal;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Startpunkt. Bewusst keine Unterklasse von {@code Application}: So laesst sich die App mit
 * JavaFX auf dem normalen Classpath starten.
 */
@SuppressWarnings("PMD.MoreThanOneLogger") // die Logger werden nur gehalten, damit ihre Stufe gilt
public final class Launcher {
    // Als Felder halten, sonst raeumt die GC die Logger samt Einstellung weg.
    private static final Logger QUIET = Logger.getLogger("com.jediterm");
    private static final Logger PDF = Logger.getLogger("org.apache");
    private static final Logger PTY = Logger.getLogger("com.pty4j");

    private Launcher() {}

    public static void main(String[] args) {
        // Die Bibliotheken melden jede unbekannte Steuersequenz; das interessiert nur beim Debuggen.
        QUIET.setLevel(Level.SEVERE);
        PDF.setLevel(Level.SEVERE);
        PTY.setLevel(Level.WARNING);
        GimbalApp.launch(GimbalApp.class, args);
    }
}
