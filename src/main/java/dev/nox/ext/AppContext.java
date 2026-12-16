package dev.nox.ext;

import dev.nox.core.AppDirs;
import dev.nox.core.CommandRegistry;
import dev.nox.core.Settings;
import dev.nox.core.SettingsStore;
import dev.nox.editor.LanguageRegistry;
import dev.nox.files.PathHistory;
import dev.nox.git.GitMonitor;
import dev.nox.git.GitPrompt;
import dev.nox.git.GitSegment;
import dev.nox.git.GitService;
import dev.nox.lsp.LspService;
import dev.nox.terminal.PromptServer;
import dev.nox.terminal.RunResult;
import dev.nox.terminal.ShellRegistry;
import dev.nox.theme.ThemeManager;
import dev.nox.weather.WeatherService;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Alle Dienste und Registrierungen der App an einer Stelle. Wird einmal in NoxApp gebaut. */
public final class AppContext {
    public final AppDirs dirs;
    public final SettingsStore settings;
    public final ThemeManager themes;
    public final CommandRegistry commands;
    public final ShellRegistry shells = new ShellRegistry();
    public final LanguageRegistry languages;
    /** Besuchte Ordner. */
    public final PathHistory history;
    public final PathHistory recentFiles;
    public final GitMonitor git;
    public final LspService lsp;
    public final WeatherService weather = new WeatherService();
    /** Liefert den Shells die Git-Infos fuer ihren Prompt. */
    public final PromptServer prompt = new PromptServer(this::gitPrompt);

    /** Letzter fehlgeschlagener oder aus dem Editor gestarteter Befehl, null am Anfang. */
    public final ObjectProperty<RunResult> lastRun = new SimpleObjectProperty<>();

    public final List<FileOpener> fileOpeners = new ArrayList<>();
    public final List<GitSegment> gitSegments = new ArrayList<>();
    public final List<HomeWidget> homeWidgets = new ArrayList<>();
    public final List<SettingsPage> settingsPages = new ArrayList<>();

    private Workspace workspace;

    public AppContext(AppDirs dirs) {
        this.dirs = dirs;
        settings = new SettingsStore(dirs.settingsFile());
        themes = new ThemeManager(settings, dirs.themes());
        commands = new CommandRegistry(settings);
        languages = new LanguageRegistry(dirs.languages());
        history = new PathHistory(dirs.historyFile(), Files::isDirectory);
        recentFiles = new PathHistory(dirs.root().resolve("files.json"), Files::isRegularFile);
        git = new GitMonitor(settings);
        lsp = new LspService(settings, dirs.root().resolve("lsp"));
    }

    private String gitPrompt(Path dir, boolean branchShown) throws IOException {
        Settings.Git g = prefs().git;
        Path root = g.promptEnabled ? GitService.findRoot(dir).orElse(null) : null;
        if (root == null) return "";
        return GitPrompt.ansi(GitPrompt.parts(GitService.status(root), gitSegments, g, branchShown), g.promptStyle, themes.current());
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
