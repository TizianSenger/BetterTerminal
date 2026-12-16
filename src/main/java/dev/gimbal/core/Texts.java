package dev.gimbal.core;

import java.nio.file.Path;

/** Kleine Textbausteine fuer die Oberflaeche. */
public final class Texts {
    private Texts() {}

    /** Fehlertext, der nie leer ist. */
    public static String message(Throwable t) {
        return t.getMessage() == null || t.getMessage().isBlank() ? t.getClass().getSimpleName() : t.getMessage();
    }

    /** Letzter Teil eines Pfads; bei einem Laufwerk wie C:\ der ganze Pfad. */
    public static String name(Path p) {
        Path name = p.getFileName();
        return name == null ? p.toString() : name.toString();
    }

    public static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).stripTrailing() + " …";
    }

    /** "1 Datei", "3 Dateien". */
    public static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
