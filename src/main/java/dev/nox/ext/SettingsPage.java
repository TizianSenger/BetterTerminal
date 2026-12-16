package dev.nox.ext;

import javafx.scene.Node;

import java.util.function.Function;

/** Eine Seite in den Einstellungen. */
public record SettingsPage(String id, String title, String icon, Function<AppContext, Node> create) {
}
