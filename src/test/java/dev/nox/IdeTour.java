package dev.nox;

import dev.nox.editor.EditorTab;
import dev.nox.lsp.LspSession;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Prueft die IDE-Funktionen gegen den echten Java-Sprachserver. Laedt ihn beim ersten Mal herunter. */
public final class IdeTour extends Tour {
    private final Path project = Path.of(System.getProperty("tour.repo"));
    private final Path app1 = project.resolve("src/main/java/demo/App.java");
    private final Path greeter = project.resolve("src/main/java/demo/Greeter.java");

    public static final class Start {
        public static void main(String[] args) {
            launch(IdeTour.class, args);
        }
    }

    @Override
    public void start(Stage stage) {
        write(project.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>
                <groupId>demo</groupId><artifactId>demo</artifactId><version>1</version>
                <properties><maven.compiler.release>21</maven.compiler.release></properties></project>
                """);
        write(greeter, """
                package demo;

                public class Greeter {
                    /** Begruesst jemanden freundlich. */
                    public String greet(String name) {
                        return "Hallo " + name;
                    }
                }
                """);
        write(app1, """
                package demo;

                public class App {
                    public static void main(String[] args) {
                        Greeter greeter = new Greeter();
                        System.out.println(greeter.greet("Welt"));

                    }
                }
                """);
        super.start(stage);

        step(2.5, "ide-01-hinweis", () -> window.openFile(app1));
        if (!app.lsp.java().installed()) {
            await(240, "Java-Server eingerichtet", () -> app.lsp.java().installed() && banner("Vertrauen").isPresent(),
                    () -> banner("Einrichten").orElseThrow().fire());
        }
        await(120, "Server bereit", () -> app.lsp.sessions().stream().anyMatch(s -> s.state() == LspSession.State.READY),
                () -> banner("Vertrauen").orElseThrow().fire());
        step(1, "ide-02-bereit", () -> check("Projekt ohne Fehler", app.lsp.diagnostics().getOrDefault(app1, java.util.List.of()).isEmpty()));

        await(20, "Fehler wird erkannt", () -> hasProblem("int"), () -> {
            caretAfter("greet(\"Welt\"));\n");
            keys("        int zahl = \"text");
            press(KeyCode.END, false);
            keys(";");
        });
        step(1, "ide-03-fehler", () -> app.commands.run("problems.toggle"));

        await(20, "Vorschlaege nach dem Punkt", () -> suggestions().anyMatch(s -> s.startsWith("greet(")), () -> {
            app.commands.run("problems.toggle");
            replace("        int zahl = \"text\";", "        ");
            area().requestFocus();
            keys("greeter.");
        });
        await(10, "Vorschlag eingesetzt", () -> area().getText().contains("        greeter.greet("), () -> {
            keys("gre");
            later(1.2, () -> press(KeyCode.ENTER, false));
        });
        await(20, "Klasse aus anderem Paket vorgeschlagen", () -> suggestions().anyMatch(s -> s.startsWith("ArrayList")), () -> {
            replaceLine("greeter.greet(", "        var liste = new ");
            keys("ArrayLi");
        });
        await(10, "Import automatisch ergaenzt", () -> area().getText().contains("import java.util.ArrayList;"), () -> {
            selectSuggestion("ArrayList");
            press(KeyCode.ENTER, false);
        });

        await(20, "Korrektur fuer fehlende Methode", () -> menu("winken").isPresent(), () -> {
            replaceLine("var liste", "        greeter.winken();");
            later(2.5, () -> press(KeyCode.ENTER, false, false, true));
        });
        await(15, "Korrektur aendert die andere Datei", () -> text(greeter).contains("winken"), () -> menu("winken").orElseThrow().run());

        await(15, "Umbenennen in beiden Dateien", () -> text(greeter).contains("String begruessen(") && area().getText().contains("greeter.begruessen(\"Welt\")"), () -> {
            open(app1);
            area().moveTo(area().getText().indexOf("greet(\"Welt\")") + 2);
            press(KeyCode.F2, false);
            later(0.5, () -> {
                TextField f = renameField().orElseThrow();
                f.setText("begruessen");
                f.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            });
        });
        await(15, "Klasse umbenennen benennt die Datei um", () -> Files.exists(project.resolve("src/main/java/demo/Gruesser.java")) && !Files.exists(greeter), () -> {
            area().moveTo(area().getText().indexOf("Greeter") + 2);
            press(KeyCode.F2, false);
            later(0.5, () -> {
                TextField f = renameField().orElseThrow();
                f.setText("Gruesser");
                f.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            });
        });
        await(15, "Zur Definition in anderer Datei", () -> title().equals("Gruesser.java"), () -> {
            open(app1);
            area().moveTo(area().getText().indexOf("begruessen") + 2);
            press(KeyCode.F12, false);
        });
        await(20, "Quelltext einer Bibliotheksklasse", () -> title().startsWith("String") && area().getText().contains("class String"), () -> {
            area().moveTo(area().getText().indexOf("String") + 2);
            press(KeyCode.F12, false);
        });
        await(10, "Formatieren", () -> area().getText().contains("    public static void main"), () -> {
            open(app1);
            area().replaceText(area().getText().replace("    public static void main", " public   static void main"));
            press(KeyCode.F, true, false, true);
        });
        await(20, "Server sieht Aenderungen von aussen", () -> hasProblem("begruessen"), () -> {
            Path f = project.resolve("src/main/java/demo/Gruesser.java");
            window.tabs().stream().filter(t -> t.titleProperty().get().equals("Gruesser.java")).forEach(t -> {
                ((EditorTab) t).save();
                window.closeTab(t);
            });
            write(f, text(f).replace("begruessen(", "andersGenannt("));
        });
        step(1, "ide-04-ende", () -> press(KeyCode.S, true));
        next();
    }

    // ---------------------------------------------------------------- Helfer

    private static void write(Path p, String text) {
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String title() {
        return window.activeTabProperty().get().titleProperty().get();
    }

    private void open(Path p) {
        window.openFile(p);
    }

    /** Text aus dem Editor, wenn offen, sonst von der Platte. */
    private String text(Path p) {
        for (var t : window.tabs()) {
            if (t instanceof EditorTab e && e.file().equals(p)) return ((org.fxmisc.richtext.CodeArea) e.content().lookup(".code-area")).getText();
        }
        try {
            return Files.exists(p) ? Files.readString(p) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private Optional<Button> banner(String text) {
        return window.activeTabProperty().get().content().lookupAll(".editor-banner .button").stream()
                .map(Button.class::cast).filter(b -> text.equals(b.getText())).findFirst();
    }

    private boolean hasProblem(String text) {
        return app.lsp.diagnostics().getOrDefault(app1, java.util.List.of()).stream()
                .anyMatch(d -> d.getMessage().isLeft() && d.getMessage().getLeft().contains(text));
    }

    private void caretAfter(String text) {
        area().moveTo(area().getText().indexOf(text) + text.length());
    }

    private void replace(String from, String to) {
        int i = area().getText().indexOf(from);
        area().replaceText(i, i + from.length(), to);
        area().moveTo(i + to.length());
    }

    private void replaceLine(String containing, String to) {
        for (int i = 0; i < area().getParagraphs().size(); i++) {
            if (area().getText(i).stripLeading().startsWith(containing)) {
                area().replaceText(i, 0, i, area().getParagraphLength(i), to);
                area().moveTo(i, to.length());
                return;
            }
        }
        throw new IllegalStateException("Zeile fehlt: " + containing + "\n" + area().getText());
    }

    @SuppressWarnings("unchecked")
    private Optional<ListView<Object>> list() {
        return Window.getWindows().stream().filter(w -> w != stage && w.isShowing() && w.getScene() != null)
                .map(w -> w.getScene().getRoot().lookup(".completion-list")).filter(n -> n != null).map(n -> (ListView<Object>) n).findFirst();
    }

    private java.util.stream.Stream<String> suggestions() {
        return list().stream().flatMap(l -> l.getItems().stream()).map(o -> o.toString().replaceFirst("^Proposal\\[label=", ""));
    }

    private void selectSuggestion(String start) {
        ListView<Object> l = list().orElseThrow();
        for (int i = 0; i < l.getItems().size(); i++) {
            if (l.getItems().get(i).toString().startsWith("Proposal[label=" + start)) {
                l.getSelectionModel().select(i);
                return;
            }
        }
    }

    private Optional<Runnable> menu(String text) {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(Window::isShowing)
                .flatMap(m -> m.getItems().stream().filter(i -> i.getText() != null && i.getText().contains(text)).map(i -> (Runnable) () -> {
                    i.fire();
                    m.hide();
                })).findFirst();
    }

    private Optional<TextField> renameField() {
        return Window.getWindows().stream().filter(w -> w != stage && w.isShowing() && w.getScene() != null)
                .map(w -> (Node) w.getScene().getRoot().lookup(".rename-field")).filter(TextField.class::isInstance).map(TextField.class::cast).findFirst();
    }

    private static void later(double seconds, Runnable r) {
        javafx.animation.PauseTransition p = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(seconds));
        p.setOnFinished(e -> r.run());
        p.play();
    }
}
