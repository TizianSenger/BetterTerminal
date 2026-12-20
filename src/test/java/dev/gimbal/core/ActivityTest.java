package dev.gimbal.core;

import dev.gimbal.Fx;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/** Was Gimbal von sich aus tut, und die kleinen Helfer fuer die Platte. */
class ActivityTest {
    @TempDir
    Path dir;

    @Test
    void runningWorkStaysVisibleUntilItIsDone() throws Exception {
        Fx.start();
        Fx.run(() -> {
            Activity a = new Activity();
            Activity.Task java = a.start("Starting Java language server …");
            a.note("Reloaded report.pdf");
            assertEquals("Reloaded report.pdf", a.latestProperty().get().text());
            Activity.Task python = a.start("Starting Python language server …");
            java.done("Started Java language server");
            // Python laeuft noch, also bleibt das sichtbar
            assertEquals("Starting Python language server …", a.latestProperty().get().text());
            python.failed("Python language server could not start");
            assertTrue(a.latestProperty().get().failed());
            python.done("zu spaet"); // doppelt abschliessen aendert nichts
            assertEquals("Python language server could not start", a.recent().get(0).text());
            assertEquals("Started Java language server", a.recent().get(2).text());
            assertFalse(a.recent().get(2).running());
            for (int i = 0; i < Activity.KEEP + 10; i++) a.note("n" + i);
            assertEquals(Activity.KEEP, a.recent().size(), "der Verlauf waechst nicht ohne Ende");
        });
    }

    @Test
    void notesFromOtherThreadsArrive() throws Exception {
        Fx.start();
        Activity a = new Activity();
        CompletableFuture.runAsync(() -> a.note("from the background")).get();
        Fx.await("Eintrag", 5, () -> !a.recent().isEmpty());
        assertEquals("from the background", Fx.get(() -> a.recent().get(0).text()));
    }

    @Test
    void stampNoticesOnlyFinishedChanges() throws Exception {
        Path f = Files.writeString(dir.resolve("bericht.pdf"), "eins");
        FileStamp first = FileStamp.of(f);
        assertNull(FileStamp.changed(f, first), "unveraendert");
        Files.writeString(f, "zwei, laenger");
        FileStamp now = FileStamp.changed(f, first);
        assertNotNull(now);
        assertEquals(13, now.size());
        Files.writeString(f, "");
        assertNull(FileStamp.changed(f, now), "leer: wohl noch nicht fertig geschrieben");
        assertNull(FileStamp.changed(dir.resolve("fehlt"), now));
        assertNull(FileStamp.changed(f, null));
    }

    @Test
    void diskCheckTellsFileFolderAndMissing() throws Exception {
        Path f = Files.writeString(dir.resolve("a.txt"), "x");
        assertEquals(DiskCheck.Kind.FILE, DiskCheck.quick(DiskCheck.ask(f), 5000));
        assertEquals(DiskCheck.Kind.DIRECTORY, DiskCheck.quick(DiskCheck.ask(dir), 5000));
        assertEquals(DiskCheck.Kind.MISSING, DiskCheck.quick(DiskCheck.ask(dir.resolve("nix")), 5000));
        // Antwortet die Platte nicht rechtzeitig, kommt null zurueck und die Frage laeuft weiter
        CompletableFuture<DiskCheck.Kind> never = new CompletableFuture<>();
        assertNull(DiskCheck.quick(never, 10));
        assertEquals(dir.getRoot().toString(), DiskCheck.drive(f));
    }
}
