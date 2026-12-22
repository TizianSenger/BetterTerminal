package dev.gimbal.settings;

import dev.gimbal.core.AppCommand;
import dev.gimbal.core.Async;
import dev.gimbal.core.CommandRegistry;
import dev.gimbal.core.Settings;
import dev.gimbal.core.Settings.CursorStyle;
import dev.gimbal.core.Settings.PromptStyle;
import dev.gimbal.editor.EditorPreview;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.GitPrompt;
import dev.gimbal.git.GitSegment;
import dev.gimbal.git.GitStatus;
import dev.gimbal.lsp.JavaServer;
import dev.gimbal.lsp.ServerSpec;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.TerminalPreview;
import dev.gimbal.theme.Theme;
import dev.gimbal.ui.Ui;
import dev.gimbal.weather.PlacePicker;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** Die eingebauten Einstellungsseiten. */
public final class Pages {
    private Pages() {}

    // ---------------------------------------------------------------- Aussehen

    public static Node appearance(AppContext app) {
        Form f = new Form(app.settings, "Appearance", "Changes apply immediately.");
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
        f.section("Custom themes", Form.row("Themes folder",
                "Put a JSON file modeled on the built-in themes into " + app.dirs.themes() + ".",
                new HBox(8, Ui.button("Open folder", "fth-folder", () -> app.workspace().openUrl(app.dirs.themes().toUri().toString())),
                        Ui.button("Reload", "fth-refresh-cw", () -> {
                            app.themes.loadUserThemes(app.dirs.themes());
                            render[0].run();
                        }))));
        f.section("Window", f.toggle("Bottom bar", "Folder, branch, Run, Build and Test. Hidden, a thin strip stays to bring it back.",
                s -> s.window.bottomBar, (s, v) -> s.window.bottomBar = v),
                f.toggle("Tabs in the title bar", "Saves a row. Off, Windows draws its usual title bar.",
                        s -> s.window.tabsInTitleBar, (s, v) -> s.window.tabsInTitleBar = v));
        f.section("Motion", f.toggle("Animations", "Transitions, sky and weather icons",
                s -> s.appearance.animations, (s, v) -> s.appearance.animations = v));
        f.section("Start", f.toggle("Start with the home page", "Otherwise a terminal opens right away",
                s -> s.window.openHomeOnStart, (s, v) -> s.window.openHomeOnStart = v),
                f.toggle("Reopen tabs", "Files and terminals from last time, each in its project. Terminals start fresh in their folder.",
                        s -> s.window.restoreTabs, (s, v) -> s.window.restoreTabs = v));
        f.section("Troubleshooting", f.toggle("Keep a log of actions", "Which files, commands and settings you used, to trace errors. "
                        + "Stays on this computer. Never what you type, file contents or terminal commands.",
                s -> s.logs.actions, (s, v) -> s.logs.actions = v),
                Form.row("Logs folder", app.dirs.logs().toString(),
                        Ui.button("Open folder", "fth-folder", () -> app.workspace().openUrl(app.dirs.logs().toUri().toString()))));
        return f;
    }

    private static final double THEME_CARD = 222;

