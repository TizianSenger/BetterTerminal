package dev.gimbal.ui;

import dev.gimbal.git.GitStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Vorschlaege beim Anlegen einer Projektgruppe, alle Repositorys holen, Git-Stand auf der Kachel. */
class GroupCommandsTest {
    @TempDir
    Path dir;

    @Test
    void namesTheGroupAfterTheCommonFolderAndPutsTheFileThere() {
        Path work = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().resolve("work").resolve("shop");
        List<Path> folders = List.of(work.resolve("frontend"), work.resolve("backend"));
        assertEquals("shop", GroupCommands.suggestName(folders));
        assertEquals(work.resolve("my-shop-2.gimbal.json"), GroupCommands.fileFor(folders, "My Shop 2!"));
        assertEquals(work.resolve("project.gimbal.json"), GroupCommands.fileFor(folders, "???"));
    }

    private static void git(Path in, String... args) throws Exception {
        List<String> c = new java.util.ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), String.join(" ", args) + ": " + out);
    }

    @Test
    void pullsEveryRepositoryAndKeepsGoingAfterAFailure() throws Exception {
        Path origin = Files.createDirectories(dir.resolve("origin.git"));
        git(origin, "init", "--bare", "-q");
        git(dir, "clone", "-q", origin.toString(), "front");
        git(dir, "clone", "-q", origin.toString(), "other");
        Path front = dir.resolve("front");
        Path other = dir.resolve("other");
        Files.writeString(other.resolve("neu.txt"), "neu\n");
        git(other, "add", ".");
        git(other, "commit", "-q", "-m", "neu");
        git(other, "push", "-q", "origin", "HEAD:main");
        git(front, "fetch", "-q");
        git(front, "checkout", "-q", "-B", "main", "--track", "origin/main");
        Files.writeString(other.resolve("neu.txt"), "neuer\n");
        git(other, "commit", "-q", "-am", "neuer");
        git(other, "push", "-q", "origin", "HEAD:main");
        // Ein Repository mit kaputtem Remote und ein Ordner ganz ohne Git
        Path broken = Files.createDirectories(dir.resolve("broken"));
        git(broken, "init", "-q");
        git(broken, "remote", "add", "origin", dir.resolve("gibt-es-nicht").toString());
        Path plain = Files.createDirectories(dir.resolve("plain"));

        GroupCommands.PullResult r = GroupCommands.pull(List.of(broken, front, plain));
        assertEquals(List.of("front"), r.pulled());
        assertEquals(List.of("broken"), List.copyOf(r.failed().keySet()));
        assertEquals("neuer\n", Files.readString(front.resolve("neu.txt")).replace("\r\n", "\n"));
    }

    private static GitStatus status(String root, String branch, int changes) {
        List<GitStatus.Change> list = new java.util.ArrayList<>();
        for (int i = 0; i < changes; i++) list.add(new GitStatus.Change("f" + i, "", '.', 'M', GitStatus.Kind.TRACKED));
        return new GitStatus(Path.of(root), "abc", branch, false, "", 0, 0, 0, "", list);
    }

    @Test
    void groupTileShowsEveryRepository() {
        List<GitStatus> same = List.of(status("frontend", "main", 0), status("backend", "main", 2));
        assertEquals("main", SpaceRail.groupLabel(same));
        List<GitStatus> mixed = List.of(status("frontend", "feature/login", 0), status("backend", "main", 0));
        assertEquals("2 repos", SpaceRail.groupLabel(mixed));
        String tip = SpaceRail.describeAll(same);
        assertEquals("frontend: Branch main · clean\nbackend: Branch main · 2 changes", tip);
    }
}
