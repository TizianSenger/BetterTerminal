package dev.nox.ext;

import dev.nox.core.AppCommand;
import dev.nox.editor.EditorTab;
import dev.nox.files.FileTypes;
import dev.nox.git.GitSegment;
import dev.nox.home.HomeTab;
import dev.nox.home.WeatherPanel;
import dev.nox.settings.Pages;
import dev.nox.terminal.ShellProfile;
import dev.nox.viewer.ImageTab;
import dev.nox.viewer.MediaTab;

/** Meldet alles an, was Nox mitbringt. Gute Vorlage fuer eigene Erweiterungen. */
public final class BuiltinExtension implements NoxExtension {
    @Override
    public void register(AppContext app) {
        app.fileOpeners.add(new FileOpener("editor", p -> true, EditorTab::new));
        app.fileOpeners.add(new FileOpener("image", FileTypes::isImage, (a, p) -> new ImageTab(p)));
        app.fileOpeners.add(new FileOpener("media", FileTypes::isMedia, (a, p) -> new MediaTab(p)));

        app.gitSegments.addAll(GitSegment.builtIn());

        app.homeWidgets.add(new HomeWidget("greeting", HomeTab::greeting));
        app.homeWidgets.add(new HomeWidget("weather", WeatherPanel::new));
        app.homeWidgets.add(new HomeWidget("quick-start", HomeTab::quickStart));

        app.settingsPages.add(new SettingsPage("appearance", "Aussehen", "fth-droplet", Pages::appearance));
        app.settingsPages.add(new SettingsPage("terminal", "Terminal", "fth-terminal", Pages::terminal));
        app.settingsPages.add(new SettingsPage("editor", "Editor", "fth-code", Pages::editor));
        app.settingsPages.add(new SettingsPage("git", "Git", "fth-git-branch", Pages::git));
        app.settingsPages.add(new SettingsPage("weather", "Wetter", "fth-sun", Pages::weather));
        app.settingsPages.add(new SettingsPage("keys", "Tastenkürzel", "fth-command", Pages::keys));

        for (ShellProfile p : app.shells.all()) {
            app.commands.register(new AppCommand("shell." + p.id(), "Neues Terminal: " + p.name(), p.icon(), "",
                    () -> app.workspace().openTerminal(p, null)));
        }
    }
}
