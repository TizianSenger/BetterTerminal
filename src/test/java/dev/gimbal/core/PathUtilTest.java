package dev.gimbal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PathUtilTest {
    @TempDir
    Path dir;

    private List<String> names() throws Exception {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).toList();
        }
    }

    /** Unter Windows taete Files.move hier still nichts. */
    @Test
    void renamesWhenOnlyTheCaseChanges() throws Exception {
        Path small = Files.writeString(dir.resolve("readme.md"), "Inhalt");
        PathUtil.rename(small, dir.resolve("README.md"));
        assertEquals(List.of("README.md"), names());
        assertEquals("Inhalt", Files.readString(dir.resolve("README.md")));
    }

    @Test
    void renamesFoldersAndFilesAsUsual() throws Exception {
        Path folder = Files.createDirectory(dir.resolve("alt"));
        Files.writeString(folder.resolve("a.txt"), "a");
        PathUtil.rename(folder, dir.resolve("neu"));
        assertEquals(List.of("neu"), names());
        assertTrue(Files.isRegularFile(dir.resolve("neu").resolve("a.txt")));
        Files.writeString(dir.resolve("b.txt"), "b");
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> PathUtil.rename(dir.resolve("b.txt"), dir.resolve("neu")));
    }
}