    /** Kleine Vorschau in den Farben des Themes. */
    private static Node themeCard(Theme t, boolean active, Runnable choose) {
        VBox sample = new VBox(5);
        sample.setStyle("-fx-background-color:" + t.bg() + ";-fx-background-radius:8 8 0 0;-fx-padding:12 14 12 14;");
        sample.getChildren().addAll(
                sampleLine(t.ansi().get(2), "~/project ", t.accent(), "main"),
                sampleLine(t.ansi().get(4), "git ", t.text(), "status"),
                sampleLine(t.ansi().get(3), "3 changed ", t.ansi().get(1), "1 deleted"));
        HBox dots = new HBox(4);
        for (int i = 1; i < 7; i++) dots.getChildren().add(new Circle(3.5, Color.web(t.ansi().get(i))));
        Label name = new Label(t.name());
        name.setStyle("-fx-text-fill:" + t.text() + ";-fx-font-weight:bold;");
        HBox foot = new HBox(8, name, Ui.spacer(), dots);
        foot.setAlignment(Pos.CENTER_LEFT);
        foot.setStyle("-fx-background-color:" + t.raised() + ";-fx-background-radius:0 0 8 8;-fx-padding:9 14 9 14;");
        Button card = new Button();
        VBox body = new VBox(sample, foot);
        body.setPrefWidth(THEME_CARD - 4); // ohne den Rand
        body.setMinWidth(THEME_CARD - 4);
        card.setGraphic(body);
        card.getStyleClass().add("theme-card");
        if (active) card.getStyleClass().add("active");
        card.setAccessibleText("Theme " + t.name());
        card.setOnAction(e -> choose.run());
        // Alle gleich breit, sonst bricht die Reihe je nach Laenge des Namens mal nach einer, mal nach zwei Karten um
        name.setMinWidth(0);
        card.setPrefWidth(THEME_CARD);
        card.setMinWidth(THEME_CARD);
        card.setMaxWidth(THEME_CARD);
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
        Form f = new Form(app.settings, "Terminal", "Font, cursor and behavior.");
        VBox fontHolder = new VBox();
        String current = app.prefs().terminal.fontFamily;
        fontHolder.getStyleClass().add("settings-plain");
        fontHolder.getChildren().add(Form.row("Font", "", Ui.label(current)));
        Async.run(Pages::monospacedFonts, fonts -> {
            List<String> all = new ArrayList<>(fonts);
            if (!all.contains(current)) all.add(0, current);
            fontHolder.getChildren().setAll(f.choice("Font", "Monospaced fonts, also used by the editor", all, x -> x,
                    s -> s.terminal.fontFamily, (s, v) -> s.terminal.fontFamily = v));
        });
        f.add(new VBox(10, Ui.label("Preview", "section-title"), new TerminalPreview(app)));
        List<ShellProfile> shells = app.shells.all();
        f.section("Display", fontHolder,
                f.slider("Font size", "Also with Ctrl+Plus and Ctrl+Minus", 8, 32, 1, v -> (int) v + " px",
                        s -> s.terminal.fontSize, (s, v) -> s.terminal.fontSize = v),
                f.slider("Line height", "", 1, 1.8, 0.05, v -> String.format(java.util.Locale.ROOT, "%.2f", v),
                        s -> s.terminal.lineHeight, (s, v) -> s.terminal.lineHeight = v),
                f.segmented("Cursor", "Programs like vim can change it themselves", List.of(CursorStyle.values()), c -> switch (c) {
                    case BAR -> "Bar";
                    case BLOCK -> "Block";
                    case UNDERLINE -> "Underline";
                }, s -> s.terminal.cursorStyle, (s, v) -> s.terminal.cursorStyle = v),
                f.toggle("Blinking cursor", "", s -> s.terminal.cursorBlink, (s, v) -> s.terminal.cursorBlink = v),
                f.toggle("Command blocks", "Marks every command with its result and duration. Works with PowerShell, Git Bash and cmd.",
                        s -> s.terminal.blocks, (s, v) -> s.terminal.blocks = v));
        f.section("Shell",
                f.choice("Default shell", "For new tabs", shells, ShellProfile::name,
                        s -> app.shells.resolve(s.terminal.defaultShell), (s, v) -> s.terminal.defaultShell = v.id()),
                f.text("Start folder", "For the first terminal", System.getProperty("user.home"),
                        s -> s.terminal.startDirectory, (s, v) -> s.terminal.startDirectory = v),
                f.slider("History", "Lines to scroll back, applies to new tabs", 1000, 100_000, 1000,
                        v -> String.format("%,d", (int) v), s -> s.terminal.scrollback, (s, v) -> s.terminal.scrollback = v.intValue()));
        f.section("Behavior",
                f.toggle("Copy on select", "", s -> s.terminal.copyOnSelect, (s, v) -> s.terminal.copyOnSelect = v),
                f.toggle("Ask before pasting multiple lines", "Protects against accidentally run commands",
                        s -> s.terminal.warnOnMultilinePaste, (s, v) -> s.terminal.warnOnMultilinePaste = v),
                f.slider("Notify about long commands", "When a command finishes in the background", 0, 120, 5,
                        v -> v == 0 ? "Off" : "after " + (int) v + " s",
                        s -> s.terminal.notifyAfterSeconds, (s, v) -> s.terminal.notifyAfterSeconds = v.intValue()));
        f.section("Files",
                f.toggle("Explorer follows the terminal", "The file tree follows every cd",
                        s -> s.files.followTerminal, (s, v) -> s.files.followTerminal = v),
                f.toggle("Show hidden files", "", s -> s.files.showHidden, (s, v) -> s.files.showHidden = v));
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
        Form f = new Form(app.settings, "Editor", "Open a file by double-clicking it in the explorer or with Ctrl+P.");
        f.add(new VBox(10, Ui.label("Preview", "section-title"), new EditorPreview(app),
                Ui.label("Click into it and type to try brackets and indentation. Nothing is saved.", "muted", "small", "wrap")));
        f.section("Display",
                f.slider("Font size", "", 8, 32, 1, v -> (int) v + " px", s -> s.editor.fontSize, (s, v) -> s.editor.fontSize = v),
                f.toggle("Word wrap", "", s -> s.editor.wordWrap, (s, v) -> s.editor.wordWrap = v));
        f.section("Typing",
                f.toggle("Vim mode", "Motions, operators, text objects, macros and : commands. The bottom bar shows the mode", s -> s.editor.vim, (s, v) -> s.editor.vim = v),
                f.slider("Indentation", "", 2, 8, 1, v -> (int) v + " characters", s -> s.editor.tabSize, (s, v) -> s.editor.tabSize = v.intValue()),
                f.toggle("Spaces instead of tabs", "", s -> s.editor.insertSpaces, (s, v) -> s.editor.insertSpaces = v),
                f.toggle("Close brackets automatically", "", s -> s.editor.autoCloseBrackets, (s, v) -> s.editor.autoCloseBrackets = v),
                f.toggle("Suggestions while typing", "Ctrl+Space opens them anytime", s -> s.editor.autoComplete, (s, v) -> s.editor.autoComplete = v),
                f.toggle("Trim trailing whitespace on save", "", s -> s.editor.trimTrailingWhitespace,
                        (s, v) -> s.editor.trimTrailingWhitespace = v));
        List<Node> servers = new ArrayList<>();
        servers.add(f.toggle("Use language servers", "Error checking, completion, renaming and code actions",
                s -> s.lsp.enabled, (s, v) -> s.lsp.enabled = v));
        servers.add(jdkRow(app));
        for (ServerSpec spec : app.lsp.specs()) {
            boolean java = JavaServer.ID.equals(spec.id());
            boolean installed = java ? app.lsp.java().installed() : spec.command().apply(app.dirs.root()).isPresent();
            servers.add(Form.row(spec.name(), installed ? "" : java ? "Open a Java file and the editor offers to set it up."
                    : "Install with: " + spec.installHint(), Ui.label(installed ? "Installed" : "Not installed", installed ? "row-label" : "muted")));
        }
        // Gilt auch fuer Git: In Repositorys, deren Einstellungen Programme starten, ruft Gimbal Git erst danach auf
        servers.add(Form.row("Trusted projects", (app.prefs().lsp.trusted.isEmpty() ? "None yet." : String.join("\n", app.prefs().lsp.trusted))
                        + "\nApplies to language servers and to Git in repositories whose own settings can start programs.",
                Ui.button("Reset", null, () -> {
                    app.settings.update(s -> s.lsp.trusted.clear());
                    app.lsp.restart();
                    app.git.refresh();
                })));
        f.section("Language servers", servers.toArray(Node[]::new));
        f.section("Syntax colors", Form.row(app.languages.all().size() - 1 + " languages built in",
                "Add more as JSON in " + app.dirs.languages() + " and restart.",
                Ui.button("Open folder", "fth-folder", () -> app.workspace().openUrl(app.dirs.languages().toUri().toString()))));
        return f;
    }

