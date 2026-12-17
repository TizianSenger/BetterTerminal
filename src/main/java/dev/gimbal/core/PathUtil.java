package dev.gimbal.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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

    /** Legt den Ordner an, in dem die Datei liegen soll. */
    public static void createParents(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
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
}
