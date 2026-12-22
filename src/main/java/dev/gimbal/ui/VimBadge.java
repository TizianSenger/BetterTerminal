package dev.gimbal.ui;

import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.control.Button;

/** Zeigt in der unteren Leiste, ob der Vim-Modus an ist und in welchem Modus der Editor steht. Ein Klick schaltet um. */
final class VimBadge extends Button {
    private final AppContext app;
    private final StringProperty state = new SimpleStringProperty("");

    VimBadge(AppContext app) {
        super("VIM");
        this.app = app;
        getStyleClass().add("vim-badge");
        setFocusTraversable(false);
        setMinWidth(USE_PREF_SIZE);
        setOnAction(e -> app.commands.run("view.vim"));
        state.addListener((o, a, b) -> update());
        app.settings.onChange(s -> update());
        update();
    }

    void show(GimbalTab tab) {
        state.unbind();
        if (tab instanceof EditorTab e) state.bind(e.vimState());
        else state.set("");
    }

    private void update() {
        boolean on = app.prefs().editor.vim;
        // Unten steht die Anzeige erst, wenn Vim einmal an war; einschalten geht ueber Einstellungen und Befehlspalette
        if (on && !app.prefs().editor.vimUsed) app.settings.updateQuietly(s -> s.editor.vimUsed = true);
        boolean wanted = on || app.prefs().editor.vimUsed;
        setVisible(wanted);
        setManaged(wanted);
        String now = state.get() == null ? "" : state.get();
        setText(!on ? "VIM off" : now.isEmpty() ? "VIM on" : "VIM · " + now);
        getStyleClass().removeAll("on", "insert", "visual");
        if (on) getStyleClass().add("on");
        if (now.startsWith("INSERT") || now.startsWith("REPLACE")) getStyleClass().add("insert");
        else if (now.startsWith("V")) getStyleClass().add("visual");
        String keys = app.commands.displayShortcut("view.vim");
        setTooltip(Ui.tooltip((on ? "Vim mode is on. Click to turn it off" : "Vim mode is off. Click to turn it on") + (keys.isEmpty() ? "" : " (" + keys + ")")));
    }
}
