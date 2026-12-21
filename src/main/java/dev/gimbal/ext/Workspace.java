package dev.gimbal.ext;

import dev.gimbal.core.TextChange;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.PaletteItem;
import javafx.beans.property.ReadOnlyObjectProperty;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Was Tabs, Panels und Erweiterungen mit dem Hauptfenster tun koennen. */
public interface Workspace {
    enum Tone { INFO, SUCCESS, WARNING, ERROR }

    void openTab(GimbalTab tab);

    void closeTab(GimbalTab tab);

    /** Holt das Fenster nach vorn und zeigt den Tab; null = nur das Fenster. */
    default void bringToFront(GimbalTab tab) {
        if (tab != null) openTab(tab);
    }

    List<GimbalTab> tabs();

    ReadOnlyObjectProperty<GimbalTab> activeTabProperty();

    /** Ordner, der gerade im Mittelpunkt steht; folgt dem aktiven Terminal. */
    ReadOnlyObjectProperty<Path> directoryProperty();

    /** Wechselt den Ordner. Nimmt das aktive Terminal mit, wenn es auf Eingabe wartet. */
    void navigateTo(Path directory);

    /** Oeffnet eine Datei mit dem passenden Betrachter oder Editor. */
    void openFile(Path file);

    /** @param line ab 1; 0 = Anfang */
    void openFile(Path file, int line);

    /** Oeffnet die Datei und markiert eine Stelle. @param line ab 1, column ab 0 */
    default void openFile(Path file, int line, int column, int length) {
        openFile(file, line);
    }

    /** Speichert alle geaenderten Dateien, z. B. vor einem Build. False, wenn eine nicht gespeichert werden konnte. */
    default boolean saveAll() {
        return true;
    }

    /** Was im Editor steht, auch Ungespeichertes; leer, wenn die Datei dort nicht offen ist. */
    default Optional<String> editorText(Path file) {
        return Optional.empty();
    }

    /**
     * Benennt die Klasse einer Datei mit allen Verweisen um; die Datei zieht mit. False, wenn sie nicht im Editor offen
     * ist oder der Sprachserver nicht bereit ist.
     */
    default boolean renameClass(Path file, String name, Runnable done) {
        return false;
    }

    /** Aendert eine im Editor offene Datei als einen Schritt. Gespeichert wird nicht. */
    default void editInEditor(Path file, List<TextChange> changes) {}

    TerminalTab openTerminal(ShellProfile profile, Path directory);

    /** Wechselt in den Space des Projekts; gibt es ihn noch nicht, oeffnet sich dort ein Terminal. */
    default void openProject(Path root) {
        openTerminal(null, root);
    }

    /** Ob gerade Tabs dieses Projekts offen sind. */
    default boolean isProjectOpen(Path root) {
        return false;
    }

    /** Das aktive Terminal, sonst das zuletzt benutzte. */
    Optional<TerminalTab> currentTerminal();

    /** Fuehrt einen Befehl in einem freien Terminal dieses Ordners aus, notfalls in einem neuen.
     * Der Befehl wird erst fuer die konkrete Shell gebaut, damit Pfade richtig maskiert sind. */
    TerminalTab runInTerminal(Path directory, Function<ShellProfile, String> command);

    /** Startet eine Aufgabe wie die Knoepfe oben rechts: mit Meldung am Ende, wiederholbar mit "Run: repeat last task". */
    void runTask(dev.gimbal.run.ProjectTask task);

    void toast(String message, Tone tone);

    /** Die Szene des Hauptfensters, etwa als Besitzer eines Dialogs; ein verdeckter Tab hat selbst keine. */
    javafx.scene.Scene scene();

    /** Rueckfrage mit zwei Knoepfen. */
    boolean confirm(String title, String message, String yes);

    /** Einzeilige Eingabe; leer = abgebrochen. */
    Optional<String> prompt(String title, String message, String initial);

    /** Oeffnet die Datei im Texteditor, auch wenn sonst ein Betrachter zustaendig waere, etwa fuer SVG. */
    default void openAsText(Path file) {
        openFile(file);
    }

    /** Abfrage mit verdecktem Feld, etwa fuer ein Passwort. */
    default Optional<String> promptSecret(String title, String message) {
        return prompt(title, message, "");
    }

    void openUrl(String url);

    /** Auswahlliste mit Suche. */
    void choose(String title, List<PaletteItem> items);
}
