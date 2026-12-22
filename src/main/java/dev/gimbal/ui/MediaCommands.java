package dev.gimbal.ui;

import dev.gimbal.core.AppCommand;
import dev.gimbal.core.AppCommand.Scope;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import javafx.beans.value.ObservableValue;

/**
 * Die Befehle zum Bearbeiten von Bildern, Videos und Audio. Ihre Kuerzel gelten nur, solange ein Tab bearbeitet wird;
 * im Betrachter bleibt etwa die Leertaste, was sie war.
 */
public final class MediaCommands {
    /** Ein Tab, der sich bearbeiten laesst. */
    public interface Target {
        /** True, solange der Bearbeiten-Modus an ist. */
        boolean editing();

        /** Wechselt in den Bearbeiten-Modus. */
        void edit();

        /** @param command Name ohne "media.", etwa "undo"; was der Tab nicht kennt, tut nichts */
        void command(String command);
    }

    private MediaCommands() {}

    static void register(AppContext app, ObservableValue<GimbalTab> active) {
        app.commands.register(new AppCommand("media.edit", "Media: edit this image, video or audio", "fth-edit-2", "", () -> {
            if (active.getValue() instanceof Target t) t.edit();
            else app.workspace().toast("Open an image, a video or an audio file first.", Tone.INFO);
        }));
        add(app, active, "save", "save", "fth-save", "Ctrl+S");
        add(app, active, "saveAs", "save as …", "fth-save", "Ctrl+Shift+S");
        add(app, active, "undo", "undo", "fth-corner-up-left", "Ctrl+Z");
        add(app, active, "redo", "redo", "fth-corner-up-right", "Ctrl+Y");
        // Wie in Adobe-Programmen geht Wiederholen auch mit Ctrl+Shift+Z
        add(app, active, "redoShift", "redo", "redo (as in Adobe programs)", "fth-corner-up-right", "Ctrl+Shift+Z");
        add(app, active, "adjust", "looks", "fth-image", "C");
        add(app, active, "looks", "page: looks", "fth-image", "1");
        add(app, active, "light", "page: light and curve", "fth-sun", "2");
        add(app, active, "color", "page: color", "fth-droplet", "3");
        add(app, active, "effects", "page: effects", "fth-star", "4");
        add(app, active, "areas", "page: areas", "fth-target", "5");
        add(app, active, "enhance", "page: upscale and smooth motion", "fth-trending-up", "6");
        add(app, active, "ai", "page: AI", "fth-cpu", "7");
        add(app, active, "compare", "before and after side by side", "fth-columns", "B");
        add(app, active, "text", "text in the video", "fth-type", "T");
        add(app, active, "sound", "sound and effects", "fth-music", "M");
        add(app, active, "preview", "calculate a preview", "fth-film", "P");
        add(app, active, "apply", "apply the crop or the selection", "fth-check", "Enter");
        add(app, active, "cancel", "leave the tool or discard the selection", "fth-x", "Esc");
        add(app, active, "delete", "delete the selection", "fth-trash-2", "Delete");
        add(app, active, "play", "play or pause", "fth-play", "Space");
        add(app, active, "start", "selection starts here", "fth-chevrons-right", "I");
        add(app, active, "end", "selection ends here", "fth-chevrons-left", "O");
        add(app, active, "split", "split here", "fth-scissors", "S");
        add(app, active, "back", "back 5 seconds", "fth-rewind", "J");
        add(app, active, "pause", "pause", "fth-pause", "K");
        add(app, active, "forward", "forward 5 seconds", "fth-fast-forward", "L");
    }

    private static void add(AppContext app, ObservableValue<GimbalTab> active, String id, String title, String icon, String shortcut) {
        add(app, active, id, id, title, icon, shortcut);
    }

    /** @param command was der Tab ausfuehrt; mehrere Befehle mit eigenen Kuerzeln koennen dasselbe tun */
    private static void add(AppContext app, ObservableValue<GimbalTab> active, String id, String command, String title, String icon, String shortcut) {
        app.commands.register(new AppCommand("media." + id, "Media: " + title, icon, shortcut, Scope.MEDIA, () -> {
            if (active.getValue() instanceof Target t && t.editing()) t.command(command);
            else app.workspace().toast("This works while editing an image, a video or an audio file.", Tone.INFO);
        }));
    }
}
