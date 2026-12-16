package dev.nox.ext;

import javafx.scene.Node;

import java.util.function.Function;

/** Ein Baustein der Startseite. Wird bei jedem Oeffnen der Startseite neu erzeugt. */
public record HomeWidget(String id, Function<AppContext, Node> create) {
}
