package dev.nox.ui;

/** Ein Eintrag der Schnellauswahl. */
record PaletteItem(String title, String subtitle, String icon, String shortcut, Runnable action) {
}
