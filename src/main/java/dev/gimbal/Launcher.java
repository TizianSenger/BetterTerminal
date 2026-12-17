package dev.gimbal;

import dev.gimbal.core.AppDirs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Startpunkt. Bewusst keine Unterklasse von {@code Application}: So laesst sich die App mit
 * JavaFX auf dem normalen Classpath starten.
 */
@SuppressWarnings("PMD.MoreThanOneLogger") // die Logger werden nur gehalten, damit ihre Stufe gilt
public final class Launcher {
    // Als Felder halten, sonst raeumt die GC die Logger samt Einstellung weg.
    private static final Logger QUIET = Logger.getLogger("com.jediterm");
    private static final Logger PDF = Logger.getLogger("org.apache");
    private static final Logger ROOT = Logger.getLogger("");
    private static final Logger PTY = Logger.getLogger("com.pty4j");

    private Launcher() {}

    /** Die fertige App hat kein Konsolenfenster; ohne Datei gingen Fehlermeldungen verloren. */
    private static void logToFile() {
        try {
            Path folder = AppDirs.standard().logs();
            Files.createDirectories(folder);
            FileHandler file = new FileHandler(folder.toString().replace("%", "%%") + "/gimbal-%g.log", 1_000_000, 2, true);
            file.setFormatter(new SimpleFormatter());
            file.setEncoding("UTF-8");
            ROOT.addHandler(file);
        } catch (IOException | RuntimeException e) {
            Logger.getLogger(Launcher.class.getName()).log(Level.WARNING, "Kein Protokoll moeglich", e);
        }
    }

    public static void main(String[] args) {
        // Die Bibliotheken melden jede unbekannte Steuersequenz; das interessiert nur beim Debuggen.
        QUIET.setLevel(Level.SEVERE);
        PDF.setLevel(Level.SEVERE);
        PTY.setLevel(Level.WARNING);
        logToFile();
        GimbalApp.launch(GimbalApp.class, args);
    }
}
