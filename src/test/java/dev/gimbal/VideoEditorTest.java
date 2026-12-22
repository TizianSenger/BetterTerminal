package dev.gimbal;

import dev.gimbal.media.Films;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Videos bearbeiten in der echten App. Das Video ist 4 s lang, 320 x 240, links rot, rechts blau. Braucht FFmpeg. */
@EnabledIf("dev.gimbal.media.Films#available")
class VideoEditorTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp test;
    private static Path master;
    private Path file;

    @BeforeAll
    static void launch() throws Exception {
        master = Films.film(dir.resolve("master.mp4"));
        test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false},\"appearance\":{\"animations\":false}}");
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @BeforeEach
    void openEditor() throws Exception {
        file = Files.createTempDirectory(dir, "v").resolve("film.mp4");
        Files.copy(master, file);
        edit(file);
    }

    @AfterEach
    void leave() throws Exception {
        if (Fx.get(() -> test.active() instanceof MediaTab t && t.editing())) {
            while (!Fx.get(() -> button("Undo").isDisabled())) command("undo");
        }
        test.reset();
    }

    private static void edit(Path p) throws Exception {
        Fx.run(() -> test.window.openFile(p));
        Fx.await("offen", 10, () -> test.active() instanceof MediaTab t && t.file().equals(p));
        Fx.run(() -> test.app.commands.run("media.edit"));
        Fx.await("Editor", 20, () -> test.active() instanceof MediaTab t && t.editing());
        layout();
    }

    private static void layout() throws Exception {
        Fx.run(() -> {
            test.window.applyCss();
            test.window.layout();
        });
    }

    private static ButtonBase button(String name) {
        var all = test.active().content().lookupAll("*").stream().filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast).toList();
        return all.stream().filter(b -> name.equals(b.getText())).findFirst()
                .or(() -> all.stream().filter(b -> b.getAccessibleText() != null && b.getAccessibleText().startsWith(name)).findFirst())
                .orElseThrow(() -> new AssertionError("kein Knopf " + name));
    }

    private static void click(String name) throws Exception {
        Fx.run(() -> button(name).fire());
        layout();
    }

    private static void command(String name) throws Exception {
        Fx.run(() -> test.app.commands.run("media." + name));
        layout();
    }

    private static Node find(String style) {
        return test.active().content().lookup(style);
    }

    private static void press(KeyCode code) throws Exception {
        Fx.run(() -> find(".wave-view").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** Zieht ueber ein Element, Angaben als Anteil seiner Groesse. */
    private static void drag(String style, double x1, double y1, double x2, double y2) throws Exception {
        Fx.run(() -> {
            Node n = find(style);
            var b = n.localToScene(n.getLayoutBounds());
            TestApp.mouse(n, MouseEvent.MOUSE_PRESSED, b.getMinX() + x1 * b.getWidth(), b.getMinY() + y1 * b.getHeight());
            if (x1 != x2 || y1 != y2) TestApp.mouse(n, MouseEvent.MOUSE_DRAGGED, b.getMinX() + x2 * b.getWidth(), b.getMinY() + y2 * b.getHeight());
            TestApp.mouse(n, MouseEvent.MOUSE_RELEASED, b.getMinX() + x2 * b.getWidth(), b.getMinY() + y2 * b.getHeight());
        });
    }

    private static void select(double from, double to) throws Exception {
        drag(".wave-view", from, 0.92, to, 0.92); // unter der Spur mit den Texten
    }

    private static void assertShows(String text) throws Exception {
        Fx.await(text, 5, () -> TestApp.text(test.active().content()).contains(text));
    }

    private static Button dialogButton(String text) {
        return Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream()).map(Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElse(null);
    }

    private static void answer(Runnable action, String button) throws Exception {
        javafx.application.Platform.runLater(action);
        Fx.await("Rueckfrage " + button, 5, () -> dialogButton(button) != null);
        Fx.run(() -> dialogButton(button).fire());
    }

    @Test
    void cutsAndOverwrites() throws Exception {
        select(0.25, 0.5);
        assertShows("selected 0:01.0");
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("320x240, 3 s, sound", Films.describe(file));
        try (var left = Files.list(file.getParent())) {
            assertEquals(1, left.count(), "keine Zwischendateien");
        }
    }

    /** Ist vorn etwas herausgeschnitten, zeigt der Text seine Zeit wie die Uhr der Zeitleiste, nicht wie in der Aufnahme. */
    @Test
    void textTimesFollowTheCut() throws Exception {
        select(0, 0.25);
        press(KeyCode.DELETE);
        assertShows("/ 0:03.0");
        select(0.5, 0.5);
        command("text");
        click("Classic");
        assertShows("0:01.5 to 0:03.0");
    }

    @Test
    void cropsTurnsAndChangesSpeed() throws Exception {
        click("Crop");
        drag(".video-stage", 0.5, 0.5, 0.9, 0.9);
        assertFalse(Fx.get(() -> button("Undo").isDisabled()));
        click("Remove crop");
        Fx.run(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<Object> ratio = (ComboBox<Object>) find(".combo-box");
            ratio.setValue(ratio.getItems().get(1)); // 1:1
        });
        drag(".video-stage", 0.5, 0.5, 0.52, 0.5); // den Rahmen verschieben
        press(KeyCode.ESCAPE);
        Fx.run(() -> assertFalse(((ToggleButton) button("Crop")).isSelected()));
        click("Rotate");
        Fx.run(() -> test.active().content().lookupAll(".combo-box").stream().map(ComboBox.class::cast)
                .filter(c -> "Speed".equals(c.getAccessibleText())).forEach(c -> speed(c, 2.0)));
        click("Mute");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("240x240, 2 s, silent", Films.describe(file));
    }

    /** "Keep only" behaelt die Auswahl; ohne Auswahl bleibt nichts uebrig, das sagt der Editor. Abspielen endet am Ende. */
    @Test
    void keepsOnlyTheSelectionAndPlaysToTheEnd() throws Exception {
        select(0.25, 0.5);
        click("Keep only");
        assertShows("/ 0:01.0");
        Fx.run(() -> test.app.commands.run("media.adjust"));
        Fx.run(() -> test.app.commands.run("media.adjust"));
        select(0.8, 0.8);
        press(KeyCode.SPACE);
        Fx.await("am Ende angehalten", 10, () -> TestApp.text(find(".media-bar")).contains("0:01.0 / 0:01.0"));
    }

    /** Bild im Bild ueber das Menue: ein Video dazu, in eine andere Ecke, groesser, wieder weg; in der Vorschau ein Rahmen. */
    @Test
    void addsAPictureInThePicture() throws Exception {
        Path green = dir.resolve("gruen-" + System.nanoTime() + ".mp4");
        Films.run(java.util.List.of("-f", "lavfi", "-i", "color=green:s=160x90:r=25:d=2", "-c:v", "libopenh264", green.toString()));
        dev.gimbal.ui.Native.replace(new dev.gimbal.ui.Native.Answers() {
            public java.io.File save(javafx.stage.FileChooser c, Window w) { return null; }
            public java.io.File open(javafx.stage.FileChooser c, Window w) { return green.toFile(); }
            public java.util.List<java.io.File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public java.io.File folder(javafx.stage.DirectoryChooser c, Window w) { return null; }
            public void outside(String what, dev.gimbal.ui.Native.Action system) { }
        });
        try {
            select(0.25, 0.75);
            javafx.scene.control.MenuButton pip = Fx.get(() -> (javafx.scene.control.MenuButton) test.active().content().lookupAll(".menu-button").stream()
                    .filter(n -> "Picture in picture".equals(n.getAccessibleText())).findFirst().orElseThrow());
            Fx.run(() -> pip.getItems().get(0).fire());
            Fx.await("eingefuegt", 10, () -> TestApp.text(test.window.lookup(".toast-layer")).contains("shows in the bottom right corner"));
            select(0.5, 0.5);
            Fx.await("Rahmen in der Vorschau", 5, () -> find(".video-inset") != null);
            // Das Menue baut sich beim Oeffnen neu: Ecke, Groesse, Entfernen fuer das eingefuegte Video
            Fx.run(() -> pip.getOnShowing().handle(null));
            javafx.scene.control.Menu own = Fx.get(() -> (javafx.scene.control.Menu) pip.getItems().get(1));
            Fx.run(() -> own.getItems().stream().filter(i -> "Top left".equals(i.getText())).findFirst().orElseThrow().fire());
            Fx.run(() -> pip.getOnShowing().handle(null));
            Fx.run(() -> ((javafx.scene.control.Menu) pip.getItems().get(1)).getItems().stream().filter(i -> "50 % wide".equals(i.getText())).findFirst().orElseThrow().fire());
            select(0.5, 0.5);
            Fx.await("oben links und groesser", 5, () -> find(".video-inset") != null && find(".video-inset").getLayoutY() < 50);
            answer(() -> test.app.commands.run("media.save"), "Overwrite");
            Fx.await("wieder im Betrachter", 60, () -> test.active() instanceof MediaTab t && !t.editing());
            assertEquals("320x240, 4 s, sound", Films.describe(file));
            edit(file);
            select(0.25, 0.75);
            Fx.run(() -> pip.getItems().get(0).fire()); // altes Menue: fuegt im neuen Editor nichts ein
        } finally {
            dev.gimbal.ui.Native.replace(null);
        }
    }

    /** Mit Auswahl gilt das Tempo nur fuer sie: zwei Sekunden in Zeitlupe machen aus vier Sekunden sechs. */
    @Test
    void slowMotionForTheSelection() throws Exception {
        select(0.25, 0.75);
        assertShows("selected 0:02.0");
        Fx.run(() -> test.active().content().lookupAll(".combo-box").stream().map(ComboBox.class::cast)
                .filter(c -> "Speed".equals(c.getAccessibleText())).forEach(c -> {
                    assertEquals("Speed of the selection", c.getTooltip().getText());
                    speed(c, 0.5);
                }));
        Fx.await("gemeldet", 5, () -> TestApp.text(test.window.lookup(".toast-layer")).contains("The selection plays at 0.5×"));
        select(0, 0);
        press(KeyCode.SPACE); // die Vorschau laeuft durch die Zeitlupe
        Thread.sleep(1500);
        press(KeyCode.SPACE);
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        try {
            Fx.await("wieder im Betrachter", 60, () -> test.active() instanceof MediaTab t && !t.editing());
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ": " + Fx.get(() -> TestApp.text(test.window.lookup(".toast-layer")) + " | " + test.app.activity.recent()), e);
        }
        assertEquals("320x240, 6 s, sound", Films.describe(file));
    }

    @SuppressWarnings("unchecked")
    private static void speed(ComboBox<?> box, double value) {
        ((ComboBox<Double>) box).setValue(value);
    }

    @Test
    void playsOverTheCut() throws Exception {
        select(0.2, 0.8);
        press(KeyCode.DELETE);
        assertShows("/ 0:01.6");
        select(0, 0);
        press(KeyCode.SPACE);
        Fx.await("bis zum Ende", 20, () -> TestApp.text(find(".media-bar")).contains("0:01.6 / 0:01.6"));
        press(KeyCode.J);
        assertShows("0:00.0 / 0:01.6");
        press(KeyCode.L);
        press(KeyCode.I);
        press(KeyCode.O);
        press(KeyCode.ESCAPE);
        press(KeyCode.K);
    }

    @Test
    void savesAFrameAndOpensItAsImage() throws Exception {
        select(0.5, 0.5);
        click("Save this frame");
        Fx.await("als Bild", 15, () -> test.active() instanceof ImageTab t && t.file().getFileName().toString().equals("film-frame.png"));
        Fx.run(() -> test.window.openFile(file));
        select(1, 1); // auch ganz am Ende gibt es ein Bild
        click("Save this frame");
        Fx.await("zweites Bild", 15, () -> test.active() instanceof ImageTab t && t.file().getFileName().toString().equals("film-frame-2.png"));
        Fx.run(() -> test.window.openFile(file));
    }

    @Test
    void showsTheExportCommand() throws Exception {
        command("saveAs");
        assertShows("Quick and without loss");
        click("Copy command");
        Fx.run(() -> assertTrue(javafx.scene.input.Clipboard.getSystemClipboard().getString().startsWith("ffmpeg -ss 0.000 -i ")));
        click("Rotate");
        assertShows("encoded again");
        command("saveAs");
        Fx.run(() -> assertFalse(find(".studio-side").isVisible()));
    }

    private static Slider slider(String name) {
        return test.active().content().lookupAll(".slider").stream().map(Slider.class::cast)
                .filter(s -> name.equals(s.getAccessibleText())).findFirst().orElseThrow(() -> new AssertionError("kein Regler " + name));
    }

    /** Farbe des Bildes mit Look, links in der Mitte; -1 = es ist keins zu sehen. */
    private static int graded() {
        ImageView view = (ImageView) find(".video-stage").lookupAll("*").stream().filter(n -> n instanceof ImageView && n.getParent() == find(".video-stage")).findFirst().orElseThrow();
        if (!view.isVisible() || view.getImage() == null) return -1;
        return view.getImage().getPixelReader().getArgb((int) view.getImage().getWidth() / 5, (int) view.getImage().getHeight() / 2) & 0xFFFFFF;
    }

    @Test
    void showsLooksWhilePlayingAndExportsThem() throws Exception {
        Fx.await("Looks", 15, () -> test.active().content().lookupAll(".look-card").size() > 10);
        Fx.run(() -> test.active().content().lookupAll(".look-card").stream().map(Button.class::cast).filter(b -> "Black & white".equals(b.getText())).findFirst().orElseThrow().fire());
        command("effects");
        Fx.await("graues Bild", 10, () -> {
            int c = graded();
            return c > 0 && Math.abs((c >> 16 & 0xFF) - (c & 0xFF)) < 8;
        });
        Fx.run(() -> {
            button("Compare").getOnMousePressed().handle(null);
            assertEquals(-1, graded(), "gedrueckt: das Original");
            button("Compare").getOnMouseReleased().handle(null);
            slider("Fade in").setValue(1);
        });
        press(KeyCode.SPACE);
        Fx.await("laeuft und bleibt grau", 10, () -> {
            int c = graded();
            return !TestApp.text(find(".media-bar")).contains("0:00.0 /") && Math.abs((c >> 16 & 0xFF) - (c & 0xFF)) < 8;
        });
        press(KeyCode.SPACE);
        Fx.run(() -> {
            ((javafx.scene.control.CheckBox) test.active().content().lookup(".media-panel .check-box")).fire();
        });
        command("light");
        Fx.await("Auto", 10, () -> {
            button("Auto").fire();
            return slider("Exposure").getValue() != 0;
        });
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("wieder im Betrachter", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("320x240, 4 s, sound", Films.describe(file));
    }

    @Test
    void writesTextIntoTheVideo() throws Exception {
        select(0.25, 0.25);
        command("text");
        click("Classic");
        Fx.run(() -> {
            TextArea text = (TextArea) find(".media-panel .text-area");
            text.setText("H");
            text.setText("Hallo");
        });
        assertShows("0:01.0 to 0:04.0");
        assertTrue(Fx.get(() -> titlesShown() == 1));
        select(0.5, 0.5);
        click("Ends here");
        assertShows("0:01.0 to 0:02.0");
        select(0.1, 0.1);
        assertEquals(0, Fx.get(VideoEditorTest::titlesShown), "vorher ist er nicht zu sehen");
        click("Starts here");
        assertShows("0:00.4 to 0:02.0");
        Fx.run(() -> slider("Size").setValue(0.2));
        click("Neon"); // aendert den ausgewaehlten Text
        assertEquals(1, Fx.get(VideoEditorTest::titlesShown));
        click("Top left");
        command("undo");
        command("undo");
        command("undo");
        Fx.run(() -> assertEquals(0.08, slider("Size").getValue(), 1e-6));
        click("Center");
        drag(".video-stage", 0.5, 0.5, 0.5, 0.4); // im Bild ziehen
        command("undo");
        drag(".video-stage", 0.5, 0.5, 0.5, 0.45); // sitzt also wieder in der Mitte
        command("undo");
        command("undo");
        click("Delete text");
        assertEquals(0, Fx.get(VideoEditorTest::titlesShown));
        command("undo");
        assertEquals(1, Fx.get(VideoEditorTest::titlesShown));
        command("saveAs");
        Fx.run(() -> assertTrue(button("Copy command").isDisabled(), "der Befehl allein genuegt hier nicht"));
    }

    private static int titlesShown() {
        return (int) find(".video-stage").lookupAll("*").stream().filter(n -> n instanceof ImageView && n.getParent() != find(".video-stage") && n.getParent().isVisible()).count();
    }

    @Test
    void addsMusicAndCalculatesAPreview() throws Exception {
        command("sound");
        Fx.run(() -> {
            button("Clear voice").fire();
            assertTrue(slider("Noise reduction").getValue() > 0);
        });
        Path song = dev.gimbal.media.Wavs.write(dir.resolve("musik.wav"), 8000, 16, 1, 1, t -> 0.2 * dev.gimbal.media.Wavs.sine(300, t));
        dev.gimbal.media.VideoEditor editor = Fx.get(() -> (dev.gimbal.media.VideoEditor) find(".video-editor"));
        Fx.run(() -> editor.setMusic(song));
        Fx.await("Musik", 10, () -> TestApp.text(test.active().content()).contains("musik.wav"));
        Fx.run(() -> slider("Music volume").setValue(-3));
        Fx.run(() -> editor.setMusic(dir.resolve("gibt-es-nicht.mp3")));
        Fx.await("Meldung", 10, () -> TestApp.text(test.stage.getScene().getRoot()).contains("Can't use gibt-es-nicht.mp3"));
        command("preview");
        Fx.await("Vorschau", 30, () -> find(".video-preview").isVisible());
        layout();
        press(KeyCode.ESCAPE);
        Fx.run(() -> assertFalse(find(".video-preview").isVisible()));
        click("Remove music");
        assertShows("No music");
        click("Reset");
        Fx.run(() -> assertEquals(0, slider("Noise reduction").getValue()));
    }

    @Test
    void movesTextInTheTimeline() throws Exception {
        command("text");
        click("Name tag");
        assertShows("0:00.0 to 0:03.0");
        dragText(0.3, 0.5);
        assertShows("0:00.8 to 0:03.8");
        dragText(0.948, 0.7);
        assertShows("0:00.8 to 0:02.8");
        command("undo");
        assertShows("0:00.8 to 0:03.8");
    }

    /**
     * Zieht am Balken mit dem Text. Suchen und Ziehen in einem Schritt: Kaemen dazwischen die Vorschaubilder an, laege
     * der Balken schon tiefer, und gezogen wuerde daneben.
     */
    private static void dragText(double from, double to) throws Exception {
        Fx.run(() -> {
            double y = row();
            Node n = find(".wave-view");
            var b = n.localToScene(n.getLayoutBounds());
            TestApp.mouse(n, MouseEvent.MOUSE_PRESSED, b.getMinX() + from * b.getWidth(), b.getMinY() + y * b.getHeight());
            TestApp.mouse(n, MouseEvent.MOUSE_DRAGGED, b.getMinX() + to * b.getWidth(), b.getMinY() + y * b.getHeight());
            TestApp.mouse(n, MouseEvent.MOUSE_RELEASED, b.getMinX() + to * b.getWidth(), b.getMinY() + y * b.getHeight());
        });
    }

    /** Wo der Balken mit dem Text liegt: unter Zeitmarken und Vorschaubildern. Die kommen spaeter und schieben ihn tiefer. */
    private static double textRow() throws Exception {
        return Fx.get(VideoEditorTest::row);
    }

    /** Wie {@link #textRow}, aber schon auf dem JavaFX-Thread. */
    private static double row() {
        Node wave = find(".wave-view");
        double h = wave.getLayoutBounds().getHeight();
        for (double at = 0.02; at < 1; at += 0.02) {
            var b = wave.localToScene(wave.getLayoutBounds());
            TestApp.mouse(wave, MouseEvent.MOUSE_MOVED, b.getMinX() + 0.45 * b.getWidth(), b.getMinY() + at * h);
            if (wave.getCursor() == javafx.scene.Cursor.OPEN_HAND) return at + 0.02;
        }
        throw new AssertionError("kein Balken in der Zeitleiste");
    }

    @Test
    void enhancesAndComparesSideBySide() throws Exception {
        command("enhance");
        Fx.await("Karte erkannt", 30, () -> TestApp.text(find(".studio-side")).matches("(?s).*(graphics card calculates|graphics card does|No suitable).*"));
        click("Full HD");
        click("60 fps");
        command("compare");
        Fx.run(() -> assertTrue(find(".compare-handle").getParent().isVisible()));
        command("compare");
        command("undo");
        Fx.run(() -> assertFalse(button("60 fps").getStyleClass().contains("active")));
        command("areas");
        click("Soft background");
        drag(".video-stage", 0.5, 0.5, 0.6, 0.5);
        command("saveAs");
        assertShows("encoded again");
    }

    @Test
    void cutsPauses() throws Exception {
        test.reset();
        Path talk = Films.talk(dir.resolve("rede.mp4"));
        edit(talk);
        Fx.await("geschnitten", 20, () -> {
            if (!button("Undo").isDisabled()) return true;
            button("Cut pauses").fire();
            return false;
        });
        assertShows("/ 0:02.4");
    }

    @Test
    void savesWhileClosing() throws Exception {
        click("Rotate");
        answer(() -> test.window.closeTab(test.active()), "Cancel");
        answer(() -> button("Cancel").fire(), "Discard");
        Fx.await("Betrachter", 5, () -> !((MediaTab) test.active()).editing());
        edit(file);
        click("Rotate");
        answer(() -> test.window.closeTab(test.active()), "Save");
        Fx.await("Tab schliesst sich", 30, () -> !(test.active() instanceof MediaTab));
        assertEquals("240x320, 4 s, sound", Films.describe(file));
    }

    @Test
    void convertsWhatJavaFxCannotPlay() throws Exception {
        test.reset();
        Path mkv = Films.convert(master, dir.resolve("aufnahme.mkv"));
        Fx.run(() -> test.window.openFile(mkv));
        // Erst wandelt FFmpeg um; neben allen anderen Tests dauert das manchmal laenger als 20 s
        Fx.await("spielt", 40, () -> test.active() instanceof MediaTab t && "PLAYING".equals(t.status()));
        edit(mkv);
        click("Rotate");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("gespeichert", 30, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("240x320, 4 s, sound", Films.describe(mkv));
        Path mpg = Films.convert(master, dir.resolve("alt.mpg"));
        edit(mpg);
        click("Rotate");
        command("save"); // MPG kann Gimbal nur lesen
        assertShows("Choose name");
    }

    @Test
    void editsOtherSoundFormats() throws Exception {
        test.reset();
        Path mp3 = Films.convert(master, dir.resolve("lied.mp3"));
        edit(mp3);
        select(0, 0.5);
        press(KeyCode.DELETE);
        assertShows("/ 0:02.0");
        answer(() -> test.app.commands.run("media.save"), "Overwrite");
        Fx.await("gespeichert", 20, () -> test.active() instanceof MediaTab t && !t.editing());
        assertEquals("2 s, sound", Films.describe(mp3));
        for (String name : new String[]{"lied.ogg", "lied.flac", "lied.m4a"}) {
            Path other = Films.convert(master, dir.resolve(name));
            edit(other);
            click("Fade in");
            answer(() -> test.app.commands.run("media.save"), "Overwrite");
            Fx.await("gespeichert", 20, () -> test.active() instanceof MediaTab t && !t.editing());
            assertEquals("4 s, sound", Films.describe(other), name);
        }
    }
}
