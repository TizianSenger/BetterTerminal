package dev.gimbal.editor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** Entwuerfe: sichern, wiederfinden, vergessen; kaputte und fremde Dateien im Ordner stoeren nicht. */
class DraftsTest {
    @TempDir
    Path dir;

    @Test
    void keepFindForget() throws Exception {
        Drafts d = new Drafts(dir.resolve("drafts"));
        Path file = dir.resolve("a.txt");
        d.keep(file, "ungespeichert", FileTime.from(Instant.parse("2026-12-22T10:00:00Z")));
        Drafts.Draft found = d.find(file).orElseThrow();
        assertEquals("ungespeichert", found.text());
        assertEquals(Instant.parse("2026-12-22T10:00:00Z"), found.base().toInstant());
        assertEquals(java.util.List.of(file), d.files());
        d.keep(file, "neu", null);
        assertNull(d.find(file).orElseThrow().base(), "die Datei gab es noch nicht");
        d.forget(file);
        assertTrue(d.find(file).isEmpty());
        d.close();
        d.keep(file, "nach dem Schliessen", null); // wird still uebergangen
    }

    @Test
    void oddFilesAreSkipped() throws Exception {
        Path folder = Files.createDirectories(dir.resolve("drafts"));
        Files.writeString(folder.resolve("kaputt.json"), "{ kein json");
        Files.writeString(folder.resolve("ohne-text.json"), "{\"path\":\"a.txt\"}");
        Files.writeString(folder.resolve("seltsam.json"), "{\"path\":\"a\\u0000b\",\"modified\":\"\",\"text\":\"x\"}");
        Files.writeString(folder.resolve("notiz.txt"), "keine json-Datei");
        Drafts d = new Drafts(folder);
        assertTrue(d.files().isEmpty());
        assertNull(new Drafts.Draft("a", "kein Datum", "x").base());
        assertTrue(new Drafts(dir.resolve("gibt-es-nicht")).files().isEmpty());
        // Sichern in einen Ordner, der eine Datei ist: nur eine Warnung
        Path blocked = Files.writeString(dir.resolve("block"), "x");
        Drafts nowhere = new Drafts(blocked);
        nowhere.keep(dir.resolve("b.txt"), "x", null);
        assertTrue(nowhere.find(dir.resolve("b.txt")).isEmpty());
        nowhere.close();
    }
}
