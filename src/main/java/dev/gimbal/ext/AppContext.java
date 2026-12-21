package dev.gimbal.ext;

import dev.gimbal.core.AppDirs;
import dev.gimbal.core.CommandRegistry;
import dev.gimbal.core.Settings;
import dev.gimbal.core.SettingsStore;
import dev.gimbal.debug.Breakpoints;
import dev.gimbal.debug.Debugger;
import dev.gimbal.editor.Drafts;
import dev.gimbal.editor.LanguageRegistry;
import dev.gimbal.files.PathHistory;
import dev.gimbal.git.GitMonitor;
import dev.gimbal.git.GitPrompt;
import dev.gimbal.git.GitSegment;
import dev.gimbal.git.GitService;
import dev.gimbal.lsp.LspService;
import dev.gimbal.terminal.PromptServer;
import dev.gimbal.terminal.RunResult;
import dev.gimbal.terminal.ShellRegistry;
import dev.gimbal.theme.ProjectColors;
import dev.gimbal.theme.ThemeManager;
import dev.gimbal.weather.WeatherService;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Alle Dienste und Registrierungen der App an einer Stelle. Wird einmal in GimbalApp gebaut. */
public final class AppContext {
    public final AppDirs dirs;
    public final SettingsStore settings;
    public final ThemeManager themes;
    public final ProjectColors projectColors;
    public final CommandRegistry commands;
    public final ShellRegistry shells = new ShellRegistry();
    public final LanguageRegistry languages;
    /** Besuchte Ordner. */
    public final PathHistory history;
    public final PathHistory recentFiles;
    public final GitMonitor git;
    public final LspService lsp;
    public final Breakpoints breakpoints;
    public final Debugger debug;
    /** Ungespeicherter Text aus dem Editor. */
    public final Drafts drafts;
    public final WeatherService weather = new WeatherService();
    /** Liefert den Shells die Git-Infos fuer ihren Prompt. */
    public final PromptServer prompt = new PromptServer(this::gitPrompt);

    /** Was gerade passiert: getippt, gebaut, getestet ... */
    public final WorkEvents work = new WorkEvents();
    /** Offene Projektgruppen: mehrere Ordner, etwa Frontend und Backend, als ein Projekt. */
    public final dev.gimbal.core.ProjectGroups groups;
    /** Was Gimbal von sich aus tut; die Leiste unten zeigt es. Erweiterungen duerfen hier auch melden. */
    public final dev.gimbal.core.Activity activity = new dev.gimbal.core.Activity();

    /** Schreibt mit, was der Nutzer tut; hilft, Fehler nachzuvollziehen. */
    public final dev.gimbal.core.ActionLog actions;

    /** Letzter fehlgeschlagener oder aus dem Editor gestarteter Befehl, null am Anfang. */
    public final ObjectProperty<RunResult> lastRun = new SimpleObjectProperty<>();

    public final List<FileOpener> fileOpeners = new ArrayList<>();
    public final List<FileAction> fileActions = new ArrayList<>();
    public final List<GitSegment> gitSegments = new ArrayList<>();
    public final List<HomeWidget> homeWidgets = new ArrayList<>();
    public final List<SettingsPage> settingsPages = new ArrayList<>();

    private Workspace workspace;

    public AppContext(AppDirs dirs) {
        this.dirs = dirs;
        settings = new SettingsStore(dirs.settingsFile());
        actions = new dev.gimbal.core.ActionLog(dirs.logs(), () -> prefs().logs.actions);
        themes = new ThemeManager(settings, dirs.themes());
        projectColors = new ProjectColors(settings);
        commands = new CommandRegistry(settings);
        languages = new LanguageRegistry(dirs.languages());
        history = new PathHistory(dirs.historyFile(), Files::isDirectory);
        recentFiles = new PathHistory(dirs.root().resolve("files.json"), Files::isRegularFile);
        git = new GitMonitor(settings);
        drafts = new Drafts(dirs.drafts());
        lsp = new LspService(settings, dirs.root().resolve("lsp"));
        lsp.setActivity(activity);
        groups = new dev.gimbal.core.ProjectGroups(settings);
        GitService.setTrust(lsp::isTrusted);
        breakpoints = new Breakpoints(dirs.root().resolve("breakpoints.json"));
        debug = new Debugger(this);
    }

    private String gitPrompt(Path dir, boolean branchShown, String known) throws IOException {
        Settings.Git g = prefs().git;
        Path root = g.promptEnabled ? GitService.findRoot(dir).orElse(null) : null;
        if (root == null) return "";
        return GitPrompt.ansi(GitPrompt.parts(known.isEmpty() ? GitService.status(root) : GitService.statusOf(root, known), gitSegments, g, branchShown), g.promptStyle, themes.current());
    }

    public Settings prefs() {
        return settings.get();
    }

    public Workspace workspace() {
        return workspace;
    }

    public void attach(Workspace w) {
        workspace = w;
    }
}