    private static Node jdkRow(AppContext app) {
        Label path = Ui.label("", "row-label", "wrap");
        Label info = Ui.label("", "muted", "small", "wrap");
        Button reset = Ui.button("Automatic", null, null);
        Runnable show = () -> {
            String custom = app.prefs().lsp.javaHome;
            reset.setDisable(custom.isBlank());
            path.setText("JDK for Java projects: " + (custom.isBlank() ? "automatic" : custom));
            String used = app.lsp.java().jdk().map(p -> "The language server runs on JDK " + JavaServer.versionOf(p) + " from " + p + ".")
                    .orElse("No JDK of version " + JavaServer.MIN_JAVA + " or later found.");
            int version = custom.isBlank() ? 0 : JavaServer.versionOf(Path.of(custom));
            info.setText(version > 0 && version < JavaServer.MIN_JAVA
                    ? "JDK " + version + " is used as the base for projects on Java " + version + ". " + used : used);
        };
        show.run();
        Button choose = Ui.button("Choose folder …", null, () -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Choose JDK folder");
            File dir = dev.gimbal.ui.Native.folder(chooser, path.getScene().getWindow());
            if (dir == null) return;
            if (JavaServer.versionOf(dir.toPath()) == 0) {
                app.workspace().toast("That's not a JDK. Choose the folder that contains bin\\javac.exe and the file release.", Tone.WARNING);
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
        Form f = new Form(app.settings, "Git", "The terminal shows the branch and open work right after the path. Works in PowerShell and Git Bash.");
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
                f.toggle("Git info in the prompt", "Takes effect with the next command. Custom PowerShell prompts (oh-my-posh, posh-git) stay unchanged.",
                        s -> s.git.promptEnabled, (s, v) -> s.git.promptEnabled = v),
                f.segmented("Style", "", List.of(PromptStyle.values()), b -> switch (b) {
                    case WORDS -> "Words";
                    case COMPACT -> "Compact";
                    case POWERLINE -> "Powerline";
                }, s -> s.git.promptStyle, (s, v) -> s.git.promptStyle = v),
                f.toggle("Show zeros too", "Off: only what's open is shown", s -> s.git.showZero, (s, v) -> s.git.showZero = v));

        VBox segments = new VBox();
        segments.getStyleClass().addAll("card", "settings-card");
        fillSegments(app, segments);
        f.add(new VBox(10, Ui.label("Items and order", "section-title"), segments));

        f.section("Updates",
                f.toggle("Fetch automatically", "The only way to learn about new commits on the server. Doesn't touch your files.",
                        s -> s.git.autoFetch, (s, v) -> s.git.autoFetch = v),
                f.slider("Fetch every", "", 1, 60, 1, v -> (int) v + " min", s -> s.git.autoFetchMinutes, (s, v) -> s.git.autoFetchMinutes = v.intValue()),
                f.slider("Check status every", "Also after every command", 1, 30, 1, v -> (int) v + " s",
                        s -> s.git.refreshSeconds, (s, v) -> s.git.refreshSeconds = v.intValue()),
                f.toggle("Mark changes in the explorer", "", s -> s.git.decorateExplorer, (s, v) -> s.git.decorateExplorer = v));
        return f;
    }

    private static void renderSample(AppContext app, HBox box) {
        List<GitStatus.Change> changes = new ArrayList<>();
        for (int i = 0; i < 3; i++) changes.add(new GitStatus.Change("a" + i, null, '.', 'M', GitStatus.Kind.TRACKED));
        for (int i = 0; i < 2; i++) changes.add(new GitStatus.Change("b" + i, null, 'M', '.', GitStatus.Kind.TRACKED));
        changes.add(new GitStatus.Change("c", null, '?', '?', GitStatus.Kind.UNTRACKED));
        GitStatus status = new GitStatus(Path.of("projekt"), "", "main", false, "origin/main", 2, 1, 0, "", changes);
        Settings.Git prefs = app.prefs().git;
        Theme theme = app.themes.current();
        box.getChildren().setAll(sampleText("~/project", theme.ansi().get(3), null));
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
            Button up = Ui.iconButton("fth-arrow-up", "Move up", () -> move(app, box, index, -1));
            Button down = Ui.iconButton("fth-arrow-down", "Move down", () -> move(app, box, index, 1));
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
        Form f = new Form(app.settings, "Weather", "Data from open-meteo.com. Only the searched place and its coordinates are sent.");
        Label city = Ui.label("", "row-label");
        Runnable show = () -> city.setText(app.prefs().weather.city.isBlank() ? "No location chosen yet" : app.prefs().weather.city);
        show.run();
        Runnable unsubscribe = app.settings.onChange(s -> show.run());
        city.sceneProperty().addListener((o, a, scene) -> {
            if (a != null && scene == null) unsubscribe.run();
        });
        VBox place = new VBox(10, city, new PlacePicker(app));
        place.getStyleClass().add("settings-row");
        f.section("Location", place, Form.row("Turn off weather", "Removes the location, after that no more requests are sent.",
                Ui.button("Remove location", "fth-x", () -> app.settings.update(s -> s.weather = new Settings.Weather()))));
        f.section("Unit", f.segmented("Temperature", "", List.of(false, true), x -> x ? "°F" : "°C",
                s -> s.weather.fahrenheit, (s, v) -> s.weather.fahrenheit = v));
        return f;
    }

    // ---------------------------------------------------------------- Tastenkuerzel

    /** Abschnitt der Kuerzel-Seite; welche Befehle hineingehoeren, entscheidet ihre id. */
    private record KeyGroup(String title, Predicate<String> ids) {}

    private static final List<KeyGroup> KEY_GROUPS = List.of(
            new KeyGroup("Find and open", id -> id.startsWith("palette.") || id.startsWith("search.")
                    || List.of("file.find", "home.open", "settings.open").contains(id)),
            new KeyGroup("Tabs and layout", id -> id.startsWith("tab.") || id.startsWith("view.") || id.startsWith("space.")
                    || List.of("explorer.toggle", "git.panel", "problems.toggle").contains(id)),
            new KeyGroup("Editing", id -> id.startsWith("editor.") || "file.saveAll".equals(id)),
            new KeyGroup("Code", id -> id.startsWith("code.")),
            new KeyGroup("Project groups", id -> id.startsWith("group.")),
            new KeyGroup("Run and test",id -> id.startsWith("run.") || "file.run".equals(id)),
            new KeyGroup("Debug", id -> id.startsWith("debug.")),
            new KeyGroup("Git", id -> id.startsWith("git.")),
            new KeyGroup("Images, video and audio", id -> id.startsWith("media.") || id.startsWith("image.")),
            new KeyGroup("Terminal", id -> id.startsWith("terminal.") || id.startsWith("shell.")),
            new KeyGroup("Font size", id -> id.startsWith("font.")),
            new KeyGroup("Companion", id -> id.startsWith("companion.")),
            new KeyGroup("Help", id -> id.startsWith("help.")),
            new KeyGroup("Extensions", id -> true));

    public static Node keys(AppContext app) {
        Form f = new Form(app.settings, "Shortcuts",
                "Click a shortcut and press the new combination. Backspace removes it, Esc cancels.");
        TextField filter = new TextField();
        filter.setPromptText("Filter, e.g. rename or F2");
        filter.getStyleClass().add("keys-filter");
        FlowPane jump = new FlowPane(4, 4);
        jump.getStyleClass().add("key-jump");
        f.add(new VBox(10, filter, jump));

        Map<Node, String> searchable = new LinkedHashMap<>();
        Map<Node, List<Node>> sections = new LinkedHashMap<>();
        List<AppCommand> left = new ArrayList<>(app.commands.all());
        for (KeyGroup g : KEY_GROUPS) {
            List<Node> rows = new ArrayList<>();
            for (AppCommand c : List.copyOf(left)) {
                if (!g.ids().test(c.id())) continue;
                left.remove(c);
                Node row = Form.row(shortTitle(c.title()), scopeHint(c.scope()), keyControls(app, c));
                rows.add(row);
                searchable.put(row, c.title() + " " + c.id());
            }
            if (rows.isEmpty()) continue;
            f.section(g.title(), rows.toArray(Node[]::new));
            Node section = f.getChildren().get(f.getChildren().size() - 1);
            sections.put(section, rows);
            Button chip = Ui.button(g.title(), null, () -> scrollTo(section), "flat", "key-chip");
            jump.getChildren().add(chip);
        }
        f.section("All shortcuts", Form.row("Back to the defaults", "Removes every custom shortcut",
                Ui.button("Reset all", "fth-rotate-ccw", () -> app.settings.update(s -> s.keybindings.clear()))));
        filter.textProperty().addListener((o, a, q) -> {
            String query = q.strip().toLowerCase(Locale.ROOT);
            searchable.forEach((row, text) -> {
                String keys = row.lookup(".key-button") instanceof Button b ? b.getText() : "";
                boolean show = query.isEmpty() || (text + " " + keys).toLowerCase(Locale.ROOT).contains(query);
                row.setVisible(show);
                row.setManaged(show);
            });
            sections.forEach((section, rows) -> {
                boolean any = rows.stream().anyMatch(Node::isVisible);
                section.setVisible(any);
                section.setManaged(any);
            });
        });
        return f;
    }

    /** "Code: rename symbol" steht im Abschnitt Code, also reicht "Rename symbol". */
    static String shortTitle(String title) {
        String t = title.replaceFirst("^[A-Z][a-z]+: ", "");
        return t.isEmpty() ? title : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static String scopeHint(AppCommand.Scope scope) {
        return switch (scope) {
            case GLOBAL -> "";
            case EDITOR -> "Only in the editor";
            case TERMINAL -> "Only in the terminal";
            case MEDIA -> "Only while editing an image, video or audio file";
        };
    }

    /** Scrollt die Einstellungsseite so, dass der Abschnitt oben steht. */
    private static void scrollTo(Node section) {
        javafx.scene.control.ScrollPane scroll = null;
        for (Node n = section.getParent(); n != null && scroll == null; n = n.getParent()) {
            if (n instanceof javafx.scene.control.ScrollPane s) scroll = s;
        }
        if (scroll == null || scroll.getContent() == null) return;
        double contentHeight = scroll.getContent().getLayoutBounds().getHeight();
        double view = scroll.getViewportBounds().getHeight();
        double y = scroll.getContent().sceneToLocal(section.localToScene(0, 0)).getY();
        if (contentHeight > view) scroll.setVvalue(Math.min(1, Math.max(0, (y - 8) / (contentHeight - view))));
    }

    /** Knopf fuer das Kuerzel und, wenn es vom Standard abweicht, einer zum Zuruecksetzen. */
    private static Node keyControls(AppContext app, AppCommand c) {
        Button reset = Ui.iconButton("fth-rotate-ccw", "Back to " + (c.defaultShortcut().isEmpty() ? "none"
                : CommandRegistry.display(c.defaultShortcut())), () -> app.settings.update(s -> s.keybindings.remove(c.id())));
        Runnable showReset = () -> {
            boolean custom = app.prefs().keybindings.containsKey(c.id());
            reset.setVisible(custom);
            reset.setManaged(custom);
        };
        showReset.run();
        Runnable unsubscribe = app.settings.onChange(s -> showReset.run());
        reset.sceneProperty().addListener((o, a, scene) -> {
            if (a != null && scene == null) unsubscribe.run();
        });
        HBox box = new HBox(4, reset, keyButton(app, c));
        box.setAlignment(Pos.CENTER_RIGHT);
        return box;
    }

    private static Node keyButton(AppContext app, AppCommand c) {
        Button b = new Button();
        b.getStyleClass().add("key-button");
        Runnable show = () -> {
            String s = CommandRegistry.display(app.commands.shortcutOf(c));
            b.setText(s.isEmpty() ? "None" : s);
        };
        show.run();
        Runnable unsubscribe = app.settings.onChange(s -> show.run());
        b.sceneProperty().addListener((o, a, scene) -> {
            if (a != null && scene == null) unsubscribe.run();
        });
        boolean[] capturing = {false};
        b.setOnAction(e -> {
            capturing[0] = true;
            b.setText("Press a key …");
        });
        b.focusedProperty().addListener((o, a, focused) -> {
            if (!focused && capturing[0]) {
                capturing[0] = false;
                show.run();
            }
        });
        // Die Hauptfenster-Kuerzel laesst das Fenster durch, solange ein solcher Knopf aufnimmt.
        b.getProperties().put("gimbal.capturing", capturing);
        b.addEventFilter(KeyEvent.ANY, e -> {
            if (!capturing[0]) return;
            e.consume();
            if (e.getEventType() != KeyEvent.KEY_PRESSED || e.getCode().isModifierKey()) return;
            capturing[0] = false;
            if (e.getCode() != KeyCode.ESCAPE) {
                boolean remove = e.getCode() == KeyCode.BACK_SPACE && !e.isControlDown() && !e.isAltDown();
                String combo = remove ? "" : combination(e);
                if (combo == null) {
                    app.workspace().toast("Please combine with Ctrl, Alt or a function key.", Tone.INFO);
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
        if (wanted != null) {
            var taken = app.commands.conflict(c, wanted);
            if (taken.isPresent()) {
                app.workspace().toast(CommandRegistry.display(combo) + " is already used by “" + taken.get().title() + "”.", Tone.WARNING);
                return;
            }
        }
        app.settings.update(s -> s.keybindings.put(c.id(), combo));
        if (wanted == null) return;
        app.commands.shadowed(c, wanted).ifPresent(other -> {
            AppCommand local = c.scope() == AppCommand.Scope.GLOBAL ? other : c;
            AppCommand global = local == c ? other : c;
            app.workspace().toast(CommandRegistry.display(combo) + " is also “" + global.title() + "”. "
                    + local.scope().title() + ", “" + local.title() + "” wins.", Tone.INFO);
        });
    }
}
