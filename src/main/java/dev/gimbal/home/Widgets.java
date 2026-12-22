package dev.gimbal.home;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import com.sun.management.OperatingSystemMXBean;
import dev.gimbal.core.Async;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.HomeWidget;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.ui.Spaces;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Die eingebauten Widgets der Startseite. */
public final class Widgets {
    private Widgets() {}

    public static List<HomeWidget> builtIn() {
        return List.of(
                new HomeWidget("projects", "Projects", "where you worked last, with branch and changes", 4, 3, 2, 2, ProjectsWidget::new),
                new HomeWidget("weather", "Weather", "current conditions", 4, 2, 1, 1, WeatherWidgets::now),
                new HomeWidget("hours", "Weather, hourly", "temperature and rain until tomorrow", 4, 2, 2, 2, WeatherWidgets::hours),
                new HomeWidget("week", "Weather, week", "the next seven days", 4, 2, 1, 2, WeatherWidgets::week),
                new HomeWidget("clock", "Clock", "time, date, week number", 2, 1, 1, 1, app -> clock()),
                new HomeWidget("calendar", "Calendar", "the current month", 2, 2, 2, 2, app -> calendar()),
                new HomeWidget("terminals", "Terminals", "open a shell", 2, 2, 1, 1, Widgets::terminals),
                new HomeWidget("folders", "Folders", "frequently used folders", 2, 2, 1, 1, Widgets::folders),
                new HomeWidget("files", "Files", "recently opened files", 2, 2, 1, 1, Widgets::files),
                new HomeWidget("repos", "Repositories", "branch and open changes", 4, 2, 2, 1, Widgets::repos),
                new HomeWidget("system", "System", "CPU, memory, disk", 2, 2, 1, 1, app -> system()),
                new HomeWidget("notes", "Notes", "a notepad for everything", 2, 3, 1, 1, Widgets::notes),
                new HomeWidget("todo", "Tasks", "a simple checklist", 2, 3, 2, 2, Widgets::todo));
    }

    private static VBox body(String title, Node... content) {
        VBox v = new VBox(8, Ui.label(title, "widget-title"));
        v.getChildren().addAll(content);
        v.getStyleClass().add("widget-body");
        return v;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane s = new ScrollPane(content);
        s.setFitToWidth(true);
        s.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(s, Priority.ALWAYS);
        return s;
    }

