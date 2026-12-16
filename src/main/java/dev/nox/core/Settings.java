package dev.nox.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Alle Einstellungen als einfache Felder; Jackson schreibt sie nach {@code ~/.nox/settings.json}.
 * Neue Einstellung = neues Feld mit Standardwert. Geaendert wird nur ueber {@link SettingsStore#update}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Settings {
    public Appearance appearance = new Appearance();
    public Terminal terminal = new Terminal();
    public Editor editor = new Editor();
    public Git git = new Git();
    public Files files = new Files();
    public Weather weather = new Weather();
    public Window window = new Window();
    /** Befehls-ID -> Tastenkombination (JavaFX-Schreibweise). Nur Abweichungen vom Standard. */
    public Map<String, String> keybindings = new LinkedHashMap<>();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Appearance {
        public String theme = "nox-midnight";
        public boolean animations = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Terminal {
        public String fontFamily = "Cascadia Mono";
        public double fontSize = 14;
        public double lineHeight = 1.15;
        public CursorStyle cursorStyle = CursorStyle.BAR;
        public boolean cursorBlink = true;
        public int scrollback = 10_000;
        public boolean copyOnSelect = false;
        public boolean warnOnMultilinePaste = true;
        /** ID des Shell-Profils; leer = erstes gefundenes. */
        public String defaultShell = "";
        /** Leer = Benutzerordner. */
        public String startDirectory = "";
        /** Hinweis, wenn ein Befehl im Hintergrund-Tab laenger als so viele Sekunden lief. 0 = aus. */
        public int notifyAfterSeconds = 10;
    }

    public enum CursorStyle { BAR, BLOCK, UNDERLINE }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Editor {
        public double fontSize = 14;
        public int tabSize = 4;
        public boolean insertSpaces = true;
        public boolean wordWrap = false;
        public boolean autoCloseBrackets = true;
        /** Wortvorschlaege schon beim Tippen; Strg+Leertaste geht immer. */
        public boolean autoComplete = true;
        public boolean trimTrailingWhitespace = false;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Git {
        public boolean barEnabled = true;
        public BarStyle barStyle = BarStyle.POWERLINE;
        public BarPosition barPosition = BarPosition.BOTTOM;
        /** Reihenfolge der Segmente. Unbekannte IDs werden ignoriert, neue hinten angehaengt. */
        public List<String> segmentOrder = new ArrayList<>();
        public List<String> hiddenSegments = new ArrayList<>();
        /** Segmente auch zeigen, wenn ihr Zaehler 0 ist. */
        public boolean showEmptySegments = true;
        public boolean autoFetch = true;
        public int autoFetchMinutes = 5;
        public int refreshSeconds = 4;
        public boolean decorateExplorer = true;
    }

    public enum BarStyle { POWERLINE, PILLS, MINIMAL }

    public enum BarPosition { TOP, BOTTOM }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Files {
        public boolean explorerVisible = true;
        public double explorerWidth = 270;
        public boolean followTerminal = true;
        public boolean showHidden = false;
        public boolean gitPanelVisible = false;
        public double gitPanelWidth = 330;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Weather {
        /** Leer = noch kein Ort gewaehlt; dann geht auch keine Anfrage raus. */
        public String city = "";
        public double latitude;
        public double longitude;
        public boolean fahrenheit = false;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Window {
        public double width = 1320;
        public double height = 840;
        public boolean maximized = false;
        public boolean openHomeOnStart = true;
    }
}
