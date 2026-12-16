package dev.gimbal.core;

/**
 * Eine Aktion der App. Erscheint automatisch in der Befehlspalette und in den Tastenkuerzel-Einstellungen.
 *
 * @param id              stabil, z. B. {@code "tab.new"}
 * @param icon            Feather-Icon-Code, z. B. {@code "fth-plus"}
 * @param defaultShortcut JavaFX-Schreibweise ("Ctrl+Shift+T") oder leer
 */
public record AppCommand(String id, String title, String icon, String defaultShortcut, Runnable action) {
}
