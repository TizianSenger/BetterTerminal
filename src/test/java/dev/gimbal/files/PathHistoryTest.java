package dev.gimbal.files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Der Ordnerverlauf: speichern und wieder laden, kaputte Dateien und Eintraege, Obergrenze. */
class PathHistoryTest {
    @TempDir
    Path dir;

    @Test
    void savesAndLoadsAgain() throws Exception {
        Path file = dir.resolve("directories.json");
        PathHistory h = new PathHistory(file, p -> true);
        h.visit(dir.resolve("a"));
        h.visit(dir.resolve("a"));
        h.visit(dir.resolve("b"));
        h.save();
        PathHistory again = new PathHistory(file, p -> true);
        assertEquals(dir.resolve("a"), again.ranked(5).get(0), "oefter besucht zuerst");
        assertEquals(2, again.latest(5).size());
        assertTrue(again.lastVisit(dir.resolve("b")) > 0);
        assertEquals(0, again.lastVisit(dir.resolve("nie")));
    }

    @Test
    void brokenFilesAndEntriesAreSkipped() throws Exception {
        Path broken = Files.writeString(dir.resolve("kaputt.json"), "{ kein json");
        assertTrue(new PathHistory(broken, p -> true).ranked(5).isEmpty());
        Path odd = Files.writeString(dir.resolve("seltsam.json"),
                "{\"C:\\\\gut\":{\"count\":1,\"lastVisit\":1},\"a\\u0000b\":{\"count\":1,\"lastVisit\":1},\"leer\":null}");
        PathHistory h = new PathHistory(odd, p -> true);
        assertEquals(1, h.ranked(5).size(), "nur der gueltige Pfad: " + h.ranked(5));
        // Speichern an einen Ort, den es nicht geben kann, meldet nur
        PathHistory nowhere = new PathHistory(dir.resolve("datei.txt").resolve("drin.json"), p -> true);
        Files.writeString(dir.resolve("datei.txt"), "x");
        nowhere.visit(dir);
        nowhere.save();
    }

    @Test
    void keepsAtMostFourHundred() {
        PathHistory h = new PathHistory(dir.resolve("viele.json"), p -> true);
        for (int i = 0; i < 420; i++) h.visit(dir.resolve("ordner" + i));
        assertEquals(400, h.latest(1000).size());
    }
}
