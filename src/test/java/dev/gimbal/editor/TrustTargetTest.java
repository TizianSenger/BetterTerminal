package dev.gimbal.editor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Die Frage nach dem Vertrauen nennt das Repository, nicht den Unterordner, in dem die Datei liegt. */
class TrustTargetTest {
    @TempDir
    Path dir;

    @Test
    void asksForTheRepositoryNotTheSubfolder() throws Exception {
        Path repo = Files.createDirectories(dir.resolve("app/.git")).getParent();
        Path src = Files.createDirectories(repo.resolve("src"));
        assertEquals(repo, LanguageSupportView.trustedAs(src));
        Path loose = Files.createDirectories(dir.resolve("lose"));
        assertEquals(loose, LanguageSupportView.trustedAs(loose), "ohne Repository der Ordner selbst");
    }
}
