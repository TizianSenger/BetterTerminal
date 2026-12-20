package dev.gimbal.ui;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Vorschlaege beim Anlegen einer Projektgruppe. */
class GroupCommandsTest {
    @Test
    void namesTheGroupAfterTheCommonFolderAndPutsTheFileThere() {
        Path work = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().resolve("work").resolve("shop");
        List<Path> folders = List.of(work.resolve("frontend"), work.resolve("backend"));
        assertEquals("shop", GroupCommands.suggestName(folders));
        assertEquals(work.resolve("my-shop-2.gimbal.json"), GroupCommands.fileFor(folders, "My Shop 2!"));
        assertEquals(work.resolve("project.gimbal.json"), GroupCommands.fileFor(folders, "???"));
    }
}
