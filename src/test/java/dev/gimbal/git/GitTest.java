package dev.gimbal.git;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GitTest {
    @TempDir
    Path dir;
    Path repo;

    @BeforeEach
    void setUp() throws Exception {
        git(dir, "init", "-q", "--bare", "-b", "main", "server.git");
        repo = cloneRepo("repo");
        Files.writeString(repo.resolve("a.txt"), "eins\n");
        Files.writeString(repo.resolve("b.txt"), "eins\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-qm", "start");
    }

    private Path cloneRepo(String name) throws Exception {
        git(dir, "clone", "-q", "server.git", name);
        Path p = dir.resolve(name);
        git(p, "config", "user.name", "Test");
        git(p, "config", "user.email", "test@example.invalid");
        git(p, "config", "commit.gpgsign", "false");
        return p;
    }

    private static void git(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), out);
    }

    @Test
    void countsLocalCommitsWithoutUpstream() throws IOException {
        GitStatus s = GitService.status(repo);
        assertEquals("main", s.branch());
        assertFalse(s.hasUpstream());
        assertEquals(1, s.localCommits());
        assertTrue(s.changes().isEmpty());
    }

    @Test
    void separatesStagedUnstagedAndNew() throws IOException {
        Files.writeString(repo.resolve("a.txt"), "zwei\n");
        Files.writeString(repo.resolve("b.txt"), "zwei\n");
        Files.writeString(repo.resolve("Grüße [1] mit Leerzeichen.txt"), "neu");
        GitService.stage(repo, List.of("b.txt"));
        Files.writeString(repo.resolve("b.txt"), "drei\n");

        GitStatus s = GitService.status(repo);
        assertEquals(List.of("b.txt"), s.staged().stream().map(GitStatus.Change::path).toList());
        assertEquals(List.of("a.txt", "b.txt"), s.unstaged().stream().map(GitStatus.Change::path).toList());
        assertEquals("Grüße [1] mit Leerzeichen.txt", s.untracked().get(0).path());

        // Sonderzeichen duerfen nicht als Muster gelten
        GitService.stage(repo, List.of("Grüße [1] mit Leerzeichen.txt"));
        assertEquals(2, GitService.status(repo).staged().size());
        GitService.unstage(repo, List.of("Grüße [1] mit Leerzeichen.txt", "b.txt"));
        assertTrue(GitService.status(repo).staged().isEmpty());
    }

    @Test
    void quietFetchAvoidsRepositoriesThatCouldRunPrograms() throws Exception {
        assertTrue(GitService.harmless(repo), "gewoehnlicher Klon");
        for (String key : new String[]{"core.sshCommand", "remote.origin.uploadpack", "credential.helper", "include.path"}) {
            git(repo, "config", key, "boese");
            assertFalse(GitService.harmless(repo), key);
            git(repo, "config", "--unset", key);
        }
        assertTrue(GitService.harmless(repo));
        Files.writeString(Files.createDirectories(repo.resolve(".git/hooks")).resolve("reference-transaction"), "#!/bin/sh\n");
        assertFalse(GitService.harmless(repo), "Hook, der beim Abrufen laeuft");
        git(repo, "config", "core.hooksPath", ".husky");
        assertTrue(GitService.harmless(repo), "Husky ist ueblich und stoert nicht");
        Files.writeString(Files.createDirectories(repo.resolve(".husky")).resolve("reference-transaction"), "#!/bin/sh\n");
        assertFalse(GitService.harmless(repo), "Hook im umgebogenen Ordner");
    }

    @Test
    void readsRenames() throws Exception {
        git(repo, "mv", "a.txt", "umbenannt.txt");
        GitStatus.Change c = GitService.status(repo).staged().get(0);
        assertEquals("umbenannt.txt", c.path());
        assertEquals("a.txt", c.originalPath());
        assertEquals('R', c.index());
    }

    @Test
    void showsIncomingAndLocalAfterFetch() throws Exception {
        GitService.push(repo, false);
        Path other = cloneRepo("other");
        Files.writeString(other.resolve("c.txt"), "c");
        git(other, "add", "-A");
        git(other, "commit", "-qm", "vom Server");
        git(other, "push", "-q");

        Files.writeString(repo.resolve("d.txt"), "d");
        GitService.stage(repo, List.of("d.txt"));
        GitService.commit(repo, "Nachricht mit \"Anführung\" und\n\nzweitem Absatz");
        GitService.quietFetch(repo);

        GitStatus s = GitService.status(repo);
        assertEquals("origin/main", s.upstream());
        assertEquals(1, s.localCommits());
        assertEquals(1, s.incomingCommits());
        assertEquals("vom Server", GitService.incoming(repo, 5).get(0).subject());
        List<GitService.Commit> log = GitService.log(repo, 5);
        assertEquals("Nachricht mit \"Anführung\" und", log.get(0).subject());
        assertFalse(log.get(0).pushed());
        assertTrue(log.get(1).pushed());
    }

    @Test
    void detectsConflictAndMerge() throws Exception {
        GitService.createBranch(repo, "seite");
        Files.writeString(repo.resolve("a.txt"), "seite\n");
        git(repo, "commit", "-qam", "seite");
        GitService.switchTo(repo, "main");
        Files.writeString(repo.resolve("a.txt"), "main\n");
        git(repo, "commit", "-qam", "main");
        new ProcessBuilder("git", "merge", "seite").directory(repo.toFile()).start().waitFor();

        GitStatus s = GitService.status(repo);
        assertEquals("Merge", s.operation());
        assertEquals("a.txt", s.conflicts().get(0).path());
        assertTrue(GitService.branches(repo).containsAll(List.of("main", "seite")));
    }

    @Test
    void reportsGitErrorsInPlainText() {
        GitService.GitException e = assertThrows(GitService.GitException.class, () -> GitService.switchTo(repo, "gibtsnicht"));
        assertTrue(e.getMessage().contains("gibtsnicht"));
    }

    @Test
    void diffsNewAndChangedFiles() throws IOException {
        Files.writeString(repo.resolve("a.txt"), "zwei\n");
        Files.writeString(repo.resolve("neu.txt"), "hallo\n");
        GitStatus s = GitService.status(repo);
        assertTrue(GitService.diff(repo, s.unstaged().get(0), false).contains("+zwei"));
        assertTrue(GitService.diff(repo, s.untracked().get(0), false).contains("+hallo"));
    }

    @Test
    void formatsAge() {
        assertEquals("just now", GitService.ago(100, 130));
        assertEquals("5 min ago", GitService.ago(0, 300));
        assertEquals("3 days ago", GitService.ago(0, 3 * 86_400));
        assertEquals("11 months ago", GitService.ago(0, 340 * 86_400));
    }
}
