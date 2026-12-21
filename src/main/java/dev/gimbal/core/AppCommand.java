package dev.gimbal.core;

/**
 * Eine Aktion der App. Erscheint automatisch in der Befehlspalette und in den Tastenkuerzel-Einstellungen.
 *
 * @param id              stabil, z. B. {@code "tab.new"}
 * @param icon            Feather-Icon-Code, z. B. {@code "fth-plus"}
 * @param defaultShortcut JavaFX-Schreibweise ("Ctrl+Shift+T") oder leer
 * @param scope           wo das Kuerzel greift; im Editor gehen Editor-Kuerzel den allgemeinen vor
 */
public record AppCommand(String id, String title, String icon, String defaultShortcut, Scope scope, Runnable action) {
    public enum Scope {
        GLOBAL("Everywhere"), EDITOR("In the editor"), TERMINAL("In the terminal"), MEDIA("While editing media");

        private final String title;

        Scope(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    /** Ein Befehl, dessen Kuerzel ueberall greift. */
    public AppCommand(String id, String title, String icon, String defaultShortcut, Runnable action) {
        this(id, title, icon, defaultShortcut, Scope.GLOBAL, action);
    }
}
