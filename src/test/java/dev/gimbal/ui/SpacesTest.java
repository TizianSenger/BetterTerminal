package dev.gimbal.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SpacesTest {
    @Test
    void describesTheRepositoryForTheTile() {
        var change = new dev.gimbal.git.GitStatus.Change("a", null, '.', 'M', dev.gimbal.git.GitStatus.Kind.TRACKED);
        var conflict = new dev.gimbal.git.GitStatus.Change("b", null, 'U', 'U', dev.gimbal.git.GitStatus.Kind.CONFLICT);
        assertEquals("Branch main · clean", SpaceRail.describe(new dev.gimbal.git.GitStatus(Path.of("x"), "", "main", false, "", 0, 0, 0, "", java.util.List.of())));
        assertEquals("Branch a/b · Merge in progress · 1 conflict · 2 changes · 2 to push · 1 to pull", SpaceRail.describe(
                new dev.gimbal.git.GitStatus(Path.of("x"), "", "a/b", false, "origin/b", 2, 1, 0, "Merge", java.util.List.of(change, conflict))));
        assertEquals("login", SpaceRail.shortBranch("feature/login"));
        assertEquals("main", SpaceRail.shortBranch("main"));
    }

    @Test
    void findsTheProjectBehindAFolder(@TempDir Path dir) throws Exception {
        Path repo = Files.createDirectories(dir.resolve("shop/.git")).getParent();
        Path deep = Files.createDirectories(repo.resolve("backend/src/main"));
        Files.writeString(repo.resolve("backend/pom.xml"), "<project/>");
        assertEquals(repo, Spaces.rootOf(deep), "das Repository gewinnt vor dem Maven-Modul darin");
        Path plain = Files.createDirectories(dir.resolve("web"));
        Files.writeString(plain.resolve("package.json"), "{}");
        assertEquals(plain, Spaces.rootOf(Files.createDirectories(plain.resolve("src"))));
        assertEquals(Spaces.HOME, Spaces.rootOf(Files.createDirectories(dir.resolve("lose"))));
        assertEquals(Spaces.HOME, Spaces.rootOf(null));
    }

    @Test
    void namesAndColors() {
        assertEquals("DA", Spaces.initials("demo-app"));
        assertEquals("GI", Spaces.initials("gimbal"));
        assertEquals("BT", Spaces.initials("BetterTerminal"));
        assertEquals("X", Spaces.initials("x"));
        assertEquals("Home", Spaces.name(Spaces.HOME));
    }
}
