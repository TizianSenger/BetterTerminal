package dev.gimbal;

import dev.gimbal.companion.CompanionPage;
import dev.gimbal.core.AppCommand;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.FileAction;
import dev.gimbal.ext.FileOpener;
import dev.gimbal.ext.GimbalExtension;
import dev.gimbal.ext.SettingsPage;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.files.FileTypes;
import dev.gimbal.git.GitSegment;
import dev.gimbal.home.Widgets;
import dev.gimbal.media.ConvertDialog;
import dev.gimbal.settings.Pages;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import dev.gimbal.ui.FileTab;
import dev.gimbal.viewer.PdfTab;

import java.util.List;

/** Meldet alles an, was Gimbal mitbringt. Gute Vorlage fuer eigene Erweiterungen. */
public final class BuiltinExtension implements GimbalExtension {
    @Override
    public void register(AppContext app) {
        app.fileOpeners.add(new FileOpener("editor", p -> true, EditorTab::new));
        app.fileOpeners.add(new FileOpener("image", FileTypes::isImage, ImageTab::new));
        app.fileOpeners.add(new FileOpener("media", FileTypes::isMedia, MediaTab::new));

        app.fileOpeners.add(new FileOpener("pdf", FileTypes::isPdf, PdfTab::new));

        app.fileActions.add(new FileAction("Convert to another format …", "fth-repeat", p -> FileTypes.isImage(p) || FileTypes.isMedia(p),
                (a, p) -> ConvertDialog.open(a, List.of(p))));
        app.commands.register(new AppCommand("media.convert", "Media: convert to another format", "fth-repeat", "",
                () -> ConvertDialog.open(app, app.workspace().activeTabProperty().get() instanceof FileTab t ? List.of(t.file()) : List.of())));
        app.commands.register(new AppCommand("media.stopConverting", "Media: stop converting", "fth-x", "", () -> ConvertDialog.stop(app)));

        app.gitSegments.addAll(GitSegment.builtIn());

        app.homeWidgets.addAll(Widgets.builtIn());

        app.settingsPages.add(new SettingsPage("appearance", "Appearance", "fth-droplet", Pages::appearance));
        app.settingsPages.add(new SettingsPage("terminal", "Terminal", "fth-terminal", Pages::terminal));
        app.settingsPages.add(new SettingsPage("editor", "Editor", "fth-code", Pages::editor));
        app.settingsPages.add(new SettingsPage("git", "Git", "fth-git-branch", Pages::git));
        app.settingsPages.add(new SettingsPage("weather", "Weather", "fth-sun", Pages::weather));
        app.settingsPages.add(new SettingsPage("companion", "Companion", "fth-smile", CompanionPage::create));
        app.settingsPages.add(new SettingsPage("keys", "Shortcuts", "fth-command", Pages::keys));

        for (ShellProfile p : app.shells.all()) {
            app.commands.register(new AppCommand("shell." + p.id(), "New terminal: " + p.name(), p.icon(), "",
                    () -> app.workspace().openTerminal(p, null)));
        }
    }
}
