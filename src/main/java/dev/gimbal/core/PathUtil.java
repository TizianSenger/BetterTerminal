package dev.gimbal.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Kleine Helfer fuer Pfade, die auch mit Laufwerkswurzeln wie C:\ zurechtkommen. */
public final class PathUtil {
    private PathUtil() {}

    /**
     * Benutzerordner, Temp-Ordner und Laufwerke sind nie ein Projekt, auch wenn dort eine vergessene package.json
     * liegt. Sonst wuerde ein Sprachserver alles darunter durchsuchen.
     */
    public static boolean neverAProject(Path dir) {
        return dir.getParent() == null || dir.equals(Path.of(System.getProperty("user.home")))
                || dir.equals(Path.of(System.getProperty("java.io.tmpdir")));
    }

    /**
     * Zeigt der Pfad auf einen anderen Rechner als der Ordner? Windows meldet sich dort schon beim Nachsehen, ob es die
     * Datei gibt, mit dem Konto des Nutzers an. Pfade aus fremdem Text duerfen das nicht ausloesen.
     */
    public static boolean otherComputer(Path p, Path folder) {
        Path root = p.getRoot();
        // WSL liegt auf diesem Rechner, auch wenn der Pfad wie eine Freigabe aussieht
        if (root != null && root.toString().toLowerCase(java.util.Locale.ROOT).matches("\\\\\\\\(wsl\\.localhost|wsl\\$)\\\\.*")) return false;
        return root != null && root.toString().startsWith("\\\\") && !root.equals(folder.toAbsolutePath().getRoot());
    }

    /** Legt den Ordner an, in dem die Datei liegen soll. */
    public static void createParents(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
    }

    /** Loescht einen eigenen Arbeitsordner samt Inhalt; was sich nicht loeschen laesst, bleibt. */
    public static void deleteTree(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        } catch (IOException e) {
            Logger.getLogger(PathUtil.class.getName()).log(Level.FINE, "Nicht geloescht: " + dir, e);
        }
    }

    /** Liegt p in folder (oder ist es)? Unter Windows ohne Ruecksicht auf Gross- und Kleinschreibung, wie das Dateisystem. */
    public static boolean startsWith(Path p, Path folder) {
        if (p.startsWith(folder)) return true;
        if (java.io.File.separatorChar != '\\') return false;
        String a = p.toString().toLowerCase(java.util.Locale.ROOT);
        String b = folder.toString().toLowerCase(java.util.Locale.ROOT);
        if (b.endsWith("\\")) return a.startsWith(b);
        return a.equals(b) || a.startsWith(b + "\\");
    }

    /** Der Ordner selbst, sonst der, in dem die Datei liegt. */
    public static Path folderOf(Path p) {
        if (Files.isDirectory(p)) return p;
        Path parent = p.toAbsolutePath().getParent();
        return parent == null ? p : parent;
    }

    /** Name des uebergeordneten Ordners, leer bei einer Wurzel. */
    public static String parentName(Path p) {
        Path parent = p.getParent();
        return parent == null ? "" : Texts.name(parent);
    }

    /**
     * Benennt um oder verschiebt. Unter Windows ist {@code readme.md} dieselbe Datei wie {@code README.md}, und
     * {@link Files#move} tut dann still gar nichts; nur die Schreibweise zu aendern geht deshalb ueber einen Zwischennamen.
     */
    public static void rename(Path from, Path to) throws IOException {
        boolean onlyCase = Files.exists(to) && Files.isSameFile(from, to) && !from.getFileName().toString().equals(to.getFileName().toString());
        if (!onlyCase) {
            Files.move(from, to);
            return;
        }
        Path between = from.resolveSibling(".gimbal-rename-" + System.nanoTime());
        Files.move(from, between);
        try {
            Files.move(between, to);
        } catch (IOException e) {
            Files.move(between, from); // lieber der alte Name als eine Datei, die keiner findet
            throw e;
        }
    }
}
