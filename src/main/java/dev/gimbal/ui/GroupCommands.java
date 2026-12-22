package dev.gimbal.ui;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.ProjectGroup;
import dev.gimbal.core.ProjectGroups;
import dev.gimbal.core.Texts;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.run.Runner;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Projektgruppen bedienen: anlegen, oeffnen, erweitern, schliessen, alles starten. Eine Gruppe fasst mehrere Ordner,
 * etwa ein Repository fuer das Frontend und eines fuer das Backend, zu einem Projekt mit einer Kachel zusammen.
 */
final class GroupCommands {
    private final AppContext app;
    private final MainWindow window;
    private final Runner runner;
    /** Projekte, die gerade offen sind (Spaces ohne Home und ohne Gruppen). */
    private final Supplier<List<Path>> openProjects;

    GroupCommands(AppContext app, MainWindow window, Runner runner, Supplier<List<Path>> openProjects) {
        this.app = app;
        this.window = window;
        this.runner = runner;
        this.openProjects = openProjects;
    }

    /** Die Gruppe, in der man gerade arbeitet. */
    Optional<ProjectGroup> current() {
        return ProjectGroups.byFile(window.activeSpace()).or(() -> ProjectGroups.containing(window.directoryProperty().get()));
    }

    // ---------------------------------------------------------------- Anlegen

    /** Fasst offene Projekte zu einer Gruppe zusammen; welche, waehlt man aus. */
    void create() {
        List<Path> candidates = openProjects.get().stream().filter(Files::isDirectory).toList();
        if (candidates.size() < 2) {
            app.workspace().toast("Open the projects first, for example a terminal in each folder. A group needs at least two.", Tone.INFO);
            return;
        }
        List<String> names = candidates.stream().map(p -> Texts.name(p) + "   " + p.getParent()).toList();
        Optional<List<Integer>> chosen = Dialogs.chooseMany(window.getScene(), "New project group",
                "Which projects belong together?", names);
        if (chosen.isEmpty()) return;
        List<Path> folders = chosen.get().stream().map(candidates::get).toList();
        if (folders.size() < 2) {
            app.workspace().toast("Pick at least two projects.", Tone.INFO);
            return;
        }
        String suggested = suggestName(folders);
        Optional<String> name = app.workspace().prompt("New project group", "Name of the group", suggested);
        if (name.isEmpty()) return;
        Path file = fileFor(folders, name.get());
        if (Files.exists(file) && !app.workspace().confirm("New project group", file + " exists. Replace it?", "Replace")) return;
        try {
            ProjectGroup g = app.groups.create(name.get(), file, folders);
            app.activity.note("Created project group " + g.name() + " in " + file);
            show(g);
        } catch (IOException e) {
            app.workspace().toast("Creating the group failed: " + Texts.message(e), Tone.ERROR);
        }
    }

    /** "frontend" und "backend" in "shop": "shop"; sonst die Namen hintereinander. */
    static String suggestName(List<Path> folders) {
        Path parent = new ProjectGroup("x", folders.get(0).resolveSibling("x" + ProjectGroup.ENDING), folders).commonParent();
        if (parent != null && parent.getFileName() != null && parent.getNameCount() > 1) return Texts.name(parent);
        return String.join(" + ", folders.stream().map(Texts::name).toList());
    }

