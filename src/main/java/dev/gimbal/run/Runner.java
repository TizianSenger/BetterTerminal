package dev.gimbal.run;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.ProjectGroup;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.run.ProjectDetector.Project;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.terminal.Installed;
import dev.gimbal.terminal.RunResult;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.PaletteItem;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Startet, wiederholt und stoppt die Aufgaben des Projekts, in dem man gerade arbeitet. */
public final class Runner {
    private static final String NO_PROJECT = "No project found here. Gimbal knows Maven, Gradle, npm, Cargo, Go, .NET, Python and Make.";

    private final AppContext app;
    private final ReadOnlyObjectWrapper<Project> project = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper();
    private final ReadOnlyObjectWrapper<FileRun> file = new ReadOnlyObjectWrapper<>();
    private final ChangeListener<Boolean> busyListener = (o, a, b) -> running.set(b);
    private long detection;
    private ProjectTask last;
    private ProjectTask pending;
    private TerminalTab terminal;
    /** Terminals von "Run all" einer Projektgruppe; Stop haelt sie alle an. */
    private final List<TerminalTab> groupTerminals = new ArrayList<>();

    public Runner(AppContext app) {
        this.app = app;
        app.lastRun.addListener((o, before, run) -> finished(run));
    }

    /** Sucht das Projekt zu diesem Ordner, im Hintergrund. */
    public void refresh(Path dir) {
        long run = ++detection;
        Async.run(() -> ProjectDetector.detect(dir), p -> {
            if (run == detection) project.set(p.orElse(null));
        });
    }

    public ReadOnlyObjectProperty<Project> projectProperty() { return project.getReadOnlyProperty(); }

    /** Die Datei im Editor, die sich auch ohne Projekt starten laesst. */
    public record FileRun(String name, Path file, Runnable action) {}

    /** @param run null, wenn der aktive Tab nichts zu starten hat */
    public void setFile(FileRun run) { file.set(run); }

    public ReadOnlyObjectProperty<FileRun> fileProperty() { return file.getReadOnlyProperty(); }

    /** True, solange die zuletzt gestartete Aufgabe laeuft. */
    public ReadOnlyBooleanProperty runningProperty() { return running.getReadOnlyProperty(); }

    public Optional<ProjectTask> lastTask() { return Optional.ofNullable(last); }

    /** Startet die Aufgabe des Projekts; fehlt ein Startbefehl, wird die offene Datei gestartet. */
    public void run(Kind kind) {
        Project p = project.get();
        Optional<ProjectTask> task = p == null ? Optional.empty() : p.first(kind);
        if (task.isEmpty() && kind == Kind.RUN && file.get() != null) {
            file.get().action().run();
        } else if (p == null) {
            app.workspace().toast(NO_PROJECT, Tone.INFO);
        } else if (task.isPresent()) {
            start(task.get());
        } else {
            app.workspace().toast("This " + p.type() + " project has no " + kind.name().toLowerCase(Locale.ROOT)
                    + " task. Pick one from the list.", Tone.INFO);
            choose();
        }
    }

    public void choose() {
        Project p = project.get();
        if (p == null) {
            app.workspace().toast(NO_PROJECT, Tone.INFO);
            return;
        }
        app.workspace().choose("Run a task of " + p.name(), items(p));
    }

    List<PaletteItem> items(Project p) {
        return p.tasks().stream().map(t -> new PaletteItem(t.name(), t.display() + "  ·  " + p.type(), icon(t.kind()), "",
                () -> start(t))).toList();
    }

    public void again() {
        if (last == null) choose();
        else start(last);
    }

    public void stop() {
        boolean any = false;
        for (TerminalTab t : groupTerminals) {
            if (t.isRunningCommand()) {
                t.view().session().send("\u0003");
                any = true;
            }
        }
        groupTerminals.clear();
        if (terminal != null && terminal.isRunningCommand()) terminal.view().session().send("\u0003");
        else if (!any) app.workspace().toast("Nothing is running.", Tone.INFO);
    }

