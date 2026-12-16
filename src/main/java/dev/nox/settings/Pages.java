package dev.nox.settings;

import dev.nox.core.AppCommand;
import dev.nox.core.Async;
import dev.nox.core.CommandRegistry;
import dev.nox.core.Settings;
import dev.nox.core.Settings.CursorStyle;
import dev.nox.core.Settings.PromptStyle;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.git.GitPrompt;
import dev.nox.git.GitSegment;
import dev.nox.git.GitStatus;
import dev.nox.lsp.JavaServer;
import dev.nox.lsp.ServerSpec;
import dev.nox.terminal.ShellProfile;
import dev.nox.theme.Theme;
import dev.nox.ui.Ui;
import dev.nox.weather.PlacePicker;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Die eingebauten Einstellungsseiten. */
public final class Pages {
    private Pages() {}

    // ---------------------------------------------------------------- Aussehen

    public static Node appearance(AppContext app) {
        Form f = new Form(app.settings, "Aussehen", "Änderungen gelten sofort.");
        FlowPane themes = new FlowPane(14, 14);
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            themes.getChildren().clear();
            for (Theme t : app.themes.all()) {
                themes.getChildren().add(themeCard(t, t == app.themes.current(), () -> {
                    app.settings.update(s -> s.appearance.theme = t.id());
                    render[0].run();
                }));
            }
        };
        render[0].run();
        f.add(new VBox(10, Ui.label("Theme", "section-title"), themes));
        f.section("Eigene Themes", Form.row("Themes-Ordner",
                "Lege eine JSON-Datei nach dem Muster der eingebauten Themes in " + app.dirs.themes() + " ab.",
                new HBox(8, Ui.button("Ordner öffnen", "fth-folder", () -> app.workspace().openUrl(app.dirs.themes().toUri().toString())),
                        Ui.button("Neu laden", "fth-refresh-cw", () -> {
                            app.themes.loadUserThemes(app.dirs.themes());
                            render[0].run();
                        }))));
        f.section("Bewegung", f.toggle("Animationen", "Übergänge, Himmel und Wetter-Icons",
                s -> s.appearance.animations, (s, v) -> s.appearance.animations = v));
        f.section("Start", f.toggle("Mit der Startseite beginnen", "Sonst öffnet sich direkt ein Terminal",
                s -> s.window.openHomeOnStart, (s, v) -> s.window.openHomeOnStart = v));
        return f;
    }

    /** Kleine Vorschau in den Farben des Themes. */
    private static Node themeCard(Theme t, boolean active, Runnable choose) {
        VBox sample = new VBox(5);
        sample.setStyle("-fx-background-color:" + t.bg() + ";-fx-background-radius:8 8 0 0;-fx-padding:12 14 12 14;");
        sample.getChildren().addAll(
                sampleLine(t.ansi().get(2), "~/projekt ", t.accent(), "main"),
                sampleLine(t.ansi().get(4), "git ", t.text(), "status"),
                sampleLine(t.ansi().get(3), "3 geändert ", t.ansi().get(1), "1 gelöscht"));
        HBox dots = new HBox(5);
        for (int i = 1; i < 7; i++) dots.getChildren().add(new Circle(4.5, Color.web(t.ansi().get(i))));
        Label name = new Label(t.name());
        name.setStyle("-fx-text-fill:" + t.text() + ";-fx-font-weight:bold;");
        HBox foot = new HBox(8, name, Ui.spacer(), dots);
        foot.setAlignment(Pos.CENTER_LEFT);
        foot.setStyle("-fx-background-color:" + t.raised() + ";-fx-background-radius:0 0 8 8;-fx-padding:9 14 9 14;");
        Button card = new Button();
        card.setGraphic(new VBox(sample, foot));
        card.getStyleClass().add("theme-card");
        if (active) card.getStyleClass().add("active");
        card.setAccessibleText("Theme " + t.name());
        card.setOnAction(e -> choose.run());
        sample.setPrefWidth(218);
        return card;
    }

    private static Node sampleLine(String c1, String t1, String c2, String t2) {
        Label a = new Label(t1);
        Label b = new Label(t2);
        a.setStyle("-fx-font-family:'Cascadia Mono';-fx-font-size:12px;-fx-text-fill:" + c1 + ";");
        b.setStyle("-fx-font-family:'Cascadia Mono';-fx-font-size:12px;-fx-text-fill:" + c2 + ";");
        return new HBox(a, b);
    }

    // ---------------------------------------------------------------- Terminal

    public static Node terminal(AppContext app) {
        Form f = new Form(app.settings, "Terminal", "Schrift, Cursor und Verhalten.");
        VBox fontHolder = new VBox();
        String current = app.prefs().terminal.fontFamily;
        fontHolder.getStyleClass().add("settings-plain");
        fontHolder.getChildren().add(Form.row("Schriftart", "", Ui.label(current)));
        Async.run(Pages::monospacedFonts, fonts -> {
            List<String> all = new ArrayList<>(fonts);
            if (!all.contains(current)) all.add(0, current);
            fontHolder.getChildren().setAll(f.choice("Schriftart", "Schriften mit fester Breite, auch für den Editor", all, x -> x,
                    s -> s.terminal.fontFamily, (s, v) -> s.terminal.fontFamily = v));
        });
        List<ShellProfile> shells = app.shells.all();
        f.section("Darstellung", fontHolder,
                f.slider("Schriftgröße", "Auch mit Strg+Plus und Strg+Minus", 8, 32, 1, v -> (int) v + " px",
                        s -> s.terminal.fontSize, (s, v) -> s.terminal.fontSize = v),
                f.slider("Zeilenhöhe", "", 1, 1.8, 0.05, v -> String.format("%.2f", v),
                        s -> s.terminal.lineHeight, (s, v) -> s.terminal.lineHeight = v),
                f.segmented("Cursor", "Programme wie vim können ihn selbst umstellen", List.of(CursorStyle.values()), c -> switch (c) {
                    case BAR -> "Strich";
                    case BLOCK -> "Block";
                    case UNDERLINE -> "Unterstrich";
                }, s -> s.terminal.cursorStyle, (s, v) -> s.terminal.cursorStyle = v),
                f.toggle("Cursor blinkt", "", s -> s.terminal.cursorBlink, (s, v) -> s.terminal.cursorBlink = v));
        f.section("Shell",
                f.choice("Standard-Shell", "Für neue Tabs", shells, ShellProfile::name,
                        s -> app.shells.resolve(s.terminal.defaultShell), (s, v) -> s.terminal.defaultShell = v.id()),
                f.text("Startordner", "Für das erste Terminal", System.getProperty("user.home"),
                        s -> s.terminal.startDirectory, (s, v) -> s.terminal.startDirectory = v),
                f.slider("Verlauf", "Zeilen zum Zurückscrollen, gilt für neue Tabs", 1000, 100_000, 1000,
                        v -> String.format("%,d", (int) v), s -> s.terminal.scrollback, (s, v) -> s.terminal.scrollback = v.intValue()));
        f.section("Verhalten",
                f.toggle("Auswahl sofort kopieren", "", s -> s.terminal.copyOnSelect, (s, v) -> s.terminal.copyOnSelect = v),
                f.toggle("Vor mehrzeiligem Einfügen fragen", "Schützt vor versehentlich ausgeführten Befehlen",
                        s -> s.terminal.warnOnMultilinePaste, (s, v) -> s.terminal.warnOnMultilinePaste = v),
                f.slider("Hinweis bei langen Befehlen", "Wenn ein Befehl im Hintergrund fertig wird", 0, 120, 5,
                        v -> v == 0 ? "Aus" : "ab " + (int) v + " s",
                        s -> s.terminal.notifyAfterSeconds, (s, v) -> s.terminal.notifyAfterSeconds = v.intValue()));
        f.section("Dateien",
                f.toggle("Explorer folgt dem Terminal", "Bei jedem cd springt der Dateibaum mit",
                        s -> s.files.followTerminal, (s, v) -> s.files.followTerminal = v),
                f.toggle("Versteckte Dateien zeigen", "", s -> s.files.showHidden, (s, v) -> s.files.showHidden = v));
        return f;
    }

    private static List<String> monospacedFonts() {
        return Font.getFamilies().stream().filter(family -> {
            Font font = Font.font(family, 14);
            return Math.abs(width("iiii", font) - width("WWWW", font)) < 0.01;
        }).toList();
    }

    private static double width(String s, Font f) {
        Text t = new Text(s);
        t.setFont(f);
        return t.getLayoutBounds().getWidth();
    }

    // ---------------------------------------------------------------- Editor

    public static Node editor(AppContext app) {
        Form f = new Form(app.settings, "Editor", "Öffne eine Datei per Doppelklick im Explorer oder mit Strg+P.");
        f.section("Darstellung",
                f.slider("Schriftgröße", "", 8, 32, 1, v -> (int) v + " px", s -> s.editor.fontSize, (s, v) -> s.editor.fontSize = v),
                f.toggle("Zeilen umbrechen", "", s -> s.editor.wordWrap, (s, v) -> s.editor.wordWrap = v));
        f.section("Schreiben",
                f.slider("Einrückung", "", 2, 8, 1, v -> (int) v + " Zeichen", s -> s.editor.tabSize, (s, v) -> s.editor.tabSize = v.intValue()),
                f.toggle("Leerzeichen statt Tabs", "", s -> s.editor.insertSpaces, (s, v) -> s.editor.insertSpaces = v),
                f.toggle("Klammern automatisch schließen", "", s -> s.editor.autoCloseBrackets, (s, v) -> s.editor.autoCloseBrackets = v),
                f.toggle("Vorschläge beim Tippen", "Strg+Leertaste öffnet sie jederzeit", s -> s.editor.autoComplete, (s, v) -> s.editor.autoComplete = v),
                f.toggle("Leerzeichen am Zeilenende beim Speichern entfernen", "", s -> s.editor.trimTrailingWhitespace,
                        (s, v) -> s.editor.trimTrailingWhitespace = v));
        List<Node> servers = new ArrayList<>();
        servers.add(f.toggle("Sprachserver benutzen", "Fehlererkennung, Vervollständigung, Umbenennen und Code-Aktionen",
                s -> s.lsp.enabled, (s, v) -> s.lsp.enabled = v));
        servers.add(jdkRow(app));
        for (ServerSpec spec : app.lsp.specs()) {
            boolean java = spec.id().equals(JavaServer.ID);
            boolean installed = java ? app.lsp.java().installed() : spec.command().apply(app.dirs.root()).isPresent();
            servers.add(Form.row(spec.name(), installed ? "" : java ? "Öffne eine Java-Datei, dann bietet der Editor das Einrichten an."
                    : "Installieren mit: " + spec.installHint(), Ui.label(installed ? "Installiert" : "Nicht installiert", installed ? "row-label" : "muted")));
        }
        servers.add(Form.row("Vertraute Projekte", app.prefs().lsp.trusted.isEmpty() ? "Noch keine." : String.join("\n", app.prefs().lsp.trusted),
                Ui.button("Zurücksetzen", null, () -> {
                    app.settings.update(s -> s.lsp.trusted.clear());
                    app.lsp.restart();
                })));
        f.section("Sprachserver", servers.toArray(Node[]::new));
        f.section("Syntax-Farben", Form.row(app.languages.all().size() - 1 + " Sprachen eingebaut",
                "Weitere als JSON in " + app.dirs.languages() + " ablegen und neu starten.",
                Ui.button("Ordner öffnen", "fth-folder", () -> app.workspace().openUrl(app.dirs.languages().toUri().toString()))));
        return f;
    }

    private static Node jdkRow(AppContext app) {
        Label path = Ui.label("", "row-label", "wrap");
        Label info = Ui.label("", "muted", "small", "wrap");
        Button reset = Ui.button("Automatisch", null, null);
        Runnable show = () -> {
            String custom = app.prefs().lsp.javaHome;
            reset.setDisable(custom.isBlank());
            path.setText("JDK für Java-Projekte: " + (custom.isBlank() ? "automatisch" : custom));
            String used = app.lsp.java().jdk().map(p -> "Der Sprachserver läuft mit JDK " + JavaServer.versionOf(p) + " aus " + p + ".")
                    .orElse("Kein JDK ab Version " + JavaServer.MIN_JAVA + " gefunden.");
            int version = custom.isBlank() ? 0 : JavaServer.versionOf(Path.of(custom));
            info.setText(version > 0 && version < JavaServer.MIN_JAVA
                    ? "JDK " + version + " dient als Grundlage für Projekte mit Java " + version + ". " + used : used);
        };
        show.run();
        Button choose = Ui.button("Ordner wählen …", null, () -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("JDK-Ordner wählen");
            File dir = chooser.showDialog(path.getScene().getWindow());
            if (dir == null) return;
            if (JavaServer.versionOf(dir.toPath()) == 0) {
                app.workspace().toast("Das ist kein JDK. Gesucht ist der Ordner, in dem bin\\javac.exe und die Datei release liegen.", Tone.WARNING);
                return;
            }
            app.settings.update(s -> s.lsp.javaHome = dir.getPath());
            app.lsp.restart();
            show.run();
        });
        reset.setOnAction(e -> {
            app.settings.update(s -> s.lsp.javaHome = "");
            app.lsp.restart();
            show.run();
        });
        HBox row = new HBox(8, new VBox(2, path, info), Ui.spacer(), choose, reset);
        choose.setMinWidth(Region.USE_PREF_SIZE);
        reset.setMinWidth(Region.USE_PREF_SIZE);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("settings-row");
        return row;
    }

    // ---------------------------------------------------------------- Git

    public static Node git(AppContext app) {
        Form f = new Form(app.settings, "Git", "Im Terminal stehen Branch und offene Arbeit direkt hinter dem Pfad. Gilt für PowerShell und Git Bash.");
        HBox sample = new HBox(12);
        sample.getStyleClass().add("prompt-sample");
        Runnable render = () -> renderSample(app, sample);
        Runnable unsubscribe = app.settings.onChange(s -> render.run());
        sample.sceneProperty().addListener((o, a, scene) -> {
            if (a != null && scene == null) unsubscribe.run();
        });
        render.run();
        f.add(sample);

        f.section("Prompt",
                f.toggle("Git-Infos im Prompt", "Wirkt ab dem nächsten Befehl. Eigene Prompts in PowerShell (oh-my-posh, posh-git) bleiben unverändert.",
                        s -> s.git.promptEnabled, (s, v) -> s.git.promptEnabled = v),
                f.segmented("Stil", "", List.of(PromptStyle.values()), b -> switch (b) {
                    case WORDS -> "Wörter";
                    case COMPACT -> "Kurz";
                    case POWERLINE -> "Powerline";
                }, s -> s.git.promptStyle, (s, v) -> s.git.promptStyle = v),
                f.toggle("Auch Nullen zeigen", "Aus: Es steht nur da, was offen ist", s -> s.git.showZero, (s, v) -> s.git.showZero = v));

        VBox segments = new VBox();
        segments.getStyleClass().addAll("card", "settings-card");
        fillSegments(app, segments);
        f.add(new VBox(10, Ui.label("Angaben und Reihenfolge", "section-title"), segments));

        f.section("Aktualisierung",
                f.toggle("Automatisch abrufen (Fetch)", "Nur so erfährst du von neuen Commits auf dem Server. Ändert nichts an deinen Dateien.",
                        s -> s.git.autoFetch, (s, v) -> s.git.autoFetch = v),
                f.slider("Abruf alle", "", 1, 60, 1, v -> (int) v + " min", s -> s.git.autoFetchMinutes, (s, v) -> s.git.autoFetchMinutes = v.intValue()),
                f.slider("Status prüfen alle", "Zusätzlich nach jedem Befehl", 1, 30, 1, v -> (int) v + " s",
                        s -> s.git.refreshSeconds, (s, v) -> s.git.refreshSeconds = v.intValue()),
                f.toggle("Änderungen im Explorer markieren", "", s -> s.git.decorateExplorer, (s, v) -> s.git.decorateExplorer = v));
        return f;
    }

    private static void renderSample(AppContext app, HBox box) {
        List<GitStatus.Change> changes = new ArrayList<>();
        for (int i = 0; i < 3; i++) changes.add(new GitStatus.Change("a" + i, null, '.', 'M', GitStatus.Kind.TRACKED));
        for (int i = 0; i < 2; i++) changes.add(new GitStatus.Change("b" + i, null, 'M', '.', GitStatus.Kind.TRACKED));
        changes.add(new GitStatus.Change("c", null, '?', '?', GitStatus.Kind.UNTRACKED));
        GitStatus status = new GitStatus(Path.of("projekt"), "main", false, "origin/main", 2, 1, 0, "", changes);
        Settings.Git prefs = app.prefs().git;
        Theme theme = app.themes.current();
        box.getChildren().setAll(sampleText("~/projekt", theme.ansi().get(3), null));
        if (!prefs.promptEnabled) return;
        boolean blocks = prefs.promptStyle == PromptStyle.POWERLINE;
        HBox parts = new HBox(blocks ? 1 : 14);
        for (GitPrompt.Part p : GitPrompt.parts(status, app.gitSegments, prefs, false)) {
            String tone = GitPrompt.hex(theme, p.tone());
            parts.getChildren().add(blocks ? sampleText(" " + p.text() + " ", theme.dark() ? "#11131a" : "#ffffff", tone) : sampleText(p.text(), tone, null));
        }
        box.getChildren().add(parts);
    }

    private static Label sampleText(String text, String color, String background) {
        Label l = new Label(text);
        l.setStyle("-fx-font-family:'Cascadia Mono';-fx-font-size:13px;-fx-text-fill:" + color + ";"
                + (background == null ? "" : "-fx-background-color:" + background + ";"));
        return l;
    }

    private static void fillSegments(AppContext app, VBox box) {
        box.getChildren().clear();
        List<GitSegment> order = GitSegment.ordered(app.gitSegments, app.prefs().git.segmentOrder);
        for (int i = 0; i < order.size(); i++) {
            GitSegment s = order.get(i);
            int index = i;
            Button up = Ui.iconButton("fth-arrow-up", "Nach vorne", () -> move(app, box, index, -1));
            Button down = Ui.iconButton("fth-arrow-down", "Nach hinten", () -> move(app, box, index, 1));
            up.setDisable(i == 0);
            down.setDisable(i == order.size() - 1);
            CheckBox on = new CheckBox();
            on.getStyleClass().add("toggle");
            on.setAccessibleText(s.label());
            on.setSelected(!app.prefs().git.hiddenSegments.contains(s.id()));
            on.selectedProperty().addListener((o, a, v) -> app.settings.update(x -> {
                x.git.hiddenSegments.remove(s.id());
                if (!v) x.git.hiddenSegments.add(s.id());
            }));
            Label name = Ui.label(s.label(), "row-label");
            HBox row = new HBox(6, name, Ui.spacer(), up, down, new Region(), on);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("settings-row");
            if (i == 0) row.getStyleClass().add("first");
            box.getChildren().add(row);
        }
    }

    private static void move(AppContext app, VBox box, int index, int by) {
        List<String> ids = new ArrayList<>(GitSegment.ordered(app.gitSegments, app.prefs().git.segmentOrder).stream()
                .map(GitSegment::id).toList());
        Collections.swap(ids, index, index + by);
        app.settings.update(s -> s.git.segmentOrder = ids);
        fillSegments(app, box);
    }

    // ---------------------------------------------------------------- Wetter

    public static Node weather(AppContext app) {
        Form f = new Form(app.settings, "Wetter", "Daten von open-meteo.com. Übertragen werden nur der gesuchte Ort und seine Koordinaten.");
        Label city = Ui.label("", "row-label");
        Runnable show = () -> city.setText(app.prefs().weather.city.isBlank() ? "Noch kein Ort gewählt" : app.prefs().weather.city);
        show.run();
        Runnable unsubscribe = app.settings.onChange(s -> show.run());
        city.sceneProperty().addListener((o, a, scene) -> {
            if (a != null && scene == null) unsubscribe.run();
        });
        VBox place = new VBox(10, city, new PlacePicker(app));
        place.getStyleClass().add("settings-row");
        f.section("Ort", place, Form.row("Wetter abschalten", "Entfernt den Ort, danach geht keine Anfrage mehr raus.",
                Ui.button("Ort entfernen", "fth-x", () -> app.settings.update(s -> s.weather = new Settings.Weather()))));
        f.section("Einheit", f.segmented("Temperatur", "", List.of(false, true), x -> x ? "°F" : "°C",
                s -> s.weather.fahrenheit, (s, v) -> s.weather.fahrenheit = v));
        return f;
    }

    // ---------------------------------------------------------------- Tastenkuerzel

    public static Node keys(AppContext app) {
        Form f = new Form(app.settings, "Tastenkürzel",
                "Klicke auf ein Kürzel und drücke die neue Kombination. Rücktaste entfernt es, Esc bricht ab.");
        List<Node> rows = new ArrayList<>();
        for (AppCommand c : app.commands.all()) rows.add(Form.row(c.title(), "", keyButton(app, c)));
        f.section("Befehle", rows.toArray(Node[]::new));
        return f;
    }

    private static Node keyButton(AppContext app, AppCommand c) {
        Button b = new Button();
        b.getStyleClass().add("key-button");
        Runnable show = () -> {
            String s = CommandRegistry.display(app.commands.shortcutOf(c));
            b.setText(s.isEmpty() ? "Keins" : s);
        };
        show.run();
        boolean[] capturing = {false};
        b.setOnAction(e -> {
            capturing[0] = true;
            b.setText("Taste drücken …");
        });
        b.focusedProperty().addListener((o, a, focused) -> {
            if (!focused && capturing[0]) {
                capturing[0] = false;
                show.run();
            }
        });
        // Die Hauptfenster-Kuerzel laesst das Fenster durch, solange ein solcher Knopf aufnimmt.
        b.getProperties().put("nox.capturing", capturing);
        b.addEventFilter(KeyEvent.ANY, e -> {
            if (!capturing[0]) return;
            e.consume();
            if (e.getEventType() != KeyEvent.KEY_PRESSED || e.getCode().isModifierKey()) return;
            capturing[0] = false;
            if (e.getCode() != KeyCode.ESCAPE) {
                boolean remove = e.getCode() == KeyCode.BACK_SPACE && !e.isControlDown() && !e.isAltDown();
                String combo = remove ? "" : combination(e);
                if (combo == null) {
                    app.workspace().toast("Bitte mit Strg, Alt oder einer F-Taste kombinieren.", Tone.INFO);
                } else {
                    assign(app, c, combo);
                }
            }
            show.run();
        });
        return b;
    }

    /** Null, wenn die Kombination normales Tippen blockieren wuerde. */
    static String combination(KeyEvent e) {
        if (!e.isControlDown() && !e.isAltDown() && !e.getCode().isFunctionKey()) return null;
        List<KeyCombination.Modifier> mods = new ArrayList<>();
        if (e.isControlDown()) mods.add(KeyCombination.CONTROL_DOWN);
        if (e.isAltDown()) mods.add(KeyCombination.ALT_DOWN);
        if (e.isShiftDown()) mods.add(KeyCombination.SHIFT_DOWN);
        return new KeyCodeCombination(e.getCode(), mods.toArray(KeyCombination.Modifier[]::new)).getName();
    }

    private static void assign(AppContext app, AppCommand c, String combo) {
        KeyCombination wanted = CommandRegistry.parse(combo).orElse(null);
        for (AppCommand other : app.commands.all()) {
            if (wanted == null || other == c) continue;
            if (Objects.equals(CommandRegistry.parse(app.commands.shortcutOf(other)).orElse(null), wanted)) {
                app.workspace().toast(CommandRegistry.display(combo) + " gehört schon zu „" + other.title() + "“.", Tone.WARNING);
                return;
            }
        }
        app.settings.update(s -> s.keybindings.put(c.id(), combo));
    }
}
