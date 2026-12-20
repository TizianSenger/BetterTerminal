package dev.gimbal.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.Node;

import java.nio.file.Path;
import java.util.Optional;

/** Basis fuer alles, was in einem Tab lebt: Terminal, Editor, Bild, Einstellungen ... */
public abstract class GimbalTab {
    private final StringProperty title = new SimpleStringProperty("");
    private final StringProperty icon = new SimpleStringProperty("fth-square");
    private final StringProperty tooltip = new SimpleStringProperty("");
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final BooleanProperty modified = new SimpleBooleanProperty(false);

    protected GimbalTab(String title, String icon) {
        this.title.set(title);
        this.icon.set(icon);
    }

    public abstract Node content();

    /** Tabs mit gleichem Schluessel gibt es nur einmal, z. B. eine Datei oder die Einstellungen. Null = beliebig oft. */
    public String key() {
        return null;
    }

    /** Ordner, auf den sich Git-Leiste und Explorer beziehen. */
    public Optional<Path> directory() {
        return Optional.empty();
    }

    /** Angaben fuer die Horizon-Leiste unten rechts, etwa Zeile und Spalte; null = keine. */
    public Node statusBar() {
        return null;
    }

    public void onShown() {}

    public void onHidden() {}

    /** Hat sich die Datei draussen geaendert, neu laden. Wird fuer sichtbare Tabs regelmaessig aufgerufen; nicht blockieren. */
    public void reloadIfChanged() {}

    /** False haelt den Tab offen, z. B. bei ungespeicherten Aenderungen. */
    public boolean confirmClose() {
        return true;
    }

    /** Ressourcen freigeben. */
    public void dispose() {}

    public final StringProperty titleProperty() { return title; }
    public final StringProperty iconProperty() { return icon; }
    public final StringProperty tooltipProperty() { return tooltip; }
    public final BooleanProperty busyProperty() { return busy; }
    public final BooleanProperty modifiedProperty() { return modified; }
}
