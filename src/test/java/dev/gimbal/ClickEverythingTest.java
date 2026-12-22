package dev.gimbal;

import dev.gimbal.media.Films;
import dev.gimbal.media.Wavs;
import dev.gimbal.settings.SettingsTab;
import dev.gimbal.ui.MediaCommands;
import dev.gimbal.ui.Native;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.MouseEvent;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Klickt in jeder Ansicht jeden Knopf einmal, mit echtem Druecken und Loslassen und mit eingeschalteten Animationen,
 * dazu jeden Eintrag eines Menueknopfs. Dialoge, die dabei aufgehen, werden abgebrochen; Auswahlfenster des Systems
 * antworten ueber {@link Native} mit "abgebrochen". Jede Ausnahme in der App laesst den Test scheitern und nennt den
 * Knopf. Am Ende muss jeder gefundene Knopf geklickt worden sein.
 */
class ClickEverythingTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;
    private static Path repo;
    /** Was ausserhalb von Gimbal gestartet worden waere. */
    private static final List<String> outside = new CopyOnWriteArrayList<>();
    /** Ansicht -> Knopf -> geklickt. */
    private static final Map<String, Map<String, Boolean>> seen = new LinkedHashMap<>();
    /** Knoepfe, die nur nach etwas anderem zu sehen sind, zaehlen ueber alle Ansichten. */
    private static final Set<String> chromeDone = new LinkedHashSet<>();
    /** Fuer Meldungen: der letzte Knopf, der geklickt wurde. */
    private static String lastClick = "";

    @BeforeAll
    static void launch() throws Exception {
        Native.replace(new Native.Answers() {
            @Override public File save(FileChooser c, Window w) { return null; }
            @Override public File open(FileChooser c, Window w) { return null; }
            @Override public List<File> openMany(FileChooser c, Window w) { return null; }
            @Override public File folder(DirectoryChooser c, Window w) { return null; }
            @Override public void outside(String what, Native.Action system) { outside.add(what); }
        });
        repo = Files.createDirectories(dir.toRealPath().resolve("projekt"));
        git(repo, "init", "-q", "-b", "main");
        Files.writeString(repo.resolve("pom.xml"), "<project/>");
        Files.createDirectories(repo.resolve("src"));
        Files.writeString(repo.resolve("src/Main.java"), "public class Main {\n    public static void main(String[] a) {\n        System.out.println(1);\n    }\n}\n");
        Files.writeString(repo.resolve("README.md"), "# Titel\n\nText mit [Link](https://example.invalid) und `code`.\n\n```java\nint x;\n```\n");
        git(repo, "add", "-A");
        git(repo, "-c", "user.name=T", "-c", "user.email=t@example.invalid", "commit", "-qm", "start");
        Files.writeString(repo.resolve("README.md"), "# Geaendert\n");
        Files.writeString(repo.resolve("neu.txt"), "neu\n");
        String start = repo.toString().replace("\\", "\\\\");
        test = TestApp.start(dir, "{\"version\":6,\"lsp\":{\"enabled\":false},\"appearance\":{\"animations\":true},"
                + "\"terminal\":{\"startDirectory\":\"" + start + "\"},\"lsp\":{\"enabled\":false,\"trusted\":[\"" + start + "\"]}}");
    }

    @AfterAll
    static void close() throws Exception {
        Native.replace(null);
        if (test != null) test.close();
        StringBuilder report = new StringBuilder();
        seen.forEach((view, buttons) -> report.append(view).append(": ").append(buttons.size()).append(" Knoepfe\n"));
        report.append("Chrom: ").append(chromeDone.size()).append(" Knoepfe\nAusserhalb gestartet: ").append(outside.size());
        System.err.println("ClickEverythingTest\n" + report);
    }

    @AfterEach
    void reset() throws Exception {
        // Ungespeichertes verwerfen: Die Rueckfrage beim Schliessen beantwortet sonst niemand
        act("Aufraeumen", () -> {
            test.window.unsplit();
            for (var t : test.window.tabs()) if (!(t instanceof dev.gimbal.home.HomeTab)) test.window.closeTab(t);
        }, true);
        test.reset();
    }

    private static void git(Path in, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(in.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor(), String.join(" ", command));
    }

    // ---------------------------------------------------------------- Klicken

    /** Ein lesbarer Name, der auch nach einem Neuaufbau der Ansicht derselbe ist. */
    private static String name(ButtonBase b) {
        String text = b.getText() != null && !b.getText().isBlank() ? b.getText()
                : b.getAccessibleText() != null ? b.getAccessibleText()
                : b.getTooltip() != null ? b.getTooltip().getText() : String.join(".", b.getStyleClass());
        return text.replaceAll("\\s+", " ").strip();
    }

    private static boolean shown(Node n) {
        if (n.getScene() == null || n.getScene().getWindow() != test.stage) return false;
        for (Node at = n; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }

    private static boolean inside(Node n, Node parent) {
        for (Node at = n; at != null; at = at.getParent()) if (at == parent) return true;
        return false;
    }

    /**
     * Alles, was man im Fenster bedienen kann, mit Schluessel; gleichnamige bekommen eine Nummer in der Reihenfolge ihres
     * Vorkommens. Knoepfe, Zeilen in Baeumen und Listen, Tab-Koepfe, Auswahllisten, Regler, Eingabefelder, und alles
     * mit einem Menue fuer die rechte Maustaste bekommt dazu einen eigenen Eintrag "Rechtsklick".
     */
    private static Map<String, Node> buttons(String view) {
        Map<String, Node> out = new LinkedHashMap<>();
        Map<String, Integer> count = new HashMap<>();
        Node content = test.active() == null ? null : test.active().content();
        for (Node n : all(test.stage.getScene().getRoot())) {
            String kind = kind(n);
            if (kind == null || !shown(n) || n.getStyleClass().contains("window-close")) continue;
            boolean own = content != null && inside(n, content);
            String base = (own ? view : "chrom") + "/" + kind + " " + label(n);
            int k = count.merge(base, 1, Integer::sum);
            out.put(k == 1 ? base : base + " #" + k, n);
            if (n.getOnContextMenuRequested() != null || n instanceof javafx.scene.control.Control c && c.getContextMenu() != null) {
                out.put((k == 1 ? base : base + " #" + k) + " (Rechtsklick)", n);
            }
        }
        return out;
    }

    /** Welche Art Bedienelement; null = keins. */
    private static String kind(Node n) {
        if (n instanceof ButtonBase) return "Knopf";
        if (n instanceof javafx.scene.control.IndexedCell<?> c) return c.isEmpty() || c.getItem() == null ? null : "Zeile";
        if (n.getStyleClass().contains("tab") && n instanceof javafx.scene.layout.HBox) return "Tab";
        if (n instanceof javafx.scene.control.ComboBoxBase<?>) return "Auswahl";
        if (n instanceof javafx.scene.control.Slider) return "Regler";
        if (n instanceof javafx.scene.control.TextInputControl t) return t.isEditable() ? "Feld" : null;
        return null;
    }

    private static String label(Node n) {
        if (n instanceof ButtonBase b) return name(b);
        String text = n instanceof javafx.scene.control.Control c && c.getAccessibleText() != null ? c.getAccessibleText()
                : n instanceof javafx.scene.control.TextInputControl t && t.getPromptText() != null ? t.getPromptText() : TestApp.text(n);
        text = text.replaceAll("\\s+", " ").strip();
        return text.length() > 60 ? text.substring(0, 60) : text;
    }

    private static List<Node> all(Parent root) {
        List<Node> out = new ArrayList<>();
        for (Node n : root.getChildrenUnmodifiable()) {
            out.add(n);
            if (n instanceof Parent p) out.addAll(all(p));
        }
        return out;
    }

    private static void mouse(Node n, javafx.event.EventType<MouseEvent> type, javafx.scene.input.MouseButton button, int clicks) {
        var at = n.localToScene(n.getLayoutBounds());
        double x = at.getCenterX();
        double y = at.getCenterY();
        n.fireEvent(new MouseEvent(type, x, y, x, y, button, clicks, false, false, false, false,
                button == javafx.scene.input.MouseButton.PRIMARY, false, button == javafx.scene.input.MouseButton.SECONDARY,
                false, false, true, null));
    }

    private static void key(Node n, javafx.scene.input.KeyCode code) {
        n.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    /** Bedient ein Element so, wie ein Mensch es taete. */
    @SuppressWarnings("unchecked")
    private static void use(Node n) {
        var primary = javafx.scene.input.MouseButton.PRIMARY;
        switch (n) {
            case ButtonBase b -> press(b);
            case javafx.scene.control.IndexedCell<?> c -> {
                // Einmal waehlt aus, zweimal oeffnet
                mouse(c, MouseEvent.MOUSE_PRESSED, primary, 1);
                mouse(c, MouseEvent.MOUSE_RELEASED, primary, 1);
                mouse(c, MouseEvent.MOUSE_CLICKED, primary, 1);
                if (c.getScene() != null) {
                    mouse(c, MouseEvent.MOUSE_PRESSED, primary, 2);
                    mouse(c, MouseEvent.MOUSE_RELEASED, primary, 2);
                    mouse(c, MouseEvent.MOUSE_CLICKED, primary, 2);
                }
            }
            case javafx.scene.control.ColorPicker p -> {
                p.setValue(javafx.scene.paint.Color.web("#3366cc"));
                p.fireEvent(new javafx.event.ActionEvent());
            }
            case javafx.scene.control.ComboBox<?> box -> {
                // Jeder Wert einmal, am Ende wieder der alte
                javafx.scene.control.ComboBox<Object> any = (javafx.scene.control.ComboBox<Object>) box;
                Object before = any.getValue();
                for (Object item : List.copyOf(any.getItems())) {
                    if (any.getScene() == null) break;
                    any.setValue(item);
                    any.fireEvent(new javafx.event.ActionEvent());
                }
                if (any.getScene() != null) {
                    any.setValue(before);
                    any.fireEvent(new javafx.event.ActionEvent());
                }
            }
            case javafx.scene.control.Slider s -> {
                // Ziehen wie mit der Maus, ein Schritt mit der Pfeiltaste, Doppelklick stellt zurueck
                s.setValueChanging(true);
                s.setValue(s.getMin() + (s.getMax() - s.getMin()) * 0.5);
                s.setValue(s.getMin() + (s.getMax() - s.getMin()) * 0.7);
                s.setValueChanging(false);
                s.requestFocus();
                key(s, javafx.scene.input.KeyCode.RIGHT);
                key(s, javafx.scene.input.KeyCode.LEFT);
                mouse(s, MouseEvent.MOUSE_CLICKED, primary, 2);
            }
            case javafx.scene.control.TextInputControl t -> {
                t.requestFocus();
                t.setText(t instanceof javafx.scene.control.TextArea ? "Probe\nzweite Zeile" : "probe");
                key(t, javafx.scene.input.KeyCode.ENTER);
                if (t.getScene() != null) key(t, javafx.scene.input.KeyCode.ESCAPE);
            }
            default -> {
                // Tab-Kopf und anderes: ein Klick
                mouse(n, MouseEvent.MOUSE_PRESSED, primary, 1);
                mouse(n, MouseEvent.MOUSE_RELEASED, primary, 1);
                mouse(n, MouseEvent.MOUSE_CLICKED, primary, 1);
            }
        }
    }

    /** Oeffnet das Menue der rechten Maustaste und loest jeden Eintrag einmal aus, Untermenues eingeschlossen. */
    private static void contextMenu(String key, Node n) throws Exception {
        List<MenuItem> items = new CopyOnWriteArrayList<>();
        act(key, () -> {
            var at = n.localToScreen(n.getLayoutBounds());
            var local = n.getLayoutBounds();
            n.fireEvent(new javafx.scene.input.ContextMenuEvent(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    local.getCenterX(), local.getCenterY(), at == null ? 0 : at.getCenterX(), at == null ? 0 : at.getCenterY(), false, null));
            if (n instanceof javafx.scene.control.Control c && c.getContextMenu() != null && !c.getContextMenu().isShowing()) {
                c.getContextMenu().show(n, at == null ? 0 : at.getCenterX(), at == null ? 0 : at.getCenterY());
            }
            // Gleich hier: Danach macht closeWindows das Menue zu; seine Eintraege gelten weiter
            Window.getWindows().stream().filter(w -> w instanceof javafx.scene.control.ContextMenu && w.isShowing())
                    .forEach(w -> items.addAll(flat(((javafx.scene.control.ContextMenu) w).getItems())));
        });
        for (MenuItem i : List.copyOf(items)) {
            if (i instanceof SeparatorMenuItem || i instanceof javafx.scene.control.Menu || Fx.get(i::isDisable)) continue;
            lastClick = key + " > " + i.getText();
            act(lastClick, i::fire);
        }
    }

    private static List<MenuItem> flat(List<MenuItem> items) {
        List<MenuItem> out = new ArrayList<>();
        for (MenuItem i : items) {
            out.add(i);
            if (i instanceof javafx.scene.control.Menu m) out.addAll(flat(m.getItems()));
        }
        return out;
    }

    /** Ein Klick wie mit der Maus: Druecken und Loslassen ueber die Szene, also auch durch alle Filter. */
    private static void press(ButtonBase b) {
        var at = b.localToScene(b.getLayoutBounds());
        double x = at.getCenterX();
        double y = at.getCenterY();
        TestApp.mouse(b, MouseEvent.MOUSE_PRESSED, x, y);
        TestApp.mouse(b, MouseEvent.MOUSE_RELEASED, x, y);
    }

    /**
     * Fuehrt etwas auf dem JavaFX-Thread aus, das einen wartenden Dialog oeffnen darf, und bricht jeden solchen Dialog
     * ab, bis es fertig ist.
     */
    private static void act(String what, Runnable action) throws Exception {
        act(what, action, false);
    }

    private static void act(String what, Runnable action, boolean agree) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!done.isDone()) {
            assertTrue(System.nanoTime() < end, "haengt nach " + what);
            Thread.sleep(40);
            closeWindows(agree);
        }
        done.get();
        Thread.sleep(60); // Animationen, Rueckmeldungen aus dem Hintergrund
        closeWindows(agree);
        try {
            TestApp.assertNoErrors();
        } catch (AssertionError e) {
            throw new AssertionError("Nach " + what + ": " + e.getMessage(), e);
        }
    }

    /** Bricht offene Dialoge ab und blendet Menues aus. */
    private static void closeWindows() throws Exception {
        closeWindows(false);
    }

    /** @param agree bestaetigen statt abbrechen, etwa "Discard", um eine Ansicht zu verlassen */
    private static void closeWindows(boolean agree) throws Exception {
        Fx.run(() -> {
            for (Window w : List.copyOf(Window.getWindows())) {
                if (w == test.stage || !w.isShowing()) continue;
                if (w instanceof PopupWindow p) {
                    p.hide();
                } else if (w instanceof Stage s && s.getScene() != null && s.getScene().getRoot() instanceof DialogPane pane) {
                    ButtonBase answer = answer(pane, agree);
                    if (answer != null) answer.fire();
                    if (s.isShowing()) s.close();
                } else if (w instanceof Stage s && s.getOwner() != null) {
                    s.close();
                }
            }
        });
    }

    /** Der Knopf, den ein Mensch zum Abbrechen oder zum Bestaetigen draeckt; Speichern nie, das veraenderte die Dateien. */
    private static ButtonBase answer(DialogPane pane, boolean agree) {
        List<javafx.scene.control.ButtonBar.ButtonData> wanted = agree
                ? List.of(javafx.scene.control.ButtonBar.ButtonData.NO, javafx.scene.control.ButtonBar.ButtonData.OK_DONE)
                : List.of(javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE, javafx.scene.control.ButtonBar.ButtonData.NO);
        for (var data : wanted) {
            for (ButtonType t : pane.getButtonTypes()) {
                if (t.getButtonData() == data && pane.lookupButton(t) instanceof ButtonBase b) return b;
            }
        }
        return null;
    }

    /** Verlaesst die Bearbeitung ueber ihren Knopf "Cancel"; Ungespeichertes wird dabei verworfen. */
    private static void stopEditing() {
        test.active().content().lookupAll(".button").stream().map(ButtonBase.class::cast)
                .filter(b -> "Cancel".equals(b.getText()) && b.getTooltip() != null && "Stop editing".equals(b.getTooltip().getText()))
                .findFirst().ifPresent(ButtonBase::fire);
    }

    /** Eine Ansicht: wie man hinkommt und woran man sieht, dass sie da ist. */
    private record View(String name, Fx.Work restore, java.util.function.BooleanSupplier shown) {}

    /** Stellt die Ansicht her; Schritte wie Laden und Bearbeiten brauchen Zeit, also immer wieder, bis sie da ist. */
    private static void show(View v) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
        while (!Fx.get(v.shown()::getAsBoolean)) {
            assertTrue(System.nanoTime() < end, v.name() + " ist nicht zu sehen (zuletzt geklickt: " + lastClick + "; vorn: "
                    + Fx.get(() -> test.active() == null ? "nichts" : test.active().getClass().getSimpleName() + " " + test.active().titleProperty().get() + " bearbeitet=" + editing() + " geteilt=" + test.window.isSplit() + " tabs=" + test.window.tabs().stream().map(t -> t.titleProperty().get()).toList() + " daneben=" + test.window.besideTab().map(t -> t.titleProperty().get()).orElse("-")) + ")");
            act("Oeffnen von " + v.name(), () -> {
                try {
                    v.restore().run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, true);
            for (int i = 0; i < 20 && !Fx.get(v.shown()::getAsBoolean); i++) Thread.sleep(100);
        }
        Thread.sleep(150);
    }

    /** Klickt alle Knoepfe, solange noch ungeklickte zu sehen sind; danach muss jeder geklickt sein. */
    private static void clickAll(View v) throws Exception {
        String view = v.name();
        Map<String, Boolean> mine = seen.computeIfAbsent(view, x -> new LinkedHashMap<>());
        show(v);
        long idleSince = System.nanoTime();
        while (true) {
            Map<String, Node> found = Fx.get(() -> buttons(view));
            List<String> open = new ArrayList<>();
            for (String key : found.keySet()) {
                if (key.startsWith("chrom/") ? chromeDone.contains(key) : Boolean.TRUE.equals(mine.get(key))) continue;
                open.add(key);
            }
            if (open.isEmpty()) break;
            boolean enabled = Fx.get(() -> open.stream().anyMatch(k -> !found.get(k).isDisabled()));
            if (!enabled) {
                // Nur Ausgegrautes uebrig: Rechnet gerade etwas, etwa die KI, kommt es danach wieder; sonst bleibt es so
                boolean busy = Fx.get(() -> test.stage.getScene().getRoot().lookupAll(".busy-pane").stream().anyMatch(ClickEverythingTest::shown));
                if (System.nanoTime() - idleSince > TimeUnit.SECONDS.toNanos(busy ? 120 : 3)) break;
                Thread.sleep(300);
                continue;
            }
            idleSince = System.nanoTime();
            for (String key : open) {
                show(v);
                Node b = Fx.get(() -> buttons(view).get(key));
                if (b == null) continue; // inzwischen weg, kommt in der naechsten Runde wieder
                if (Fx.get(b::isDisabled)) {
                    mine.putIfAbsent(key, false);
                    continue;
                }
                if (b instanceof MenuButton menu && !key.endsWith("(Rechtsklick)")) clickItems(key, menu);
                lastClick = key;
                if (key.endsWith("(Rechtsklick)")) contextMenu(key, b);
                else act(key, () -> use(b), b instanceof ButtonBase x && name(x).startsWith("Save"));
                if (key.startsWith("chrom/")) chromeDone.add(key);
                else mine.put(key, true);
            }
        }
        show(v);
        List<String> missed = Fx.get(() -> buttons(view).entrySet().stream()
                .filter(e -> !e.getKey().startsWith("chrom/") && !Boolean.TRUE.equals(mine.get(e.getKey())) && !e.getValue().isDisabled())
                .map(Map.Entry::getKey).toList());
        assertEquals(List.of(), missed, "nicht geklickt in " + view);
    }

    /** Jeder Eintrag eines Menueknopfs, etwa "Shape" im Bildeditor. */
    private static void clickItems(String key, MenuButton menu) throws Exception {
        List<MenuItem> items = Fx.get(() -> List.copyOf(menu.getItems()));
        for (MenuItem i : items) {
            if (i instanceof SeparatorMenuItem || Fx.get(i::isDisable)) continue;
            act(key + " > " + i.getText(), i::fire);
        }
    }

    private static boolean editing() {
        return test.active() instanceof MediaCommands.Target t && t.editing();
    }

    /** Die Datei offen, im Betrachter oder in der Bearbeitung. */
    private static View file(String name, Path file, boolean edit) {
        return new View(name, () -> {
            if (!(test.active() instanceof dev.gimbal.ui.FileTab f && f.file().equals(file))) test.window.openFile(file);
            if (edit && !editing()) Platform.runLater(() -> test.app.commands.run("media.edit"));
            if (!edit && editing()) stopEditing();
        }, () -> test.active() instanceof dev.gimbal.ui.FileTab f && f.file().equals(file) && editing() == edit
                && test.active().content().lookup(".studio-tab") == null == !edit);
    }

    /** Die Seiten in der Leiste des Studios, so wie sie gerade da sind. */
    private static List<String> pages() throws Exception {
        return Fx.get(() -> test.active().content().lookupAll(".studio-tab").stream()
                .map(n -> ((javafx.scene.control.ToggleButton) n).getText()).toList());
    }

    private static javafx.scene.control.ToggleButton pageTab(String title) {
        return test.active().content().lookupAll(".studio-tab").stream().map(javafx.scene.control.ToggleButton.class::cast)
                .filter(t -> title.equals(t.getText())).findFirst().orElse(null);
    }

    /** Eine Seite des Studios offen; ihre Knoepfe sind nur dann zu sehen. */
    private static View page(View editor, String title) {
        return new View(editor.name() + " / " + title, () -> {
            if (!editor.shown().getAsBoolean()) {
                editor.restore().run();
                return;
            }
            var tab = pageTab(title);
            if (tab != null && !tab.isSelected()) tab.fire();
        }, () -> editor.shown().getAsBoolean() && pageTab(title) != null && pageTab(title).isSelected());
    }

    private static void allPages(View editor) throws Exception {
        clickAll(editor);
        show(editor);
        for (String title : pages()) clickAll(page(editor, title));
    }

    // ---------------------------------------------------------------- Ansichten

    @Test
    void homePage() throws Exception {
        clickAll(new View("home", () -> test.app.commands.run("home.open"), () -> test.active() instanceof dev.gimbal.home.HomeTab));
    }

    @Test
    void everySettingsPage() throws Exception {
        for (String page : List.of("Appearance", "Terminal", "Editor", "Git", "Weather", "Companion", "Shortcuts")) {
            clickAll(new View("settings " + page, () -> {
                if (!(test.active() instanceof SettingsTab)) test.app.commands.run("settings.open");
                if (test.active() instanceof SettingsTab s) s.select(page);
            }, () -> test.active() instanceof SettingsTab && test.active().content().lookupAll(".nav-button").stream()
                    .anyMatch(n -> n instanceof javafx.scene.control.ToggleButton t && t.isSelected() && page.equals(t.getText()))));
        }
        Fx.run(() -> test.app.settings.update(s -> s.companion.enabled = false));
    }

    @Test
    void editorAndGit() throws Exception {
        Fx.run(() -> {
            if (test.window.lookup(".git-panel") == null || !test.window.lookup(".git-panel").isVisible()) test.app.commands.run("git.panel");
        });
        clickAll(file("editor", repo.resolve("src/Main.java"), false));
    }

    @Test
    void markdown() throws Exception {
        clickAll(file("markdown", repo.resolve("README.md"), false));
    }

    @Test
    void terminal() throws Exception {
        clickAll(new View("terminal", () -> test.window.openTerminal(null, repo), () -> test.active() instanceof dev.gimbal.terminal.TerminalTab));
    }

    @Test
    void imageViewerAndEditor() throws Exception {
        Path png = repo.resolve("bild.png");
        BufferedImage img = new BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB);
        img.getGraphics().fillRect(10, 10, 50, 30);
        ImageIO.write(img, "png", png.toFile());
        clickAll(file("image viewer", png, false));
        allPages(file("image editor", png, true));
    }

    @Test
    void audioEditor() throws Exception {
        Path wav = Wavs.write(repo.resolve("ton.wav"), 8000, 16, 1, 3, t -> 0.2 * Wavs.sine(300, t));
        clickAll(file("audio viewer", wav, false));
        allPages(file("audio editor", wav, true));
    }

    @Test
    void videoEditor() throws Exception {
        if (!Films.available()) return;
        Path film = Films.film(repo.resolve("film.mp4"));
        clickAll(file("video viewer", film, false));
        allPages(file("video editor", film, true));
    }

    @Test
    void pdf() throws Exception {
        Path pdf = repo.resolve("doku.pdf");
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < 3; i++) d.addPage(new PDPage());
            d.save(pdf.toFile());
        }
        clickAll(file("pdf", pdf, false));
    }

    /** Jeder Befehl der App einmal, wie aus der Befehlspalette, im Editor, im Terminal und beim Bearbeiten eines Bildes. */
    @Test
    void everyCommandEverywhere() throws Exception {
        // Ausserhalb des Repositorys: "Git: stash" legt neue Dateien darin beiseite
        Path png = Files.createDirectories(dir.resolve("aussen")).resolve("befehle.png");
        ImageIO.write(new BufferedImage(60, 40, BufferedImage.TYPE_INT_RGB), "png", png.toFile());
        List<View> places = List.of(file("Befehle im Editor", repo.resolve("src/Main.java"), false),
                new View("Befehle im Terminal", () -> test.window.openTerminal(null, repo), () -> test.active() instanceof dev.gimbal.terminal.TerminalTab),
                file("Befehle im Bildeditor", png, true));
        List<dev.gimbal.core.AppCommand> all = Fx.get(() -> List.copyOf(test.app.commands.all()));
        for (View place : places) {
            for (dev.gimbal.core.AppCommand c : all) {
                show(place);
                lastClick = place.name() + ": " + c.id();
                act(lastClick, () -> test.app.commands.run(c));
            }
        }
        Fx.run(() -> test.app.settings.update(s -> s.companion.enabled = false));
    }
}
