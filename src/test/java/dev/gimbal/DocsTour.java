package dev.gimbal;

import dev.gimbal.viewer.PdfTab;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Macht die Bilder fuer docs/bilder, siehe scripts/docs-bilder.sh. */
public final class DocsTour extends Tour {
    private final Path repo = Path.of(System.getProperty("tour.repo"));

    public static final class Start {
        public static void main(String[] args) {
            launch(DocsTour.class, args);
        }
    }

    @Override
    public void start(Stage stage) {
        Path java = repo.resolve("src/main/java/demo/App.java");
        Path crash = repo.resolve("src/main/java/demo/Rechner.java");
        write(crash, """
                package demo;

                public class Rechner {
                    public static void main(String[] args) {
                        System.out.println(teile(10, 0));
                    }

                    static int teile(int a, int b) {
                        return a / b;
                    }
                }
                """);
        write(java, """
                package demo;

                import java.util.List;

                /** Begrüßt alle Gäste. */
                public class App {
                    record Gast(String name, int alter) {}

                    public static void main(String[] args) {
                        var gaeste = List.of(new Gast("Ada", 36), new Gast("Linus", 54));
                        for (Gast gast : gaeste) {
                            System.out.println("Hallo " + gast.name());
                        }
                        int anzahl = "zwei";
                    }
                }
                """);
        write(repo.resolve("ANLEITUNG.md"), """
                # Gästeliste

                Ein **kleines Beispiel** für die Vorschau.

                ## Starten

                ```java
                var gast = new Gast("Ada", 36);
                System.out.println(gast.name());
                ```

                - [x] Gäste anlegen
                - [ ] Gäste einladen

                | Name | Alter |
                |------|------:|
                | Ada | 36 |
                | Linus | 54 |

                > Mehr dazu in der [App](src/main/java/demo/App.java).
                """);
        pdf(repo.resolve("bericht.pdf"));
        // Ein zweites Projekt, damit die Bilder mehrere Spaces zeigen
        Path shop = repo.resolveSibling("shop");
        write(shop.resolve("package.json"), "{\"name\":\"shop\",\"scripts\":{\"start\":\"node index.js\",\"test\":\"node test.js\"}}\n");
        write(shop.resolve("index.js"), "console.log('Willkommen im Shop');\n");
        super.start(stage);

        step(4, "x-start", () -> { });
        step(1, "x-shop", () -> window.openFile(shop.resolve("index.js")));
        step(5, "x-warten", () -> window.openTerminal(app.shells.resolve("powershell"), repo));
        step(3, "terminal", () -> {
            app.commands.run("git.panel");
            window.currentTerminal().orElseThrow().view().session().send("git log --oneline --color\r");
        });
        step(1, "x-panel-zu", () -> app.commands.run("git.panel"));
        step(4, "x-langsam", () -> window.currentTerminal().orElseThrow().view().session().runCommand("git status --short; Start-Sleep 2"));
        step(3, "x-fehler", () -> window.currentTerminal().orElseThrow().view().session().runCommand("git checkout gibt-es-nicht"));
        step(1, "bloecke", () -> {
            // Maus ueber den fehlgeschlagenen Befehl, damit seine Aktionen zu sehen sind
            var view = window.currentTerminal().orElseThrow().view();
            javafx.event.Event.fireEvent(view, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED,
                    view.localToScene(300, 250).getX(), view.localToScene(300, 250).getY(), 0, 0, javafx.scene.input.MouseButton.NONE, 0,
                    false, false, false, false, false, false, false, false, false, false, null));
        });
        step(3, "x-viel", () -> window.currentTerminal().orElseThrow().view().session().runCommand("1..60 | ForEach-Object { 'Zeile ' + $_ }"));
        step(1, "x-bloecke-oben", () -> { });
        await(120, "x-editor", () -> !app.lsp.diagnostics().getOrDefault(java, List.of()).isEmpty(), () -> window.openFile(java, 11));
        step(1.5, "editor", () -> app.commands.run("problems.toggle"));
        await(60, "x-lauf", () -> app.lastRun.get() != null && !app.lastRun.get().locations().isEmpty(), () -> {
            app.commands.run("problems.toggle");
            window.openFile(crash);
            after(1.5, () -> press(KeyCode.F5, false));
        });
        step(1.5, "letzter-lauf", () -> { });
        Path party = repo.resolveSibling("feier").resolve("Feier.java");
        write(party, """
                import java.util.*;

                public class Feier {
                    record Gast(String name, int alter) {}

                    public static void main(String[] args) {
                        var gaeste = new ArrayList<>(List.of(new Gast("Ada", 36), new Gast("Linus", 54)));
                        int summe = 0;
                        for (Gast gast : gaeste) {
                            summe += gast.alter();
                        }
                        System.out.println("Im Schnitt " + summe / gaeste.size());
                    }
                }
                """);
        await(60, "x-debug", () -> app.debug.locationProperty().get() != null, () -> {
            app.settings.update(s -> s.files.problemsHeight = 220);
            app.breakpoints.toggle(party, 10);
            window.openFile(party);
            app.commands.run("debug.start");
        });
        step(1.5, "x-debug-weiter", () -> app.commands.run("debug.continue"));
        step(1.5, "debugger", () -> {
            var tree = (javafx.scene.control.TreeView<?>) window.lookup(".debug-panel .tree-view");
            tree.getRoot().getChildren().stream().filter(t -> !t.isLeaf()).skip(1).forEach(t -> t.setExpanded(true));
        });
        step(2, "x-debug-ende", () -> {
            app.breakpoints.clear();
            app.commands.run("debug.stop");
        });
        step(2, "markdown", () -> {
            app.commands.run("problems.toggle");
            window.openFile(repo.resolve("ANLEITUNG.md"));
        });
        step(2, "x-pdf", () -> window.openFile(repo.resolve("bericht.pdf")));
        step(2, "pdf", () -> ((PdfTab) window.activeTabProperty().get()).search("Gast"));
        step(2.5, "suche", () -> {
            window.openFile(java);
            app.commands.run("search.project");
            window.searchPanel().focus("gast");
        });
        dev.gimbal.terminal.RunResult[] before = {null};
        await(180, "x-build", () -> app.lastRun.get() != before[0], () -> {
            app.commands.run("explorer.toggle");
            before[0] = app.lastRun.get();
            window.split(window.currentTerminal().orElseThrow());
            app.commands.run("view.focusOther");
            app.commands.run("run.build");
        });
        step(2, "geteilt", () -> { });
        step(2, "kuerzel", () -> {
            window.unsplit();
            app.commands.run("problems.toggle");
            app.commands.run("settings.open");
            settings("Shortcuts");
        });
        step(2, "einstellungen-terminal", () -> settings("Terminal"));
        step(2, "x-terminal-anders", () -> app.settings.update(s -> {
            s.terminal.fontSize = 22;
            s.terminal.lineHeight = 1.4;
            s.terminal.cursorStyle = dev.gimbal.core.Settings.CursorStyle.BLOCK;
            s.terminal.blocks = false;
        }));
        step(2, "x-terminal-riesig", () -> app.settings.update(s -> {
            s.terminal.fontSize = 32;
            s.terminal.lineHeight = 1.8;
            s.terminal.blocks = true;
        }));
        step(2, "einstellungen-editor", () -> {
            app.settings.update(s -> s.terminal = new dev.gimbal.core.Settings.Terminal());
            settings("Editor");
        });
        step(2, "x-editor-anders", () -> app.settings.update(s -> {
            s.editor.wordWrap = true;
            s.editor.tabSize = 8;
            s.editor.insertSpaces = false;
        }));
        step(3, "companion", () -> {
            app.settings.update(s -> s.editor = new dev.gimbal.core.Settings.Editor());
            settings("Companion");
        });
        step(4, "startseite", () -> {
            for (String[] p : new String[][]{{"blog", "package.json", "{}"}, {"wetter-api", "go.mod", "module wetter"}}) {
                write(repo.resolveSibling(p[0]).resolve(p[1]), p[2]);
                app.history.visit(repo.resolveSibling(p[0]));
            }
            app.commands.run("home.open");
            app.commands.run("explorer.toggle");
        });
        step(1, "startseite-anordnen", () -> ((dev.gimbal.home.HomeTab) window.activeTabProperty().get()).setEditing(true));
        step(1, "x-fertig", () -> ((dev.gimbal.home.HomeTab) window.activeTabProperty().get()).setEditing(false));
        step(2, "x-home-hell", () -> app.settings.update(s -> s.appearance.theme = "daylight"));
        step(2, "x-home-schmal", () -> stage.setWidth(760));
        step(2, "x-paper", () -> {
            stage.setWidth(1180);
            app.settings.update(s -> s.appearance.theme = "paper");
            app.commands.run("explorer.toggle");
            window.openFile(java);
        });
        step(5, "x-ohne-git", () -> {
            window.openTerminal(app.shells.resolve("powershell"), repo.resolveSibling("blog"));
            app.commands.run("git.panel");
        });
        next();
    }

    private static void write(Path p, String text) {
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void pdf(Path target) {
        String[] lines = {"Der erste Gast kam kurz nach acht.", "Um neun waren alle da, vom jüngsten bis zum ältesten Gast.",
                "", "Ergebnis", "Jeder Gast wurde begrüßt. Es gab keine Fehler."};
        try (PDDocument d = new PDDocument()) {
            for (int page = 1; page <= 3; page++) {
                PDPage p = new PDPage(PDRectangle.A4);
                d.addPage(p);
                try (PDPageContentStream c = new PDPageContentStream(d, p)) {
                    c.beginText();
                    c.setFont(new PDType1Font(FontName.HELVETICA_BOLD), 22);
                    c.newLineAtOffset(72, 750);
                    c.showText("Bericht, Teil " + page);
                    c.setFont(new PDType1Font(FontName.HELVETICA), 13);
                    c.newLineAtOffset(0, -20);
                    for (String line : lines) {
                        c.newLineAtOffset(0, -22);
                        c.showText(line);
                    }
                    c.endText();
                }
            }
            d.save(target.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void settings(String page) {
        ((dev.gimbal.settings.SettingsTab) window.activeTabProperty().get()).select(page);
    }
}