    /**
     * Startet jeden Teil einer Projektgruppe in seinem eigenen Terminal, etwa "npm run dev" im Frontend und
     * "mvn spring-boot:run" im Backend. Teile ohne Startbefehl werden uebersprungen und genannt.
     */
    public void runAll(ProjectGroup group) {
        if (!app.workspace().saveAll()) return;
        Activity.Task looking = app.activity.start("Starting all of " + group.name() + " …");
        Async.run(() -> {
            List<ProjectTask> tasks = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            for (Path folder : group.folders()) {
                Optional<ProjectTask> t = ProjectDetector.detect(folder).flatMap(p -> p.first(Kind.RUN));
                if (t.isPresent() && Installed.problem(t.get().display()).isEmpty()) tasks.add(t.get());
                else skipped.add(dev.gimbal.core.Texts.name(folder));
            }
            return new GroupRun(tasks, skipped);
        }, run -> {
            groupTerminals.clear();
            for (ProjectTask t : run.tasks()) groupTerminals.add(app.workspace().runInTerminal(t.dir(), t::command));
            String started = run.tasks().stream().map(t -> dev.gimbal.core.Texts.name(t.dir()) + " (" + t.display() + ")").collect(java.util.stream.Collectors.joining(", "));
            if (run.tasks().isEmpty()) looking.failed("Nothing to start in " + group.name() + ": no part has a run task");
            else looking.done("Started " + started + (run.skipped().isEmpty() ? "" : "; nothing to run in " + String.join(", ", run.skipped())));
            if (!run.skipped().isEmpty()) app.workspace().toast("Nothing to run in " + String.join(", ", run.skipped()) + ". Gimbal knows Maven, Gradle, npm, Cargo, Go, .NET, Python and Make.", Tone.INFO);
            for (TerminalTab t : groupTerminals) t.busyProperty().addListener((o, a, busy) -> running.set(groupTerminals.stream().anyMatch(x -> x.busyProperty().get())
                    || terminal != null && terminal.busyProperty().get()));
            if (!run.tasks().isEmpty()) running.set(true);
        }, t -> looking.failed("Couldn't start " + group.name() + ": " + dev.gimbal.core.Texts.message(t)));
    }

    private record GroupRun(List<ProjectTask> tasks, List<String> skipped) {}

    public void start(ProjectTask task) {
        if (!app.workspace().saveAll()) return;
        Async.run(() -> Installed.problem(task.display()), problem -> {
            if (problem.isPresent()) app.workspace().toast(problem.get(), Tone.WARNING);
            else launch(task);
        });
    }

    private void launch(ProjectTask task) {
        last = task;
        pending = task;
        if (terminal != null) terminal.busyProperty().removeListener(busyListener);
        terminal = app.workspace().runInTerminal(task.dir(), task::command);
        terminal.busyProperty().addListener(busyListener);
        running.set(true);
    }

    private void finished(RunResult run) {
        if (pending == null || run == null || !run.fromEditor()) return;
        ProjectTask task = pending;
        pending = null;
        running.set(false);
        String time = run.duration().toSeconds() >= 1 ? " in " + format(run.duration().toSeconds()) : "";
        if (run.exitCode() == 0) {
            app.workspace().toast("✓ " + task.name() + " succeeded" + time, Tone.SUCCESS);
        } else if (run.exitCode() > 0) {
            app.workspace().toast("✗ " + task.name() + " failed with exit code " + run.exitCode() + time, Tone.ERROR);
        }
    }

    static String format(long seconds) {
        return seconds >= 60 ? seconds / 60 + " min " + seconds % 60 + " s" : seconds + " s";
    }

    public static String icon(Kind kind) {
        return switch (kind) {
            case RUN -> "fth-play";
            case BUILD -> "fth-package";
            case TEST -> "fth-check-circle";
            case OTHER -> "fth-terminal";
        };
    }
}
