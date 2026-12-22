package dev.gimbal;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Das Git-Panel mit echten Repositorys: Vertrauensfrage, Repository anlegen, Ergaenzen ohne Commit, Zeilen anklicken,
 * Verwerfen, Stash, Verlauf, Push an ein Repository auf der Platte und Branches.
 */
class GitPanelTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    private static void git(Path in, String... args) throws Exception {
        List<String> c = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
        c.addAll(List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor(), String.join(" ", args));
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static Node panel() {
        return app.window.lookup(".git-panel");
    }

    private static void showPanel(Path where) throws Exception {
        Fx.run(() -> {
            app.window.navigateTo(where);
            app.app.git.refresh();
            if (panel() == null || !panel().isVisible()) app.app.commands.run("git.panel");
        });
    }

    /** Nur im FX-Thread aufrufen. */
    private static Button button(String text) {
        return (Button) panel().lookupAll(".button").stream().filter(b -> b instanceof Button x && text.equals(x.getText()))
                .findFirst().orElseThrow(() -> new AssertionError(text + " fehlt: " + TestApp.text(panel())));
    }

    private static Node row(String text) throws Exception {
        Fx.await("Zeile " + text, 20, () -> panel().lookupAll(".file-row").stream().anyMatch(n -> TestApp.text(n).contains(text)));
        return Fx.get(() -> panel().lookupAll(".file-row").stream().filter(n -> TestApp.text(n).contains(text)).findFirst().orElseThrow());
    }

