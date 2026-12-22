package dev.gimbal.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Alle Einstellungen als einfache Felder; Jackson schreibt sie nach {@code ~/.gimbal/settings.json}.
 * Neue Einstellung = neues Feld mit Standardwert. Geaendert wird nur ueber {@link SettingsStore#update}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Settings {
    /** Stand des Formats, fuer einmalige Umstellungen beim Update. */
    public int version = VERSION;

    public static final int VERSION = 6;
    public Appearance appearance = new Appearance();
    public Terminal terminal = new Terminal();
    public Editor editor = new Editor();
    public Lsp lsp = new Lsp();
    public Git git = new Git();
    public Files files = new Files();
    public Weather weather = new Weather();
    public Window window = new Window();
    public Home home = new Home();
    public Companion companion = new Companion();
    public Logs logs = new Logs();
    /** Befehls-ID -> Tastenkombination (JavaFX-Schreibweise). Nur Abweichungen vom Standard. */
    public Map<String, String> keybindings = new LinkedHashMap<>();

    /**
     * Stellt alles zurueck, was sich auf den Einstellungsseiten waehlen laesst. Was der Nutzer angelegt hat, bleibt:
     * Aufgaben, Anordnung der Startseite, Projektfarben, vertraute Projekte, Wetterort und die Aufteilung des Fensters.
     */
    void resetToDefaults() {
        Settings d = new Settings();
        appearance = d.appearance;
        terminal = d.terminal;
        editor = d.editor;
        git = d.git;
        companion = d.companion;
        logs = d.logs;
        keybindings = d.keybindings;
        lsp.enabled = d.lsp.enabled;
        lsp.javaHome = d.lsp.javaHome;
        files.followTerminal = d.files.followTerminal;
        files.showHidden = d.files.showHidden;
        weather.fahrenheit = d.weather.fahrenheit;
        window.openHomeOnStart = d.window.openHomeOnStart;
        window.restoreTabs = d.window.restoreTabs;
        window.bottomBar = d.window.bottomBar;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Appearance {
        public String theme = "gimbal-ink";
        public boolean animations = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Terminal {
        public String fontFamily = "Cascadia Mono";
        public double fontSize = 14;
        public double lineHeight = 1.15;
        public CursorStyle cursorStyle = CursorStyle.BAR;
        public boolean cursorBlink = true;
        /** Befehle als Bloecke mit Rand, Ergebnis und Aktionen zeigen. */
        public boolean blocks = true;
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

    public enum MarkdownMode { SOURCE, SPLIT, PREVIEW }

    public enum CursorStyle { BAR, BLOCK, UNDERLINE }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Editor {
        public double fontSize = 14;
        public int tabSize = 4;
        public boolean insertSpaces = true;
        public boolean wordWrap = false;
        /** Wie Markdown-Dateien aufgehen; wird beim Umschalten gemerkt. */
        public MarkdownMode markdownMode = MarkdownMode.SPLIT;
        public boolean autoCloseBrackets = true;
        /** Wortvorschlaege schon beim Tippen; Strg+Leertaste geht immer. */
        public boolean autoComplete = true;
        public boolean trimTrailingWhitespace = false;
        /** Tasten wie in Vim: Normal-, Einfuege- und Auswahlmodus. */
        public boolean vim = false;
        /** War Vim schon einmal an? Erst dann steht unten die Anzeige; fuer alle anderen waere "VIM off" nur ein Raetsel. */
        public boolean vimUsed = false;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Lsp {
        public boolean enabled = true;
        /** Eigenes JDK, leer = automatisch. */
        public String javaHome = "";
        /** Projektordner, die analysiert werden duerfen. */
        public List<String> trusted = new ArrayList<>();
        /** Sprachserver, deren Installationshinweis weggeklickt wurde. */
        public List<String> dismissed = new ArrayList<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Git {
        /** Git-Infos hinter dem Pfad im Prompt zeigen. */
        public boolean promptEnabled = true;
        public PromptStyle promptStyle = PromptStyle.WORDS;
        /** Auch Angaben mit 0 zeigen; sonst steht bei einem sauberen Stand nur "sauber". */
        public boolean showZero = false;
        /** Reihenfolge der Angaben. Unbekannte IDs werden ignoriert, neue hinten angehaengt. */
        public List<String> segmentOrder = new ArrayList<>();
        public List<String> hiddenSegments = new ArrayList<>();
        public boolean autoFetch = true;
        public int autoFetchMinutes = 5;
        public int refreshSeconds = 4;
        public boolean decorateExplorer = true;
        /** Unterschiede nebeneinander statt untereinander; wird beim Umschalten gemerkt. */
        public boolean sideBySide = false;
    }

    public enum PromptStyle { WORDS, COMPACT, POWERLINE }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Files {
        public boolean explorerVisible = true;
        public double explorerWidth = 250;
        public boolean followTerminal = true;
        public boolean showHidden = false;
        public boolean gitPanelVisible = false;
        public double gitPanelWidth = 300;
        public double problemsHeight = 180;
        /** Offene Projektgruppen: Pfade ihrer Dateien *.gimbal.json. */
        public java.util.List<String> groups = new java.util.ArrayList<>();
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
    public static class Home {
        /** Anordnung der Startseite; null = Standard. */
        public List<Tile> tiles;
        public List<Todo> todos = new ArrayList<>();
        /** Ordner eines Projekts -> Nummer seiner Farbe. */
        public Map<String, Integer> projectHues = new HashMap<>();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Tile {
        public String id = "";
        public int width = 2;
        public int height = 2;
        /** Platz im Raster, ab 0; -1 = noch keiner, dann kommt das Widget an die erste freie Stelle. */
        public int column = -1;
        public int row = -1;

        public Tile() {}

        public Tile(String id, int width, int height) {
            this.id = id;
            this.width = width;
            this.height = height;
        }

        public Tile(String id, int width, int height, int column, int row) {
            this(id, width, height);
            this.column = column;
            this.row = row;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Todo {
        public String text = "";
        public boolean done;

        public Todo() {}

        public Todo(String text) {
            this.text = text;
        }
    }

    /** Der Roboter auf dem Desktop. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Companion {
        public boolean enabled = false;
        /** #rrggbb oder "theme" fuer die Akzentfarbe des Themes. */
        public String color = "#ff5a26";
        public int size = 200;
        /** Monitor -> eigene Groesse; sonst gilt size. */
        public Map<String, Integer> sizes = new HashMap<>();
        public boolean strolls = true;
        public boolean talks = true;
        public boolean headphones = true;
        public boolean hideInFullScreen = true;
        /** Letzter Platz auf dem Desktop; null = noch keiner. */
        public Integer x;
        public Integer y;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Logs {
        /** Bedienschritte in logs/actions.log mitschreiben, nur auf diesem Rechner. */
        public boolean actions = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Window {
        public double width = 1320;
        public double height = 840;
        public boolean maximized = false;
        public boolean openHomeOnStart = true;
        /** Offene Dateien und Terminals beim naechsten Start wieder oeffnen. */
        public boolean restoreTabs = true;
        /** Die Leiste am unteren Rand; false = nur ein schmaler Streifen zum Aufklappen. */
        public boolean bottomBar = true;
        /** Tabs ganz oben in der Titelleiste, mit eigenen Fensterknoepfen (nur Windows). */
        public boolean tabsInTitleBar = true;
    }
}
