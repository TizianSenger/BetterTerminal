package dev.gimbal.ui;

/** Ein Eintrag der Schnellauswahl. */
public record PaletteItem(String title, String subtitle, String icon, String shortcut, Runnable action) {
}
