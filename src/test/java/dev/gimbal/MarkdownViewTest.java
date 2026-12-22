package dev.gimbal;

import dev.gimbal.editor.MarkdownView;
import dev.gimbal.ui.Native;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Die Vorschau fuer Markdown mit allem, was in einer README vorkommt: Bilder (vorhanden, fehlend, kaputt, in HTML),
 * HTML-Auszeichnungen, nackte Adressen, Trennlinien, Spruenge zu Ueberschriften, Links auf Dateien und ins Netz, und
 * das Mitlaufen mit dem Quelltext.
 */
class MarkdownViewTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static final List<String> opened = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return null; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return null; }
            public void outside(String what, Native.Action system) { opened.add(what); }
        });
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static void click(Node n) {
        n.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, false, false, true, null));
    }

    private static Text text(Node root, String part) {
        return root.lookupAll("Text").stream().filter(n -> n instanceof Text t && t.getText().contains(part)).map(Text.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError(part + " fehlt: " + TestApp.text(root)));
    }

    @Test
    void showsEverythingAReadmeHas() throws Exception {
        java.awt.image.BufferedImage png = new java.awt.image.BufferedImage(20, 10, java.awt.image.BufferedImage.TYPE_INT_RGB);
        javax.imageio.ImageIO.write(png, "png", dir.resolve("bild.png").toFile());
        Files.writeString(dir.resolve("kaputt.png"), "kein Bild");
        Files.writeString(dir.resolve("andere.md"), "# Andere\n");
        StringBuilder long_ = new StringBuilder();
        for (int i = 0; i < 80; i++) long_.append("Absatz ").append(i).append(" mit etwas Text.\n\n");
        String markdown = """
                # Anfang

                Text mit <b>fett</b>, <i>schraeg</i>, <kbd>Ctrl</kbd>,<br>Umbruch und <span>unbekannt</span>, \
                dazu https://example.com/nackt. und [ein Sprung](#ende) sowie [Datei](andere.md) und [Netz](https://example.com/netz).

                ![Bild](bild.png) ![fehlt](gibt-es-nicht.png) ![kaputt](kaputt.png) <img src="bild.png">

                ---

                <p align="center">
                  Mitte <img src="bild.png" width="20"> und <img src="fehlt.png">
                </p>

                [verweis]: https://example.com/verweis

                """ + long_ + "## Ende\n\nSchluss mit `code` und [Mail](mailto:a@example.com).\n";
        MarkdownView view = Fx.get(() -> {
            MarkdownView v = new MarkdownView(app.app, dir);
            Stage stage = new Stage();
            stage.setScene(new Scene(v, 600, 400));
            stage.show();
            v.show(markdown);
            return v;
        });
        Fx.await("gezeigt", 10, () -> TestApp.text(view.getContent()).contains("Schluss"));
        Fx.await("Bilder geladen", 10, () -> view.lookupAll("ImageView").stream().anyMatch(n -> ((javafx.scene.image.ImageView) n).getImage() != null));
        String all = Fx.get(() -> TestApp.text(view.getContent()));
        assertTrue(all.contains("[Image: fehlt]"), all);
        Fx.await("kaputtes Bild gemeldet", 10, () -> TestApp.text(view.getContent()).contains("kaputt.png can't be read"));
        assertNotNull(Fx.get(() -> view.lookup(".md-rule")), "Trennlinie");
        assertFalse(all.contains("verweis"), "Link-Definitionen sind unsichtbar");

        // Klicks: Sprung nach unten, Datei, Netz, Mail, nackte Adresse
        Fx.run(() -> view.setVvalue(0));
        Fx.run(() -> click(text(view.getContent(), "ein Sprung")));
        Fx.await("gesprungen", 5, () -> view.getVvalue() > 0.5);
        Fx.run(() -> click(text(view.getContent(), "Netz")));
        Fx.run(() -> click(text(view.getContent(), "Mail")));
        Fx.run(() -> click(text(view.getContent(), "https://example.com/nackt")));
        Fx.run(() -> click(text(view.getContent(), "[Image: fehlt]")));
        assertTrue(opened.containsAll(List.of("https://example.com/netz", "mailto:a@example.com", "https://example.com/nackt")), opened.toString());
        Fx.run(() -> click(text(view.getContent(), "Datei")));
        Fx.await("Datei offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().getFileName().toString().equals("andere.md"));

        // Mitlaufen mit dem Quelltext: oben, mitten drin, hinter dem Ende
        Fx.run(() -> {
            java.lang.reflect.Method follow = MarkdownView.class.getDeclaredMethod("follow", double.class, double.class);
            follow.setAccessible(true);
            follow.invoke(view, 0.0, 0.0);
            follow.invoke(view, 60.0, 0.5);
            follow.invoke(view, 10_000.0, 0.5);
        });
        // Nur ein Absatz geaendert: Der Rest bleibt, wie er ist
        Node first = Fx.get(() -> text(view.getContent(), "Anfang"));
        Fx.run(() -> view.show(markdown.replace("Absatz 3 ", "Absatz drei ")));
        assertSame(first, Fx.get(() -> text(view.getContent(), "Anfang")), "unveraenderte Teile werden wiederverwendet");
        Fx.run(() -> view.getScene().getWindow().hide());
        app.reset();
        TestApp.assertNoErrors();
    }
}
