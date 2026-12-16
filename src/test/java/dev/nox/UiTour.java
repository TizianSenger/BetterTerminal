package dev.nox;

import dev.nox.editor.EditorTab;
import dev.nox.terminal.TerminalTab;
import dev.nox.terminal.TerminalView;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Faehrt durch die echte App, prueft die Bedienung und legt Bilder ab. Kein Unit-Test, sondern zum
 * Draufschauen nach Umbauten.
 * Startklasse ist {@link Start}. Noetige Systemproperties: nox.home, tour.repo, tour.media, tour.out.
 */
public final class UiTour extends NoxApp {
    private record Step(double waitSeconds, String shot, Runnable action) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private final Path repo = Path.of(System.getProperty("tour.repo"));
    private final Path media = Path.of(System.getProperty("tour.media"));
    private final Path out = Path.of(System.getProperty("tour.out"));
    private Stage stage;

    /** Eigene Startklasse, aus demselben Grund wie {@link Launcher}. */
    public static final class Start {
        public static void main(String[] args) {
            launch(UiTour.class, args);
        }
    }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        super.start(stage);
        step(3.5, "01-home", () -> { });
        step(5, "02-terminal", () -> window.openTerminal(app.shells.resolve("powershell"), repo));
        step(2.5, "03-terminal-output", () -> type("git log --oneline --graph --color; Get-ChildItem | Select-Object Name; "
                + "Write-Host ([char]27 + '[1;31mrot ' + [char]27 + '[32mgruen ' + [char]27 + '[44;97m blau ' + [char]27 + '[0m ' + [char]0x250C + [char]0x2500 + [char]0x2500 + [char]0x2510 + ' ' + [char]0xE0B0 + ' aeoeue: ' + [char]0xE4 + [char]0xF6 + [char]0xFC)\r"));
        step(2.5, "04-git-panel", () -> app.commands.run("git.panel"));
        step(3, "05-navigate", () -> window.navigateTo(repo.resolve("src")));
        step(2.5, "06-editor", () -> window.openFile(repo.resolve("src/Main.java"), 6));
        step(1.5, "07-palette", () -> app.commands.run("palette.commands"));
        step(1.5, "08-files", () -> {
            closePalette();
            app.commands.run("file.find");
        });
        step(2, "09-run", () -> {
            closePalette();
            if (window.activeTabProperty().get() instanceof EditorTab e) e.run();
        });
        step(2, "10-image", () -> window.openFile(media.resolve("bild.png")));
        step(2, "11-webp", () -> window.openFile(media.resolve("bild.webp")));
        step(3, "12-audio", () -> window.openFile(media.resolve("ton.wav")));
        step(4, "12-video", () -> window.openFile(media.resolve("film.mp4")));
        step(0.1, "12-video-status", () -> {
            if (window.activeTabProperty().get() instanceof dev.nox.viewer.MediaTab m && m.titleProperty().get().endsWith("mp4")) {
                check("Video laeuft: " + m.status(), "PLAYING".equals(m.status()));
            }
        });
        step(2, "13-settings", () -> app.commands.run("settings.open"));
        for (String page : new String[]{"Terminal", "Editor", "Git", "Wetter", "Tastenkürzel"}) {
            step(1.5, "14-settings-" + page.charAt(0) + page.length(), () ->
                    ((dev.nox.settings.SettingsTab) window.activeTabProperty().get()).select(page));
        }
        step(1.5, "15-daylight-home", () -> {
            app.settings.update(s -> s.appearance.theme = "daylight");
            app.commands.run("home.open");
        });
        step(1.5, "16-paper-terminal", () -> {
            app.settings.update(s -> s.appearance.theme = "paper");
            window.currentTerminal().ifPresent(window::openTab);
        });
        step(5, "17-gitbash", () -> {
            app.settings.update(s -> s.appearance.theme = "aurora");
            window.openTerminal(app.shells.resolve("gitbash"), repo);
        });
        step(2, "18-bash-cd", () -> window.navigateTo(repo.resolve("mit leer'zeichen")));
        step(4, "19-cmd", () -> {
            app.settings.update(s -> s.appearance.theme = "ember");
            window.openTerminal(app.shells.resolve("cmd"), repo);
        });
        step(2, "20-cmd-cd", () -> window.navigateTo(repo.resolve("src")));
        interactionSteps();
        next();
    }

    /** Bedienung mit echten Tastatur-Events; jede Zeile meldet OK oder FEHLER. */
    private void interactionSteps() {
        Path file = repo.resolve("src/Neu.java");
        step(2.5, "30-edit-start", () -> {
            app.settings.update(s -> s.appearance.theme = "nox-midnight");
            try {
                Files.writeString(file, "");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            window.openFile(file);
        });
        step(0.5, "31-edit-modified", () -> {
            keys("class A {");
            press(KeyCode.ENTER, false);
            keys("foo(\"x\")");
            check("Klammern und Einrueckung", "class A {\n    foo(\"x\")\n}".equals(area().getText()));
            check("Tab als geaendert markiert", window.activeTabProperty().get().modifiedProperty().get());
            press(KeyCode.SLASH, true);
            check("Kommentar an", area().getText().contains("    // foo"));
            press(KeyCode.SLASH, true);
            press(KeyCode.D, true);
            check("Zeile verdoppelt", area().getText().split("foo", -1).length == 3);
            press(KeyCode.Z, true);
            check("Rueckgaengig", area().getText().split("foo", -1).length == 2);
        });
        step(1, "32-edit-saved", () -> {
            press(KeyCode.S, true);
            try {
                check("Gespeichert", Files.readString(file).equals(area().getText())
                        && !window.activeTabProperty().get().modifiedProperty().get());
            } catch (java.io.IOException e) {
                check("Gespeichert: " + e, false);
            }
            press(KeyCode.END, false);
            press(KeyCode.ENTER, false);
            keys("cla");
        });
        step(0.5, "33-completion", () -> {
            press(KeyCode.TAB, false);
            check("Vorschlag uebernommen", area().getText().contains("\n    class"));
            press(KeyCode.S, true);
            press(KeyCode.F, true);
        });
        step(5, "34-shell", () -> window.openTerminal(app.shells.resolve("powershell"), repo));
        step(2, "35-typed", () -> {
            keys("echo hal");
            altGr("@");
            keys("lo");
            press(KeyCode.ENTER, false);
        });
        step(1, "36-busy", () -> {
            check("Getippt samt AltGr", view().search("hal@lo") >= 2);
            view().search("");
            keys("ping -n 30 127.0.0.1");
            press(KeyCode.ENTER, false);
            check("Befehl laeuft", window.activeTabProperty().get().busyProperty().get());
            window.navigateTo(repo.resolve("src"));
        });
        step(2, "37-ctrl-c", () -> press(KeyCode.C, true));
        step(2.5, "38-scrolled", () -> {
            check("Strg+C beendet den Befehl", !window.activeTabProperty().get().busyProperty().get());
            check("Ordner blieb stehen", repo.equals(view().session().cwdProperty().get()));
            type("1..200\r");
        });
        step(1, "39-search", () -> {
            view().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.PAGE_UP, true, false, false, false));
            check("Suche", view().search("150") == 1);
        });
        step(4, "40-bash", () -> window.openTerminal(app.shells.resolve("gitbash"), repo));
        step(2.5, "41-vim", () -> type("vim README.md\r"));
        step(2, "42-vim-ende", () -> {
            check("vim nutzt den zweiten Puffer", view().session().buffer().isUsingAlternateBuffer());
            press(KeyCode.ESCAPE, false);
            type(":q!\r");
        });
        step(2, "43-diff", () -> {
            check("Zurueck am Prompt", view().session().isAtPrompt());
            var s = app.git.status();
            window.openTab(new dev.nox.git.DiffTab(app, "a.txt (diff)", "t", repo, () -> dev.nox.git.GitService.diff(repo, s.unstaged().get(0), false)));
        });
        step(2, "44-narrow-home", () -> {
            stage.setWidth(1000);
            stage.setHeight(760);
            app.commands.run("home.open");
        });
        step(1.5, "45-narrow-settings", () -> {
            app.commands.run("settings.open");
            ((dev.nox.settings.SettingsTab) window.activeTabProperty().get()).select("Terminal");
        });
        step(2, "46-closed", () -> {
            int before = window.tabs().size();
            for (var t : window.tabs()) if (t instanceof TerminalTab x && x.isIdle()) {
                window.openTab(x);
                type("exit\r");
                break;
            }
            closing = before;
        });
        step(0.2, "47-end", () -> check("exit schliesst den Tab", window.tabs().size() == closing - 1));
    }

    private int closing;

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "OK      " : "FEHLER  ") + what);
    }

    private CodeArea area() {
        return (CodeArea) window.lookup(".code-area");
    }

    private TerminalView view() {
        return ((TerminalTab) window.activeTabProperty().get()).view();
    }

    private Node target() {
        return window.activeTabProperty().get() instanceof TerminalTab ? view() : area();
    }

    private void keys(String text) {
        for (char c : text.toCharArray()) target().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
    }

    private void altGr(String c) {
        target().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Q, false, true, true, false));
        target().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, c, "", KeyCode.UNDEFINED, false, true, true, false));
    }

    private void press(KeyCode code, boolean ctrl) {
        target().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, ctrl, false, false));
    }

    private void type(String text) {
        window.currentTerminal().map(TerminalTab::view).map(TerminalView::session).ifPresent(s -> s.send(text));
    }

    private void closePalette() {
        window.lookupAll(".palette-backdrop").forEach(n -> n.setVisible(false));
    }

    private void step(double wait, String shot, Runnable action) {
        steps.add(new Step(wait, shot, action));
    }

    private void next() {
        Step s = steps.poll();
        if (s == null) {
            window.shutdown();
            Platform.exit();
            return;
        }
        try {
            s.action.run();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
        PauseTransition wait = new PauseTransition(Duration.seconds(s.waitSeconds));
        wait.setOnFinished(e -> {
            shoot(s.shot);
            Platform.runLater(this::next);
        });
        wait.play();
    }

    private void shoot(String name) {
        try {
            Files.createDirectories(out);
            ImageIO.write(SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png", out.resolve(name + ".png").toFile());
            System.out.println(name + " | Ordner=" + window.directoryProperty().get() + " | Git="
                    + (app.git.status() == null ? "-" : app.git.status().branch() + " +" + app.git.status().localCommits()
                    + " -" + app.git.status().incomingCommits()) + " | Tab=" + window.activeTabProperty().get().titleProperty().get());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