    /** Die Datei liegt im gemeinsamen Elternordner, so finden andere sie neben den Repositories. */
    static Path fileFor(List<Path> folders, String name) {
        Path parent = new ProjectGroup(name, folders.get(0).resolveSibling("x" + ProjectGroup.ENDING), folders).commonParent();
        if (parent == null) parent = folders.get(0).getParent();
        String base = name.strip().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}._-]+", "-").replaceAll("^-+|-+$", "");
        return parent.resolve((base.isEmpty() ? "project" : base) + ProjectGroup.ENDING);
    }

    // ---------------------------------------------------------------- Oeffnen und anzeigen

    void chooseAndOpen() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open project group");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Project group (*" + ProjectGroup.ENDING + ")", "*" + ProjectGroup.ENDING));
        Path dir = window.directoryProperty().get();
        if (dir != null && Files.isDirectory(dir)) chooser.setInitialDirectory(dir.toFile());
        File f = dev.gimbal.ui.Native.open(chooser, window.getScene().getWindow());
        if (f != null) open(f.toPath());
    }

    /** Oeffnet die Gruppe aus dieser Datei, etwa nach einem Klick im Explorer. */
    void open(Path file) {
        try {
            ProjectGroup g = app.groups.open(file);
            app.activity.note("Opened project group " + g.name());
            List<Path> missing = g.folders().stream().filter(p -> !Files.isDirectory(p)).toList();
            if (!missing.isEmpty()) {
                app.workspace().toast("Not found: " + String.join(", ", missing.stream().map(Path::toString).toList()), Tone.WARNING);
            }
            show(g);
        } catch (IOException e) {
            app.workspace().toast("Can't open the project group: " + Texts.message(e), Tone.ERROR);
        }
    }

    /** Wechselt in die Gruppe; ohne offene Tabs dort startet ein Terminal im ersten Ordner. */
    private void show(ProjectGroup g) {
        if (window.isProjectOpen(g.file())) {
            window.selectSpace(g.file());
            return;
        }
        Path first = g.folders().stream().filter(Files::isDirectory).findFirst().orElse(null);
        if (first != null) window.openTerminal(null, first);
    }

    // ---------------------------------------------------------------- Aendern

    void addFolder() {
        Optional<ProjectGroup> g = current();
        if (g.isEmpty()) {
            app.workspace().toast("You are not in a project group. Create or open one first.", Tone.INFO);
            return;
        }
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add a folder to " + g.get().name());
        Path parent = g.get().commonParent();
        if (parent != null && Files.isDirectory(parent)) chooser.setInitialDirectory(parent.toFile());
        File f = dev.gimbal.ui.Native.folder(chooser, window.getScene().getWindow());
        if (f == null) return;
        try {
            ProjectGroup now = app.groups.add(g.get(), f.toPath());
            app.activity.note("Added " + Texts.name(f.toPath()) + " to " + now.name());
        } catch (IOException e) {
            app.workspace().toast("Saving the group failed: " + Texts.message(e), Tone.ERROR);
        }
    }

    void close() {
        current().ifPresentOrElse(g -> {
            app.groups.close(g);
            app.activity.note("Closed project group " + g.name() + ", its folders are single projects again");
        }, () -> app.workspace().toast("You are not in a project group.", Tone.INFO));
    }

    /** Die Datei selbst im Editor, etwa um Ordner zu entfernen oder umzusortieren. */
    void editFile() {
        current().ifPresentOrElse(g -> app.workspace().openTab(new EditorTab(app, g.file())),
                () -> app.workspace().toast("You are not in a project group.", Tone.INFO));
    }

    void runAll() {
        current().ifPresentOrElse(runner::runAll,
                () -> app.workspace().toast("You are not in a project group. Create one with “Project group: create”.", Tone.INFO));
    }

    /** Holt in jedem Repository der Gruppe die neuen Commits, etwa vor dem Start von Frontend und Backend. */
    void pullAll() {
        Optional<ProjectGroup> g = current();
        if (g.isEmpty()) {
            app.workspace().toast("You are not in a project group.", Tone.INFO);
            return;
        }
        if (!app.workspace().saveAll()) return;
        dev.gimbal.core.Activity.Task task = app.activity.start("Pulling all of " + g.get().name() + " …");
        dev.gimbal.core.Async.run(() -> pull(g.get().folders()), result -> {
            app.git.refresh();
            if (result.failed().isEmpty()) {
                task.done(result.pulled().isEmpty() ? "Nothing to pull in " + g.get().name() + ": no repository has a remote"
                        : "Pulled " + String.join(", ", result.pulled()));
            } else {
                task.failed("Pull failed in " + String.join(", ", result.failed().keySet()));
                result.failed().forEach((name, why) -> app.workspace().toast("Pull in " + name + " failed: " + why, Tone.ERROR));
            }
        }, t -> task.failed("Pull failed: " + Texts.message(t)));
    }

    record PullResult(List<String> pulled, java.util.Map<String, String> failed) {}

    /** Blockiert. Repositorys ohne Remote werden uebersprungen, ein Fehler haelt die anderen nicht auf. */
    static PullResult pull(List<Path> folders) {
        List<String> pulled = new ArrayList<>();
        java.util.Map<String, String> failed = new java.util.LinkedHashMap<>();
        for (Path folder : folders) {
            Optional<Path> root = dev.gimbal.git.GitService.findRoot(folder);
            if (root.isEmpty() || !dev.gimbal.git.GitService.hasRemote(root.get())) continue;
            try {
                dev.gimbal.git.GitService.pull(root.get());
                pulled.add(Texts.name(folder));
            } catch (IOException e) {
                failed.put(Texts.name(folder), Texts.shorten(Texts.message(e).lines().findFirst().orElse(""), 120));
            }
        }
        return new PullResult(pulled, failed);
    }

    /** Fuer den Explorer: Die Datei einer Gruppe oeffnet die Gruppe, nicht den Text. */
    static boolean opensAsGroup(Path file) {
        return ProjectGroup.isGroupFile(file) && Files.isRegularFile(file);
    }

    static List<Path> withoutHome(List<Path> spaces) {
        List<Path> result = new ArrayList<>();
        for (Path s : spaces) {
            if (Spaces.HOME.equals(s) || ProjectGroups.byFile(s).isPresent() || PathUtil.neverAProject(s)) continue;
            result.add(s);
        }
        return result;
    }
}
