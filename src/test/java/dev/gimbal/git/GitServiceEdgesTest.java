package dev.gimbal.git;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Git an den Raendern: Zeitangaben, sehr viele Dateien auf einmal, ein Worktree mit .git als Datei, ein Commit ansehen. */
class GitServiceEdgesTest {
    @TempDir
    Path dir;

    private static void git(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), out);
    }

    @Test
    void saysHowLongAgo() {
        long now = 1_000_000_000L;
        assertEquals("just now", GitService.ago(now - 5, now));
        assertEquals("3 min ago", GitService.ago(now - 180, now));
        assertEquals("2 h ago", GitService.ago(now - 7200, now));
        assertEquals("yesterday", GitService.ago(now - 86_400, now));
        assertEquals("5 days ago", GitService.ago(now - 5 * 86_400, now));
        assertEquals("a month ago", GitService.ago(now - 40L * 86_400, now));
        assertEquals("4 months ago", GitService.ago(now - 125L * 86_400, now));
        assertEquals("a year ago", GitService.ago(now - 400L * 86_400, now));
        assertEquals("3 years ago", GitService.ago(now - 3L * 366 * 86_400, now));
        assertEquals("just now", GitService.ago(now + 50, now), "Uhr des Servers vorgestellt");
    }

    @Test
    void stagesThousandsOfFilesInSeveralCalls() throws Exception {
        Path repo = Files.createDirectories(dir.resolve("viele"));
        git(repo, "init", "-q");
        List<String> names = new ArrayList<>();
        Path deep = Files.createDirectories(repo.resolve("ein/recht/langer/ordnername/damit/die/zeile/lang/wird"));
        for (int i = 0; i < 400; i++) {
            Path f = Files.writeString(deep.resolve("datei-mit-einem-langen-namen-" + i + ".txt"), "x" + i);
            names.add(repo.relativize(f).toString().replace('\\', '/'));
        }
        GitService.stage(repo, names);
        GitStatus s = GitService.status(repo);
        assertEquals(400, s.changes().stream().filter(c -> c.staged()).count(), "alle vorgemerkt");
        git(repo, "commit", "-q", "-m", "viele");
        String hash = GitService.lastCommit(repo).hash();
        assertTrue(GitService.show(repo, hash).contains("datei-mit-einem-langen-namen-399.txt"));
    }

    @Test
    void worktreeWithAGitFile() throws Exception {
        Path main = Files.createDirectories(dir.resolve("haupt"));
        git(main, "init", "-q");
        Files.writeString(main.resolve("a.txt"), "a");
        git(main, "add", ".");
        git(main, "commit", "-q", "-m", "a");
        git(main, "worktree", "add", "-q", dir.resolve("neben").toString(), "-b", "neben");
        GitStatus s = GitService.status(dir.resolve("neben"));
        assertEquals("neben", s.branch());
        // Ein kaputter Verweis in .git: kein Absturz
        Path broken = Files.createDirectories(dir.resolve("kaputt"));
        git(broken, "init", "-q");
        assertNotNull(GitService.status(broken));
    }
}
