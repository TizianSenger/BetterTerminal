package dev.gimbal;

import dev.gimbal.core.Settings;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import dev.gimbal.home.HomeTab;
import dev.gimbal.settings.SettingsTab;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.MainWindow;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.git.DiffTab;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import dev.gimbal.viewer.PdfTab;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Startet die echte App mit leerem Profil und benutzt sie. Braucht einen Bildschirm, aber kein Netz. */
class AppTest {
    @TempDir(cleanup = CleanupMode.NEVER) // die Shell haelt den Ordner noch kurz offen
    static Path dir;
    private static TestApp test;
    private static Stage stage;
    private static MainWindow window;
    private static AppContext app;

    @BeforeAll
    static void launch() throws Exception {
        String start = dir.toRealPath().toString().replace("\\", "\\\\");
        test = TestApp.start(dir, "{\"version\":3,\"terminal\":{\"startDirectory\":\"" + start + "\"},\"lsp\":{\"enabled\":false}}");
        stage = test.stage;
        window = test.window;
        app = test.app;
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @AfterEach
    void noErrors() {
        TestApp.assertNoErrors();
    }

    @BeforeEach
    void onlyHome() throws Exception {
        test.reset();
    }

    private static GimbalTab active() {
        return test.active();
    }

    private static String text(Node root) {
        return TestApp.text(root);
    }

    private static CodeArea code() {
        return test.code();
    }

    private Path file(String name, String content) throws Exception {
        return Files.writeString(dir.resolve(name), content);
    }

    @Test
    void everySettingsPageOpensAndThemesSwitch() throws Exception {
        Fx.run(() -> app.commands.run("settings.open"));
        for (var page : app.settingsPages) {
            Fx.run(() -> {
                ((SettingsTab) active()).select(page.title());
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                assertTrue(text(active().content()).contains(page.title()), page.title());
            });
        }
        for (var theme : List.copyOf(app.themes.all())) {
            Fx.run(() -> {
                app.settings.update(s -> s.appearance.theme = theme.id());
                assertSame(theme, app.themes.current());
            });
        }
    }

    @Test
    void everyWidgetCanBeShownTogether() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> s.home.tiles = new java.util.ArrayList<>(app.homeWidgets.stream()
                    .map(w -> new Settings.Tile(w.id(), w.width(), w.height())).toList()));
            // Die offene Startseite durch eine mit allen Widgets ersetzen
            GimbalTab old = active();
            app.commands.run("settings.open");
            window.closeTab(old);
            app.commands.run("home.open");
        });
        Fx.await("alle Widgets", 5, () -> active().content().lookupAll(".widget").size() == app.homeWidgets.size());
        Fx.run(() -> assertTrue(text(active().content()).contains("Tasks")));
    }

    @Test
    void everyOpenedFileGetsItsOwnTab() throws Exception {
        Path py = file("skript.py", "print('x')\n");
        Path md = file("notiz.md", "# x\n");
        Fx.run(() -> {
            window.openFile(py);
            window.openFile(md);
            window.openFile(py); // schon offen: kein zweiter Tab
        });
        Fx.await("zwei Datei-Tabs", 5, () -> TestApp.text(stage.getScene().getRoot().lookup(".tab-strip")).contains("skript.py")
                && TestApp.text(stage.getScene().getRoot().lookup(".tab-strip")).contains("notiz.md"));
        Fx.run(() -> assertEquals(3, stage.getScene().getRoot().lookupAll(".tab").size(), "Start und zwei Dateien"));
    }

    @Test
    void editsSavesAndProtectsFiles() throws Exception {
        Path f = file("a.java", "class A {}\r\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            code().insertText(0, "// neu\n");
            assertTrue(active().modifiedProperty().get());
            assertTrue(((EditorTab) active()).save());
            assertFalse(active().modifiedProperty().get());
            window.openFile(f);
            assertEquals(1, window.tabs().stream().filter(EditorTab.class::isInstance).count(), "gleiche Datei nur einmal");
        });
        assertEquals("// neu\r\nclass A {}\r\n", Files.readString(f), "Zeilenenden bleiben");

        Files.writeString(f, "von aussen");
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Fx.run(() -> {
            app.commands.run("home.open");
            window.openFile(f);
        });
        Fx.await("Aenderung von aussen uebernommen", 5, () -> code().getText().equals("von aussen"));
    }

    @Test
    void showsMarkdownPreview() throws Exception {
        Files.createDirectories(dir.resolve("bilder"));
        Path f = file("lies.md", """
                # Titel

                Text mit **fett**, `code` und [Link](a.java).

                - [x] erledigt
                - offen

                | A | B |
                |---|--:|
                | 1 | 2 |

                ```java
                int x = 1;
                ```

                <script>alert("boese")</script>
                ![weg](fehlt.png)
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("Vorschau", 5, () -> active().content().lookup(".md-table") != null);
        Fx.run(() -> {
            Node preview = active().content().lookup(".markdown");
            String shown = text(preview);
            for (String s : new String[]{"Titel", "fett", "Link", "erledigt", "2", "int", "[Image: weg]"}) assertTrue(shown.contains(s), s + " fehlt in: " + shown);
            assertFalse(shown.contains("boese"), "Skripte werden nicht angezeigt");
            assertNotNull(preview.lookup(".syn-keyword"), "Code ist eingefaerbt");
            active().content().lookupAll(".mode-button").stream().map(ToggleButton.class::cast)
                    .filter(b -> "Source".equals(b.getText())).forEach(b -> b.setSelected(true));
            assertNull(active().content().lookup(".markdown"));
            assertEquals(Settings.MarkdownMode.SOURCE, app.prefs().editor.markdownMode);
            app.settings.update(s -> s.editor.markdownMode = Settings.MarkdownMode.SPLIT);
        });
    }

    @Test
    void opensPdf() throws Exception {
        Path f = dir.resolve("leer.pdf");
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < 12; i++) d.addPage(new PDPage());
            d.save(f.toFile());
        }
        Fx.run(() -> window.openFile(f));
        Fx.await("Seiten gezeichnet", 10, () -> active() instanceof PdfTab p && p.status().startsWith("12 pages") && !p.status().contains(" 0 rendered"));
        Fx.run(() -> assertFalse(((PdfTab) active()).status().contains("12 rendered"), "nur sichtbare Seiten"));
        Files.writeString(file("kaputt.pdf", "kein PDF"), "kein PDF");
        Fx.run(() -> window.openFile(dir.resolve("kaputt.pdf")));
        Fx.await("Fehlermeldung", 5, () -> text(active().content()).contains("Can't read the PDF"));
    }

    @Test
    void showsImagesAndStepsThroughFolder() throws Exception {
        Path bilder = Files.createDirectories(dir.resolve("bilder"));
        for (String name : new String[]{"a.png", "b.png"}) {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(40, 30, java.awt.image.BufferedImage.TYPE_INT_RGB);
            javax.imageio.ImageIO.write(img, "png", bilder.resolve(name).toFile());
        }
        Fx.run(() -> window.openFile(bilder.resolve("a.png")));
        Fx.await("Bild offen", 5, () -> active() instanceof ImageTab && text(active().content()).contains("40 × 30"));
        Fx.run(() -> {
            Node content = active().content();
            for (KeyCode k : new KeyCode[]{KeyCode.PLUS, KeyCode.MINUS, KeyCode.R, KeyCode.DIGIT0, KeyCode.RIGHT}) {
                Event.fireEvent(stage.getScene().getFocusOwner() != null ? stage.getScene().getFocusOwner() : content, key(k));
            }
            content.lookupAll(".button").forEach(b -> ((javafx.scene.control.ButtonBase) b).fire());
        });
        Path kaputt = Files.writeString(Files.createDirectories(dir.resolve("kaputt")).resolve("kaputt.png"), "kein Bild");
        Fx.run(() -> window.openFile(kaputt));
        Fx.await("Fehlermeldung", 5, () -> text(active().content()).contains("Can't read image"));
    }

    @Test
    void playsAudioAndRejectsBrokenMedia() throws Exception {
        Path wav = dir.resolve("ton.wav");
        byte[] samples = new byte[8000];
        for (int i = 0; i < samples.length; i++) samples[i] = (byte) (Math.sin(i / 4.0) * 60);
        javax.sound.sampled.AudioFormat format = new javax.sound.sampled.AudioFormat(8000, 8, 1, true, false);
        javax.sound.sampled.AudioSystem.write(new javax.sound.sampled.AudioInputStream(new java.io.ByteArrayInputStream(samples), format, samples.length),
                javax.sound.sampled.AudioFileFormat.Type.WAVE, wav.toFile());
        Fx.run(() -> window.openFile(wav));
        Fx.await("Ton geladen", 10, () -> active() instanceof MediaTab m && !"UNKNOWN".equals(m.status()));
        Fx.run(() -> {
            Node content = active().content();
            for (KeyCode k : new KeyCode[]{KeyCode.SPACE, KeyCode.RIGHT, KeyCode.LEFT, KeyCode.SPACE}) Event.fireEvent(content, key(k));
        });
        Files.writeString(dir.resolve("kaputt.mp4"), "kein Video");
        Fx.run(() -> window.openFile(dir.resolve("kaputt.mp4")));
        Fx.await("Fehlermeldung", 10, () -> text(active().content()).contains("can't be played"));
    }

    @Test
    void colorsDiffLines() throws Exception {
        Fx.run(() -> app.workspace().openTab(new DiffTab(app, "demo (diff)", "demo", dir,
                () -> "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1 +1 @@\n-alt\n+neu\n kontext\n")));
        Fx.await("Diff gezeigt", 5, () -> active() instanceof DiffTab && text(active().content()).contains("+neu"));
        Fx.run(() -> app.workspace().openTab(new DiffTab(app, "leer", "leer", dir, () -> "")));
        Fx.await("leerer Diff", 5, () -> text(active().content()).contains("No differences."));
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    @Test
    void terminalFollowsFolderBothWays() throws Exception {
        Path sub = Files.createDirectories(dir.toRealPath().resolve("unter ordner"));
        Fx.run(() -> window.openTerminal(null, dir.toRealPath()));
        Fx.await("Shell bereit", 20, () -> active() instanceof TerminalTab t && t.isIdle());
        Fx.run(() -> window.navigateTo(sub));
        Fx.await("Ordner gewechselt", 10, () -> sub.equals(window.directoryProperty().get()));
        Fx.run(() -> {
            assertEquals("unter ordner", active().titleProperty().get());
            window.openFile(dir.resolve("gibtsnicht.txt"));
            assertInstanceOf(TerminalTab.class, active(), "fehlende Datei oeffnet keinen Tab");
        });
    }

    @Test
    void showsWhereARunFailed() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.findOnPath(
                dev.gimbal.terminal.ShellRegistry.isWindows() ? "java.exe" : "java").isPresent());
        Path f = file("Absturz.java", """
                class Absturz {
                    public static void main(String[] args) {
                        System.out.println("los");
                        throw new IllegalStateException("kaputt");
                    }
                }
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> code() != null && code().getLength() > 0);
        Fx.run(() -> ((EditorTab) active()).run());
        Fx.await("Fehlerstelle erkannt", 40, () -> app.lastRun.get() != null && !app.lastRun.get().locations().isEmpty());
        Fx.run(() -> {
            var run = app.lastRun.get();
            assertEquals(4, run.locations().get(0).line());
            assertEquals(f.toRealPath(), run.locations().get(0).file().toRealPath());
            assertTrue(run.fromEditor());
            assertEquals(1, run.exitCode());
        });
        Fx.await("Liste ist offen", 5, () -> {
            Node panel = window.lookup(".problems-panel");
            return panel != null && panel.getParent().isVisible() && text(panel).contains("Absturz.java:4");
        });
        Fx.run(() -> app.commands.run("problems.toggle"));
    }

    @Test
    void explorerPathShowsTheCurrentFolder() throws Exception {
        Path deep = Files.createDirectories(dir.toRealPath().resolve("ein-langer-ordner/noch-ein-langer-ordner/ziel"));
        Fx.run(() -> {
            app.settings.update(s -> s.files.explorerVisible = true);
            window.navigateTo(deep);
        });
        Fx.await("aktueller Ordner in der Pfadleiste sichtbar", 5, AppTest::lastCrumbVisible);
        Fx.run(() -> app.commands.run("search.project"));
        Thread.sleep(200);
        Fx.run(() -> app.commands.run("explorer.toggle"));
        Fx.await("auch nach der Suche", 5, AppTest::lastCrumbVisible);
        Thread.sleep(300);
        Fx.run(() -> assertTrue(lastCrumbVisible(), "und es bleibt so"));
    }

    private static boolean lastCrumbVisible() {
        Node bar = window.lookup(".crumb-scroll");
        return bar != null && bar.lookupAll(".button").stream().anyMatch(n -> "ziel".equals(((javafx.scene.control.Labeled) n).getText())
                && n.localToScene(n.getLayoutBounds()).getMaxX() <= bar.localToScene(bar.getLayoutBounds()).getMaxX() + 1
                && n.localToScene(n.getLayoutBounds()).getMinX() >= bar.localToScene(bar.getLayoutBounds()).getMinX());
    }

    @Test
    void narrowWindowHidesPanelsAndBringsThemBack() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> {
                s.files.explorerVisible = true;
                s.files.gitPanelVisible = true;
            });
            stage.setWidth(1400);
        });
        Fx.await("beide Leisten", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> stage.setWidth(1000));
        Fx.await("hoechstens eine Leiste", 5, () -> !(width(".explorer") && width(".git-panel")));
        Fx.run(() -> stage.setWidth(760));
        Fx.await("nur noch der Inhalt", 5, () -> !width(".explorer") && !width(".git-panel"));
        Fx.run(() -> stage.setWidth(1400));
        Fx.await("wieder beide", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> app.settings.update(s -> s.files.gitPanelVisible = false));
    }

    /** Ob die Seitenleiste mit diesem Inhalt offen und breit genug ist. */
    private static boolean width(String selector) {
        Node n = window.lookup(selector);
        while (n != null && !"SlidePanel".equals(n.getClass().getSimpleName())) n = n.getParent();
        return n != null && n.isVisible() && n.getLayoutBounds().getWidth() > 100;
    }

    @Test
    void everyCommandHasUniqueShortcut() {
        // Je Bereich eindeutig; Editor und Terminal duerfen ein allgemeines Kuerzel fuer sich umdeuten
        List<String> keys = app.commands.all().stream().filter(c -> !app.commands.shortcutOf(c).isBlank())
                .map(c -> c.scope() + " " + app.commands.shortcutOf(c)).toList();
        assertEquals(keys.size(), keys.stream().distinct().count(), keys.toString());
        keys.forEach(k -> assertTrue(dev.gimbal.core.CommandRegistry.parse(k.substring(k.indexOf(' ') + 1)).isPresent(), k));
    }
}
