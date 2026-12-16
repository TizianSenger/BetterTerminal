package dev.nox.core;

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
        return p.getFileName() == null ? p.toString() : p.getFileName().toString();
    }

    public static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).stripTrailing() + " …";
    }

    /** "1 Datei", "3 Dateien". */
    public static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
