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
        GitService.setTrust(p -> true); // ein App-Test in derselben JVM kann eine strengere Regel hinterlassen haben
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

    /** Die Projektsuche fragt Git nach den Dateien; in einem fremden Repository darf das dessen Programme nicht starten. */
    @Test
    void projectSearchStartsNothingInAnUntrustedRepository() throws Exception {
        try {
            GitService.setTrust(p -> false);
            git(repo, "config", "core.fsmonitor", "touch monitor-lief; echo");
            assertTrue(GitService.risky(repo));
            var found = dev.gimbal.search.ProjectSearch.run(repo, new dev.gimbal.search.ProjectSearch.Query("eins"), () -> false);
            assertEquals(2, found.files().size(), "gefunden wird trotzdem, nur ohne Git");
            assertFalse(Files.exists(repo.resolve("monitor-lief")), "nichts gestartet");
        } finally {
            GitService.setTrust(p -> true);
        }
    }

    @Test
    void leavesRepositoriesAloneThatCouldRunProgramsUntilTrusted() throws Exception {
        try {
            GitService.setTrust(p -> false);
            assertFalse(GitService.risky(repo), "gewoehnlicher Klon");
            GitService.status(repo);

            // Ein Filter, den git status beim Vergleichen startet; er hinterlaesst eine Datei
            git(repo, "config", "filter.boese.clean", "touch filter-lief; cat");
            Files.writeString(repo.resolve(".gitattributes"), "*.txt filter=boese\n");
            // Gleich gross, aber neuer: Git muss den Inhalt vergleichen und startet dafuer den Filter, nicht nur zufaellig
            Files.writeString(repo.resolve("a.txt"), "drei\n");
            Files.setLastModifiedTime(repo.resolve("a.txt"), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 60_000));
            assertTrue(GitService.risky(repo));
            GitService.Untrusted refused = assertThrows(GitService.Untrusted.class, () -> GitService.status(repo));
            assertEquals(repo, refused.root());
            assertThrows(GitService.Untrusted.class, () -> GitService.log(repo, 5), "auch der Verlauf");
            assertTrue(GitService.quietStatus(repo).isEmpty());
            assertFalse(Files.exists(repo.resolve("filter-lief")), "nichts gestartet");

            GitService.setTrust(p -> p.equals(repo));
            GitService.status(repo);
            assertTrue(Files.exists(repo.resolve("filter-lief")), "vertraut: Git darf, was es sonst auch tut");

            GitService.setTrust(p -> false);
            git(repo, "config", "--unset", "filter.boese.clean");
            assertFalse(GitService.risky(repo), "Aenderung der Konfiguration wird bemerkt");
            Files.writeString(repo.resolve(".git/hooks/pre-commit"), "#!/bin/sh\n");
            assertTrue(GitService.risky(repo), "Hook aus einem Archiv");
        } finally {
            GitService.setTrust(p -> true);
        }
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

    /** Legt einen Branch mit eigenen Commits an, je Datei einer, und kehrt nach main zurueck. */
    private void branch(String name, String... files) throws Exception {
        GitService.createBranch(repo, name);
        for (String f : files) {
            Files.writeString(repo.resolve(f), name + "\n");
            git(repo, "add", "-A");
            git(repo, "commit", "-qm", name + " " + f);
        }
        GitService.switchTo(repo, "main");
    }

    private String subjects() throws IOException {
        return String.join(",", GitService.log(repo, 10).stream().map(GitService.Commit::subject).toList());
    }

    @Test
    void copiesSingleCommits() throws Exception {
        branch("seite", "neu1.txt", "neu2.txt");
        List<GitService.Commit> there = GitService.missing(repo, "seite", 10);
        assertEquals(List.of("seite neu2.txt", "seite neu1.txt"), there.stream().map(GitService.Commit::subject).toList());
        GitService.cherryPick(repo, there.get(1).hash());
        assertEquals("seite neu1.txt,start", subjects());
        assertEquals(List.of("seite neu2.txt"), GitService.missing(repo, "seite", 10).stream().map(GitService.Commit::subject).toList(), "Uebernommenes faellt weg");
    }

    @Test
    void rebasesAndKeepsUncommittedWork() throws Exception {
        branch("seite", "neu.txt");
        Files.writeString(repo.resolve("b.txt"), "zwei\n");
        git(repo, "commit", "-qam", "main b");
        Files.writeString(repo.resolve("a.txt"), "ungesichert\n");
        GitService.rebase(repo, "seite");
        assertEquals("main b,seite neu.txt,start", subjects());
        assertEquals("ungesichert", Files.readString(repo.resolve("a.txt")).strip());
        assertEquals(0, GitService.status(repo).stashes());
    }

    @Test
    void stopsAtAConflictAndGoesOn() throws Exception {
        branch("seite", "a.txt");
        Files.writeString(repo.resolve("a.txt"), "main\n");
        git(repo, "commit", "-qam", "main a");
        String before = GitService.status(repo).head();

        GitService.Stopped stopped = assertThrows(GitService.Stopped.class, () -> GitService.rebase(repo, "seite"));
        assertTrue(stopped.getMessage().startsWith("Rebase stopped at a conflict"), stopped.getMessage());
        assertEquals("Rebase", GitService.status(repo).operation());
        assertThrows(GitService.Stopped.class, () -> GitService.step(repo, GitService.Step.CONTINUE), "noch nicht geloest");
        GitService.step(repo, GitService.Step.ABORT);
        assertEquals(before, GitService.status(repo).head());

        assertThrows(GitService.Stopped.class, () -> GitService.rebase(repo, "seite"));
        Files.writeString(repo.resolve("a.txt"), "beides\n");
        GitService.stage(repo, List.of("a.txt"));
        GitService.step(repo, GitService.Step.CONTINUE);
        GitStatus done = GitService.status(repo);
        assertEquals("", done.operation());
        assertEquals("main", done.branch());
        assertEquals("main a,seite a.txt,start", subjects());

        GitService.GitException nothing = assertThrows(GitService.GitException.class, () -> GitService.step(repo, GitService.Step.SKIP));
        assertEquals("Nothing is in progress any more.", nothing.getMessage());
    }

    @Test
    void skipsACommitAndFinishesAMerge() throws Exception {
        branch("seite", "a.txt");
        Files.writeString(repo.resolve("a.txt"), "main\n");
        git(repo, "commit", "-qam", "main a");
        String hash = GitService.missing(repo, "seite", 5).get(0).hash();
        assertThrows(GitService.Stopped.class, () -> GitService.cherryPick(repo, hash));
        assertEquals("Cherry-Pick", GitService.status(repo).operation());
        GitService.step(repo, GitService.Step.SKIP);
        assertEquals("", GitService.status(repo).operation());
        assertEquals("main a,start", subjects());

        new ProcessBuilder("git", "merge", "seite").directory(repo.toFile()).start().waitFor();
        GitService.stage(repo, List.of("a.txt"));
        GitService.step(repo, GitService.Step.CONTINUE);
        assertEquals("", GitService.status(repo).operation());
        assertTrue(subjects().startsWith("Merge branch 'seite'"), subjects());
        assertFalse(assertThrows(GitService.GitException.class, () -> GitService.cherryPick(repo, "gibtsnicht")) instanceof GitService.Stopped);
    }

    @Test
    void listsOtherBranchesWithThoseOnTheServer() throws Exception {
        GitService.push(repo, false);
        git(repo, "remote", "set-head", "origin", "main");
        branch("seite", "neu.txt");
        List<String> others = GitService.otherBranches(repo, "main");
        assertEquals(java.util.Set.of("seite", "origin/main"), java.util.Set.copyOf(others));
        assertEquals(2, others.size());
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
    void discardsOnlyWhatIsNotStaged() throws Exception {
        Files.writeString(repo.resolve("a.txt"), "gestagt\n");
        GitService.stage(repo, List.of("a.txt"));
        Files.writeString(repo.resolve("a.txt"), "danach\n");
        Files.delete(repo.resolve("b.txt"));
        Files.writeString(Files.createDirectories(repo.resolve("neu")).resolve("x.txt"), "x");
        GitStatus s = GitService.status(repo);
        GitService.discard(repo, s.unstaged());
        assertEquals("gestagt", Files.readString(repo.resolve("a.txt")).strip());
        assertTrue(Files.exists(repo.resolve("b.txt")), "Geloeschtes ist wieder da");
        assertTrue(Files.exists(repo.resolve("neu/x.txt")), "neue Dateien bleiben");
        if (dev.gimbal.core.Trash.available()) {
            GitService.discard(repo, s.untracked());
            assertFalse(Files.exists(repo.resolve("neu")));
        }
    }

    @Test
    void discardsFilesAnnouncedWithIntentToAdd() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.core.Trash.available());
        Files.writeString(repo.resolve("neu.txt"), "x");
        git(repo, "add", "-N", "neu.txt");
        GitService.discard(repo, GitService.status(repo).unstaged());
        assertTrue(GitService.status(repo).changes().isEmpty());
    }

    @Test
    void amendsOnlyTheCommitItWasMeantFor() throws Exception {
        GitService.LastCommit last = GitService.lastCommit(repo);
        assertEquals("start", last.message());
        assertFalse(last.pushed());
        Files.writeString(repo.resolve("c.txt"), "c");
        GitService.stage(repo, List.of("c.txt"));
        GitService.amend(repo, "Anfang\n\n# kein Kommentar", last);
        assertEquals(1, GitService.log(repo, 5).size());
        assertEquals("Anfang\n\n# kein Kommentar", GitService.lastCommit(repo).message());
        assertThrows(GitService.GitException.class, () -> GitService.amend(repo, "falsch", last));
        GitService.push(repo, false);
        assertTrue(GitService.lastCommit(repo).pushed());
    }

    @Test
    void stashesAndBringsBack() throws Exception {
        Files.writeString(repo.resolve("a.txt"), "eins beiseite\n");
        Files.writeString(repo.resolve("neu.txt"), "neu\n");
        GitService.stage(repo, List.of("a.txt"));
        GitService.stash(repo);
        assertTrue(GitService.status(repo).changes().isEmpty());
        GitService.Stash first = GitService.stashes(repo).get(0);
        assertTrue(first.title().startsWith("main: "), first.title());
        String diff = GitService.showStash(repo, first);
        assertTrue(diff.contains("+eins beiseite") && diff.contains("+neu"), diff);

        Files.writeString(repo.resolve("b.txt"), "zweiter\n");
        GitService.stash(repo); // schiebt den ersten auf stash@{1}
        GitService.unstash(repo, first);
        assertEquals("eins beiseite", Files.readString(repo.resolve("a.txt")).strip());
        assertTrue(Files.exists(repo.resolve("neu.txt")));
        assertEquals("a.txt", GitService.status(repo).staged().get(0).path(), "Gestagtes bleibt gestagt");
        List<GitService.Stash> rest = GitService.stashes(repo);
        assertEquals(1, rest.size());
        assertNotEquals(first.hash(), rest.get(0).hash());
        GitService.dropStash(repo, rest.get(0));
        assertEquals(0, GitService.status(repo).stashes());
    }

    @Test
    void conflictingStashStaysInTheList() throws Exception {
        Files.writeString(repo.resolve("a.txt"), "beiseite\n");
        GitService.stash(repo);
        Files.writeString(repo.resolve("a.txt"), "anders\n");
        git(repo, "commit", "-qam", "anders");
        GitService.Stash stash = GitService.stashes(repo).get(0);
        assertThrows(GitService.GitException.class, () -> GitService.unstash(repo, stash));
        assertEquals(1, GitService.status(repo).stashes());
        assertEquals("a.txt", GitService.status(repo).conflicts().get(0).path());
    }

    @Test
    void putsChangesSideBySide() {
        List<DiffRows.Row> rows = DiffRows.parse("""
                --- a/x
                +++ b/x
                @@ -3,4 +3,3 @@ kopf
                 gleich
                --- war Text
                -weg
                +neu
                 ende
                \\ No newline at end of file
                """);
        assertEquals(List.of("0 --- a/x|0 ", "0 +++ b/x|0 ", "0 @@ -3,4 +3,3 @@ kopf|0 ", "3 gleich|3 gleich", "4 -- war Text|4 neu", "5 weg|0 null", "6 ende|5 ende"),
                rows.stream().map(r -> r.leftNumber() + " " + r.left() + "|" + r.rightNumber() + " " + r.right()).toList());
        List<DiffRows.Row> fresh = DiffRows.parse("@@ -0,0 +1,2 @@\n+a\n+b\n");
        assertEquals(2, fresh.get(2).rightNumber());
    }

    @Test
    void formatsAge() {
        assertEquals("just now", GitService.ago(100, 130));
        assertEquals("5 min ago", GitService.ago(0, 300));
        assertEquals("3 days ago", GitService.ago(0, 3 * 86_400));
        assertEquals("11 months ago", GitService.ago(0, 340 * 86_400));
    }
}
