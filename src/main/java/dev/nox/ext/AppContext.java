package dev.nox.ext;

import dev.nox.core.AppDirs;
import dev.nox.core.CommandRegistry;
import dev.nox.core.Settings;
import dev.nox.core.SettingsStore;
import dev.nox.editor.LanguageRegistry;
import dev.nox.files.DirectoryHistory;
import dev.nox.git.GitMonitor;
import dev.nox.git.GitSegment;
import dev.nox.terminal.ShellRegistry;
import dev.nox.theme.ThemeManager;
import dev.nox.weather.WeatherService;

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
    public final DirectoryHistory history;
    public final GitMonitor git;
    public final WeatherService weather = new WeatherService();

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
        history = new DirectoryHistory(dirs.historyFile());
        git = new GitMonitor(settings);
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
