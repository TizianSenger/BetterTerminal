package dev.gimbal;

import dev.gimbal.settings.SettingsTab;
import dev.gimbal.ui.GimbalTab;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Gleitende Linie ueber dem aktiven Tab, gleitende Auswahl in Leisten, Hervorhebung im Explorer. Mit Animationen. */
class MotionTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;

    @BeforeAll
    static void launch() throws Exception {
        test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false}}");
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    private static Node indicator() {
        return test.window.lookup(".tab-indicator");
    }

    private static Bounds inScene(Node n) {
        return n.localToScene(n.getLayoutBounds());
    }

    /** Der Kopf eines Tabs in der Leiste. */
    private static Node header(GimbalTab tab) {
        return test.window.lookupAll(".tab").stream()
                .filter(n -> n.lookupAll(".label").stream().anyMatch(l -> l instanceof javafx.scene.control.Label x && x.getText().equals(tab.titleProperty().get())))
                .findFirst().orElseThrow();
    }

    private static boolean over(Node line, Node target) {
        Bounds a = inScene(line);
        Bounds b = inScene(target);
        return Math.abs(a.getMinX() - b.getMinX()) < 1 && Math.abs(a.getWidth() - b.getWidth()) < 1;
    }

    @Test
    void theLineGlidesToTheActiveTabAndStaysThere() throws Exception {
        Path a = Files.writeString(dir.resolve("eins.txt"), "1");
        Path b = Files.writeString(dir.resolve("zwei.txt"), "2");
        Fx.run(() -> test.window.openFile(a));
        Fx.run(() -> test.window.openFile(b));
        GimbalTab second = Fx.get(test::active);
        Fx.await("Linie ueber zwei.txt", 5, () -> indicator().isVisible() && over(indicator(), header(second)));
        GimbalTab first = Fx.get(() -> test.window.tabs().stream().filter(t -> t.titleProperty().get().equals("eins.txt")).findFirst().orElseThrow());
        Fx.run(() -> test.window.openTab(first));
        Fx.await("Linie gleitet zu eins.txt", 5, () -> over(indicator(), header(first)));
        test.reset();
    }

    @Test
    void theSelectionGlidesInTheSettings() throws Exception {
        Fx.run(() -> test.app.commands.run("settings.open"));
        Fx.await("Auswahl unter Appearance", 5, () -> {
            Node glider = test.active().content().lookup(".glider");
            ToggleButton chosen = (ToggleButton) test.active().content().lookupAll(".nav-button").stream()
                    .filter(n -> n instanceof ToggleButton t && t.isSelected()).findFirst().orElseThrow();
            return glider != null && glider.getOpacity() == 1 && Math.abs(inScene(glider).getMinY() - inScene(chosen).getMinY()) < 1;
        });
        Fx.run(() -> ((SettingsTab) test.active()).select("Editor"));
        Fx.await("Auswahl gleitet zu Editor", 5, () -> {
            Node glider = test.active().content().lookup(".glider");
            Node editor = test.active().content().lookupAll(".nav-button").stream()
                    .filter(n -> n instanceof ToggleButton t && "Editor".equals(t.getText())).findFirst().orElseThrow();
            return Math.abs(inScene(glider).getMinY() - inScene(editor).getMinY()) < 1;
        });
        test.reset();
    }

    @Test
    void theExplorerMarksTheOpenFileAndFollowsFilesElsewhere() throws Exception {
        Path elsewhere = Files.createDirectories(dir.resolve("woanders"));
        Path file = Files.writeString(elsewhere.resolve("hier.txt"), "x");
        Fx.run(() -> test.window.openFile(file));
        Fx.await("Explorer zeigt den Ordner und hebt die Datei hervor", 5, () -> {
            var explorer = (dev.gimbal.files.FileExplorer) test.window.lookup(".explorer");
            return file.equals(explorer.current()) && explorer.lookupAll(".current-file").stream()
                    .anyMatch(n -> n instanceof javafx.scene.control.Label l && "hier.txt".equals(l.getText()));
        });
        test.reset();
    }
}