    /** Laeuft nur, solange das Widget zu sehen ist. */
    private static void every(Region owner, double seconds, Runnable action) {
        Timeline t = new Timeline(new KeyFrame(Duration.seconds(seconds), e -> action.run()));
        t.setCycleCount(Animation.INDEFINITE);
        owner.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) {
                t.stop();
            } else {
                action.run();
                t.play();
            }
        });
    }

    static Button row(String text, String detail, Runnable action) {
        Label name = Ui.label(text);
        name.setMinWidth(0);
        Label more = Ui.label(detail, "muted");
        more.setMinWidth(0);
        HBox box = new HBox(8, name, Ui.spacer(), more);
        box.setAlignment(Pos.CENTER_LEFT);
        return rowButton(box, text, 16, action);
    }

    /** Knopf ueber die ganze Breite. @param padding Innenabstand links und rechts zusammen */
    static Button rowButton(HBox box, String accessibleText, double padding, Runnable action) {
        Button b = new Button();
        b.setGraphic(box);
        b.setAccessibleText(accessibleText);
        b.getStyleClass().add("row-button");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setMinWidth(0);
        box.prefWidthProperty().bind(b.widthProperty().subtract(padding));
        b.setPrefWidth(60);
        b.setOnAction(e -> action.run());
        return b;
    }

    /** Was in einem Repository offen ist: lokale und eingehende Commits, Aenderungen. */
    static List<Label> openWork(GitStatus s) {
        List<Label> labels = new ArrayList<>();
        int changes = s.changes().size();
        if (s.localCommits() > 0) labels.add(Ui.label("↑" + s.localCommits(), "tone-text-info"));
        if (s.incomingCommits() > 0) labels.add(Ui.label("↓" + s.incomingCommits(), "tone-text-accent2"));
        if (changes > 0) labels.add(Ui.label(Texts.count(changes, "change", "changes"), "tone-text-warning"));
        return labels;
    }

    // ---------------------------------------------------------------- Uhr und Kalender

    private static Region clock() {
        DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm");
        DateTimeFormatter date = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH);
        Label clock = Ui.label("", "clock");
        Label day = Ui.label("");
        Label week = Ui.label("", "muted");
        VBox v = new VBox(clock, day, week);
        v.setAlignment(Pos.CENTER_LEFT);
        v.getStyleClass().add("widget-body");
        every(v, 1, () -> {
            LocalDateTime now = LocalDateTime.now();
            clock.setText(time.format(now));
            day.setText(date.format(now));
            week.setText("Week " + now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        });
        // Auf der kleinsten Groesse zaehlen nur Uhrzeit und Datum.
        week.visibleProperty().bind(v.heightProperty().greaterThan(130));
        week.managedProperty().bind(week.visibleProperty());
        return v;
    }

    private static Region calendar() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("calendar");
        VBox v = body("", grid);
        VBox.setVgrow(grid, Priority.ALWAYS);
        for (int c = 0; c < 7; c++) {
            javafx.scene.layout.ColumnConstraints cc = new javafx.scene.layout.ColumnConstraints();
            cc.setPercentWidth(100 / 7.0);
            cc.setHalignment(javafx.geometry.HPos.CENTER);
            grid.getColumnConstraints().add(cc);
        }
        LocalDate[] shown = {null};
        every(v, 60, () -> {
            LocalDate today = LocalDate.now();
            if (today.equals(shown[0])) return;
            shown[0] = today;
            ((Label) v.getChildren().get(0)).setText(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.ENGLISH).format(today));
            grid.getChildren().clear();
            String[] names = {"Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"};
            for (int c = 0; c < 7; c++) grid.add(Ui.label(names[c], "muted", "small"), c, 0);
            YearMonth month = YearMonth.from(today);
            int column = month.atDay(1).getDayOfWeek().getValue() - 1;
            int row = 1;
            for (int d = 1; d <= month.lengthOfMonth(); d++) {
                Label l = Ui.label(String.valueOf(d), "calendar-day");
                if (d == today.getDayOfMonth()) l.getStyleClass().add("today");
                else if (column > 4) l.getStyleClass().add("muted");
                grid.add(l, column, row);
                if (++column == 7) {
                    column = 0;
                    row++;
                }
            }
        });
        return v;
    }

    // ---------------------------------------------------------------- Arbeiten

    private static Region terminals(AppContext app) {
        VBox list = new VBox(2);
        for (ShellProfile p : app.shells.all()) {
            list.getChildren().add(row(p.name(), "", () -> app.workspace().openTerminal(p, null)));
        }
        return body("Open terminal", scroll(list));
    }

    private static String parent(Path p) {
        return PathUtil.parentName(p);
    }

    private static Region folders(AppContext app) {
        VBox list = new VBox(2);
        VBox v = body("Folders", scroll(list));
        every(v, 60, () -> Async.run(() -> app.history.ranked(14), dirs -> {
            list.getChildren().setAll(dirs.stream().map(d -> row(Texts.name(d), parent(d), () -> app.workspace().openTerminal(null, d))).toList());
            if (dirs.isEmpty()) list.getChildren().add(Ui.label("Fills up as you move around in the terminal.", "muted", "wrap"));
        }));
        return v;
    }

    private record RecentFile(Path path, String project) {}

    /** Name des Projekts, ausserhalb von Projekten der Ordner. */
    private static String projectOf(Path file) {
        Path root = Spaces.rootOf(file.getParent());
        return Spaces.HOME.equals(root) ? parent(file) : Spaces.name(root);
    }

    private static Region files(AppContext app) {
        VBox list = new VBox(2);
        VBox v = body("Recent files", scroll(list));
        every(v, 60, () -> Async.run(() -> app.recentFiles.latest(14).stream().map(f -> new RecentFile(f, projectOf(f))).toList(), files -> {
            list.getChildren().setAll(files.stream().map(f -> {
                Button b = row(Texts.name(f.path), f.project, () -> app.workspace().openFile(f.path));
                b.setTooltip(Ui.tooltip(f.path.toString()));
                return b;
            }).toList());
            if (files.isEmpty()) list.getChildren().add(Ui.label("Files you open show up here.", "muted", "wrap"));
        }));
        return v;
    }

    private static Region repos(AppContext app) {
        VBox list = new VBox(2);
        VBox v = body("Repositories", scroll(list));
        every(v, 30, () -> Async.run(() -> {
            Set<Path> roots = new LinkedHashSet<>();
            for (Path d : app.history.ranked(60)) GitService.findRoot(d).ifPresent(roots::add);
            List<GitStatus> result = new ArrayList<>();
            for (Path root : roots.stream().limit(8).toList()) {
                try {
                    result.add(GitService.status(root));
                } catch (IOException e) {
                    // z. B. fremder Besitzer: einfach nicht zeigen
                }
            }
            return result;
        }, all -> {
            list.getChildren().setAll(all.stream().map(s -> repo(app, s)).toList());
            if (all.isEmpty()) list.getChildren().add(Ui.label("Change into a repository in the terminal and it shows up here.", "muted", "wrap"));
        }));
        return v;
    }

    private static Node repo(AppContext app, GitStatus s) {
        Label name = Ui.label(Texts.name(s.root()));
        name.setMinWidth(0);
        Label branch = Ui.label(s.branch(), "muted");
        branch.setMinWidth(0);
        HBox box = new HBox(12, name, branch, Ui.spacer());
        List<Label> work = openWork(s);
        box.getChildren().addAll(work);
        if (work.isEmpty()) box.getChildren().add(Ui.label("clean", "muted"));
        box.getChildren().stream().skip(3).forEach(n -> ((Label) n).setMinWidth(Region.USE_PREF_SIZE));
        box.setAlignment(Pos.CENTER_LEFT);
        return rowButton(box, "Repository " + Texts.name(s.root()), 16, () -> app.workspace().openProject(s.root()));
    }

    // ---------------------------------------------------------------- System

    private static Region system() {
        OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        Meter cpu = new Meter("CPU");
        Meter memory = new Meter("RAM");
        Meter disk = new Meter("Disk");
        VBox v = body("System", cpu, memory, disk);
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath();
        Path drive = home.getRoot();
        File root = (drive == null ? home : drive).toFile();
        every(v, 2, () -> {
            double load = os.getCpuLoad();
            if (load >= 0) cpu.set(load, Math.round(load * 100) + " %");
            double total = os.getTotalMemorySize();
            double used = total - os.getFreeMemorySize();
            memory.set(used / total, String.format(java.util.Locale.ROOT, "%.1f of %.0f GB", used / (1L << 30), total / (1L << 30)));
            double size = root.getTotalSpace();
            if (size > 0) disk.set(1 - root.getUsableSpace() / size, String.format(java.util.Locale.ROOT, "%.0f GB free", root.getUsableSpace() / (double) (1L << 30)));
        });
        return v;
    }

    /** Name, Wert und ein schmaler Balken; ab 90 % in Warnfarbe. */
    private static final class Meter extends VBox {
        private final Label value = Ui.label("", "muted");
        private final Region fill = new Region();
        private final Region track = new Region() {
            {
                getChildren().add(fill);
            }

            @Override
            protected void layoutChildren() {
                fill.resizeRelocate(0, 0, Math.round(getWidth() * part), getHeight());
            }
        };
        private double part;

        Meter(String name) {
            super(5);
            track.getStyleClass().add("meter");
            fill.getStyleClass().add("meter-fill");
            HBox head = new HBox(Ui.label(name), Ui.spacer(), value);
            getChildren().addAll(head, track);
        }

        void set(double part, String text) {
            this.part = Math.max(0, Math.min(1, part));
            value.setText(text);
            fill.getStyleClass().remove("high");
            if (part > 0.9) fill.getStyleClass().add("high");
            track.requestLayout();
        }
    }

    // ---------------------------------------------------------------- Notizen und Aufgaben

    private static Region notes(AppContext app) {
        Path file = app.dirs.root().resolve("notes.txt");
        TextArea area = new TextArea();
        area.setPromptText("Anything you want to keep: ideas, commands, links. It is saved as you type and stays on this computer.");
        area.setWrapText(true);
        area.setWrapText(true);
        area.getStyleClass().add("plain-area");
        VBox.setVgrow(area, Priority.ALWAYS);
        VBox v = body("Notes", area);
        PauseTransition delay = new PauseTransition(Duration.millis(600));
        boolean[] dirty = {false};
        Runnable save = () -> {
            delay.stop();
            if (!dirty[0]) return;
            dirty[0] = false;
            try {
                Files.writeString(file, area.getText());
            } catch (IOException e) {
                app.workspace().toast("Notes could not be saved: " + e.getMessage(), dev.gimbal.ext.Workspace.Tone.ERROR);
            }
        };
        delay.setOnFinished(e -> save.run());
        v.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) {
                save.run();
                return;
            }
            try {
                area.setText(Files.exists(file) ? Files.readString(file) : "");
            } catch (IOException e) {
                area.setPromptText("The notes can't be read.");
                area.setEditable(false); // sonst wuerde der alte Inhalt ueberschrieben
            }
            dirty[0] = false;
        });
        area.textProperty().addListener((o, a, b) -> {
            dirty[0] = true;
            delay.playFromStart();
        });
        return v;
    }

    private static Region todo(AppContext app) {
        VBox list = new VBox(4);
        TextField input = new TextField();
        input.setPromptText("New task, press Enter");
        VBox v = body("Tasks", input, scroll(list));
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            list.getChildren().clear();
            if (app.prefs().home.todos.isEmpty()) {
                // Sonst stuende hier nur eine grosse leere Flaeche
                list.getChildren().add(Ui.label("Nothing to do. Type a task above and press Enter; tick it off when it is done.", "muted", "wrap"));
            }
            for (dev.gimbal.core.Settings.Todo t : app.prefs().home.todos) {
                CheckBox box = new CheckBox(t.text);
                box.setMnemonicParsing(false);
                box.setWrapText(true);
                box.setSelected(t.done);
                box.setMinWidth(0);
                HBox.setHgrow(box, Priority.ALWAYS);
                box.setMaxWidth(Double.MAX_VALUE);
                box.selectedProperty().addListener((o, a, done) -> app.settings.updateQuietly(s -> t.done = done));
                Button remove = Ui.iconButton("fth-x", "Delete", () -> {
                    app.settings.updateQuietly(s -> s.home.todos.remove(t));
                    render[0].run();
                });
                remove.getStyleClass().add("row-action");
                HBox line = new HBox(4, box, remove);
                line.setAlignment(Pos.CENTER_LEFT);
                line.getStyleClass().add("todo-row");
                list.getChildren().add(line);
            }
        };
        input.setOnAction(e -> {
            String text = input.getText().trim();
            if (text.isEmpty()) return;
            app.settings.updateQuietly(s -> s.home.todos.add(0, new dev.gimbal.core.Settings.Todo(text)));
            input.clear();
            render[0].run();
        });
        render[0].run();
        return v;
    }

}
