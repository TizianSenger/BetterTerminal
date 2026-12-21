package dev.gimbal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Werkzeuge finden, auch wenn die IDE in einem anderen Ordner startet. */
class BundleTest {
    @Test
    void findsTheProjectAboveAnyFolder(@TempDir Path dir) throws Exception {
        Path project = Files.createDirectories(dir.resolve("projekt"));
        Path bundle = Files.createDirectories(project.resolve(".cache/bundle"));
        Path deep = Files.createDirectories(project.resolve("target/classes"));
        assertEquals(Optional.empty(), Bundle.project(deep), "ohne pom.xml ist es irgendein Ordner");
        Files.writeString(project.resolve("pom.xml"), "<project/>");
        assertEquals(Optional.of(bundle), Bundle.project(deep));
        assertEquals(Optional.of(bundle), Bundle.project(project));
        assertEquals(Optional.empty(), Bundle.project(dir));
    }
}
