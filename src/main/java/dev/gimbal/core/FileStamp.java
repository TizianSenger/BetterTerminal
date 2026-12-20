package dev.gimbal.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;

/** Stand einer Datei auf der Platte, um Aenderungen von aussen zu bemerken. Alles hier blockiert, also im Hintergrund. */
public record FileStamp(FileTime modified, long size) {
    /** So lange muss eine geaenderte Datei gleich bleiben, bevor sie als fertig geschrieben gilt. */
    static final long SETTLE_MS = 300;

    public static FileStamp of(Path file) throws IOException {
        BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
        return new FileStamp(a.lastModifiedTime(), a.size());
    }

    /**
     * Der neue Stand, wenn sich die Datei geaendert hat und fertig geschrieben scheint; sonst null. Wer gerade einen
     * Bericht erzeugt, schreibt oft in mehreren Schritten: Eine halbe Datei soll nicht geladen werden.
     */
    public static FileStamp changed(Path file, FileStamp known) throws IOException, InterruptedException {
        if (known == null || !Files.isRegularFile(file)) return null;
        FileStamp now = of(file);
        if (now.equals(known)) return null;
        Thread.sleep(SETTLE_MS);
        FileStamp later = of(file);
        return later.equals(now) && later.size() > 0 ? later : null;
    }
}