    private static void click(Node n, int clicks) throws Exception {
        Fx.run(() -> n.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, clicks,
                false, false, false, false, false, false, false, false, false, true, null)));
    }

    /** Der kleine Knopf in einer Zeile, etwa "Discard changes". */
    /** Nur im FX-Thread aufrufen. */
    private static Button rowAction(Node row, String tip) {
        return (Button) row.lookupAll(".row-action").stream().filter(b -> b instanceof Button x && x.getTooltip() != null
                && tip.equals(x.getTooltip().getText())).findFirst().orElseThrow(() -> new AssertionError(tip));
    }

    /** Die Zeile eines Stashs: die mit "Bring back". */
    private static Node stashRow() throws Exception {
        Fx.await("Stash", 20, () -> panel().lookupAll(".file-row").stream().anyMatch(GitPanelTest::isStash));
        return Fx.get(() -> panel().lookupAll(".file-row").stream().filter(GitPanelTest::isStash).findFirst().orElseThrow());
    }

    private static boolean isStash(Node row) {
        return row.lookupAll(".row-action").stream().anyMatch(b -> b instanceof Button x && x.getTooltip() != null && "Bring back".equals(x.getTooltip().getText()));
    }

    @Test
    void untrustedRepositoryAsksFirst() throws Exception {
        Path repo = Files.createDirectories(dir.toRealPath().resolve("fremd"));
        git(repo, "init", "-q");
        git(repo, "config", "core.fsmonitor", "irgendein-programm");
        Files.writeString(repo.resolve("a.txt"), "a\n");
        app.reset();
        showPanel(repo);
        Fx.await("Vertrauensfrage", 20, () -> panel() != null && TestApp.text(panel()).contains("Trust this repository?"));
        Fx.run(() -> button("Trust repository").fire());
        Fx.await("vertraut", 20, () -> app.app.git.status() != null && app.app.git.status().root().equals(repo));
        TestApp.assertNoErrors();
    }

    @Test
    void createsARepositoryAndCannotAmendNothing() throws Exception {
        Path plain = Files.createDirectories(dir.toRealPath().resolve("ohne-git"));
        Files.writeString(plain.resolve("x.txt"), "x\n");
        app.reset();
        showPanel(plain);
        Fx.await("kein Repository", 20, () -> panel() != null && TestApp.text(panel()).contains("No repository here"));
        app.answering(() -> button("Create repository").fire(), null, true);
        Fx.await("angelegt", 20, () -> Files.isDirectory(plain.resolve(".git")) && toasts().contains("Repository created"));
        Fx.await("Status da", 20, () -> app.app.git.status() != null && plain.equals(app.app.git.status().root()));
        CheckBox amend = Fx.get(() -> (CheckBox) panel().lookupAll(".check-box").stream().findFirst().orElseThrow());
        Fx.run(() -> {
            amend.setSelected(true);
            amend.fireEvent(new javafx.event.ActionEvent());
        });
        Fx.await("nichts zu ergaenzen", 10, () -> toasts().contains("There is no commit to amend yet"));
        assertFalse(Fx.get(amend::isSelected));
        TestApp.assertNoErrors();
    }

    @Test
    void rowsStashHistoryPushAndBranches() throws Exception {
        Path remote = Files.createDirectories(dir.toRealPath().resolve("server.git"));
        git(remote, "init", "-q", "--bare");
        Path repo = Files.createDirectories(dir.toRealPath().resolve("projekt"));
        git(repo, "init", "-q");
        Files.writeString(repo.resolve("a.txt"), "eins\n");
        Files.writeString(repo.resolve("b.txt"), "bee\n");
        git(repo, "add", ".");
        git(repo, "commit", "-q", "-m", "erster Stand");
        git(repo, "remote", "add", "origin", remote.toString());
        git(repo, "push", "-q", "-u", "origin", "main");
        Files.writeString(repo.resolve("a.txt"), "zwei\n");
        Files.writeString(repo.resolve("neu.txt"), "neu\n");
        app.reset();
        showPanel(repo);

        // Klick zeigt den Unterschied, Doppelklick oeffnet die Datei
        click(row("a.txt"), 1);
        Fx.await("Unterschied", 10, () -> app.active() instanceof dev.gimbal.git.DiffTab);
        click(row("a.txt"), 2);
        Fx.await("Datei offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().endsWith("a.txt"));
        app.reset();

        // Verwerfen: erst abgebrochen, dann wirklich; eine neue Datei wird geloescht
        Node changed = row("a.txt");
        app.answering(() -> fire(changed, "Discard changes"), null, false);
        assertEquals("zwei\n", Files.readString(repo.resolve("a.txt")).replace("\r\n", "\n"));
        app.answering(() -> fire(changed, "Discard changes"), null, true);
        Fx.await("verworfen", 20, () -> {
            try {
                return Files.readString(repo.resolve("a.txt")).replace("\r\n", "\n").equals("eins\n");
            } catch (java.io.IOException e) {
                return false;
            }
        });
        Node fresh = row("neu.txt");
        app.answering(() -> fire(fresh, "Discard changes"), null, true);
        Fx.await("neue Datei weg", 20, () -> !Files.exists(repo.resolve("neu.txt")));

        // Stash: anlegen, ansehen, zurueckholen; noch einer, dann loeschen
        Files.writeString(repo.resolve("b.txt"), "geaendert\n");
        Fx.run(() -> app.app.git.refresh());
        row("b.txt");
        Fx.run(() -> app.app.commands.run("git.stash"));
        Node stash = stashRow();
        click(stash, 1);
        Fx.await("Stash angesehen", 10, () -> app.active() instanceof dev.gimbal.git.DiffTab);
        Fx.run(() -> rowAction(stash, "Bring back").fire());
        Fx.await("zurueck", 20, () -> toasts().contains("Changes are back"));
        Fx.run(() -> app.app.git.refresh());
        row("b.txt");
        Fx.run(() -> app.app.commands.run("git.stash"));
        Node again = stashRow();
        app.answering(() -> fire(again, "Delete stash"), null, true);
        Fx.await("Stash geloescht", 20, () -> panel().lookupAll(".file-row").stream().noneMatch(GitPanelTest::isStash));

        // Verlauf: ein Commit oeffnet seinen Inhalt
        Files.writeString(repo.resolve("c.txt"), "cee\n");
        git(repo, "add", ".");
        git(repo, "commit", "-q", "-m", "zweiter Stand");
        Fx.run(() -> app.app.git.refresh());
        click(row("zweiter Stand"), 1);
        Fx.await("Commit angesehen", 10, () -> app.active() instanceof dev.gimbal.git.DiffTab);

        // Push an das Repository auf der Platte
        Fx.run(() -> app.app.commands.run("git.push"));
        Fx.await("gepusht", 30, () -> toasts().contains("Pushed"));

        // Neuer Branch und zurueck
        app.answering(() -> ((dev.gimbal.git.GitPanel) panel()).createBranch(), "neben", true);
        Fx.await("neuer Branch", 20, () -> app.app.git.status() != null && "neben".equals(app.app.git.status().branch()));
        Fx.run(() -> {
            dev.gimbal.git.GitPanel p = (dev.gimbal.git.GitPanel) panel();
            p.switchTo("main");
        });
        Fx.await("zurueck auf main", 20, () -> app.app.git.status() != null && "main".equals(app.app.git.status().branch()));
        app.reset();
        TestApp.assertNoErrors();
    }

    private static void fire(Node row, String tip) {
        rowAction(row, tip).fire();
    }
}
