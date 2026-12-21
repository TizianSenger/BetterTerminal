package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.Locale;
import java.util.function.DoubleFunction;

/** Bausteine, die Bild- und Videobearbeitung teilen. */
final class MediaUi {
    private static final double PANEL_WIDTH = 240;

    private MediaUi() {}

    static ToggleButton tool(ToggleGroup group, String icon, String tooltip, Runnable selected) {
        ToggleButton b = new ToggleButton();
        b.setGraphic(Ui.icon(icon));
        b.getStyleClass().addAll("icon-button", "media-tool");
        b.setAccessibleText(tooltip);
        b.setTooltip(Ui.tooltip(tooltip));
        b.setFocusTraversable(false); // Enter und Leertaste gehoeren der Bearbeitung, nicht dem letzten Knopf
        b.setToggleGroup(group);
        b.setOnAction(e -> selected.run());
        return b;
    }

    /** Flacher Knopf fuer die Leiste unten. Nimmt nie den Fokus, damit die Tasten der Bearbeitung gehoeren. */
    static Button button(String text, String icon, String tooltip, Runnable action) {
        Button b = Ui.button(text, icon, action, "flat");
        b.setTooltip(Ui.tooltip(tooltip));
        b.setFocusTraversable(false);
        return b;
    }

    static Node separator() {
        Separator s = new Separator(Orientation.VERTICAL);
        s.getStyleClass().add("media-separator");
        return s;
    }

    /** Beschrifteter Regler mit Wert; Doppelklick auf den Namen stellt ihn zurueck. */
    static VBox slider(String name, Slider slider, double normal, DoubleFunction<String> format) {
        Label value = Ui.label(format.apply(slider.getValue()), "slider-value");
        slider.valueProperty().addListener((o, a, v) -> value.setText(format.apply(v.doubleValue())));
        slider.setAccessibleText(name);
        Label title = Ui.label(name, "row-label");
        title.setTooltip(Ui.tooltip("Double-click to reset"));
        title.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) slider.setValue(normal);
        });
        HBox head = new HBox(title, Ui.spacer(), value);
        head.setAlignment(Pos.CENTER_LEFT);
        return new VBox(2, head, slider);
    }

    /** Schmales Feld rechts neben Bild oder Video. */
    static ScrollPane panel(String title, Node... content) {
        VBox box = new VBox(12, Ui.label(title, "section-title"));
        box.getChildren().addAll(content);
        box.getStyleClass().add("media-panel");
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setPrefWidth(PANEL_WIDTH);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("media-panel-scroll");
        return scroll;
    }

    static String size(long bytes) {
        if (bytes < 1000) return bytes + " bytes";
        if (bytes < 1_000_000) return Math.round(bytes / 1000.0) + " KB";
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1e6);
    }
}
