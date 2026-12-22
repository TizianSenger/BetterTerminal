package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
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
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/** Bausteine, die Bild- und Videobearbeitung teilen. */
final class MediaUi {
        /** Merkt an einem Regler, dass seine Schiene eigene Farben hat. */
    private static final String TRACK = "gimbal.track";

    private MediaUi() {}

    /**
     * Ein Mausklick irgendwo im Editor holt den Tastaturfokus dorthin, damit Ctrl+Z und die anderen Kuerzel gelten,
     * auch wenn er vorher etwa im Explorer stand. Regler, Felder und Listen behalten ihren Klick fuer sich.
     */
    static void keepFocus(Region editor, Runnable focus) {
        editor.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            for (Node n = e.getTarget() instanceof Node t ? t : null; n != null && n != editor; n = n.getParent()) {
                if (n instanceof javafx.scene.control.Slider || n instanceof javafx.scene.control.TextInputControl
                        || n instanceof javafx.scene.control.ComboBoxBase<?> || n instanceof javafx.scene.control.Spinner<?>
                        || n instanceof javafx.scene.control.ListView<?> || n instanceof javafx.scene.control.ScrollBar) return;
            }
            if (editor.getScene() != null && !inside(editor.getScene().getFocusOwner(), editor)) focus.run();
        });
    }

    private static boolean inside(Node node, Node parent) {
        for (Node n = node; n != null; n = n.getParent()) if (n == parent) return true;
        return false;
    }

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

    /** Meldet den Wert erst, wenn der Regler losgelassen ist: Einmal ziehen ist einmal rueckgaengig. */
    static void onSettled(Slider s, DoubleConsumer settled) {
        // Wer die Pfeiltaste haelt, will auch nur einen Schritt; gerechnet wird, wenn er kurz innehaelt
        PauseTransition typed = new PauseTransition(Duration.millis(350));
        typed.setOnFinished(e -> settled.accept(s.getValue()));
        boolean[] keys = {false};
        s.addEventFilter(KeyEvent.KEY_PRESSED, e -> keys[0] = true);
        s.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> keys[0] = false);
        s.focusedProperty().addListener((o, a, focused) -> keys[0] = false);
        s.valueProperty().addListener((o, a, v) -> {
            if (keys[0]) typed.playFromStart();
            else if (!s.isValueChanging()) settled.accept(v.doubleValue());
        });
        s.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) settled.accept(s.getValue());
        });
    }

    /** Knopf, der zeigt, solange er gedrueckt ist, das Original. */
    static Button compare(Consumer<Boolean> original) {
        Button b = button("Compare", "fth-eye", "Hold to see the original", null);
        b.setOnMousePressed(e -> original.accept(true));
        b.setOnMouseReleased(e -> original.accept(false));
        return b;
    }

    /** Beschrifteter Regler mit Wert; Doppelklick auf den Namen stellt ihn zurueck. */
    static VBox slider(String name, Slider slider, double normal, DoubleFunction<String> format) {
        double range = slider.getMax() - slider.getMin();
        // Was von -1 bis 1 geht, steht als -100 bis 100 da; Prozente, Megabyte und Bildpunkte gehen ganzzahlig
        Ui.steps(slider, range <= 5 ? 0.01 : 1, normal);
        Label value = Ui.label(format.apply(slider.getValue()), "slider-value");
        slider.valueProperty().addListener((o, a, v) -> value.setText(format.apply(v.doubleValue())));
        slider.setAccessibleText(name);
        slider.getStyleClass().add("media-slider");
        if (!slider.getProperties().containsKey(TRACK)) {
            fill(slider, normal);
            slider.valueProperty().addListener((o, a, v) -> fill(slider, normal));
        }
        Label title = Ui.label(name, "row-label");
        title.setTooltip(Ui.tooltip("Double-click to reset"));
        title.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) slider.setValue(normal);
        });
        HBox head = new HBox(title, Ui.spacer(), value);
        head.setAlignment(Pos.CENTER_LEFT);
        return new VBox(4, head, slider);
    }

    /** Faerbt die Schiene fest ein, statt sie bis zum Knopf zu fuellen: So sieht man, wohin der Regler fuehrt. */
    static void track(Slider s, String... colors) {
        s.getProperties().put(TRACK, true);
        s.setStyle("-gimbal-track: linear-gradient(to right, " + String.join(", ", colors) + ");");
    }

    /** Gefuellt von der Ruhelage bis zum Knopf; so sieht man auf einen Blick, was verstellt ist. */
    private static void fill(Slider s, double normal) {
        double range = s.getMax() - s.getMin();
        double a = (Math.min(normal, s.getValue()) - s.getMin()) / range * 100;
        double b = (Math.max(normal, s.getValue()) - s.getMin()) / range * 100;
        s.setStyle(String.format(Locale.ROOT, "-gimbal-track: linear-gradient(to right, -gimbal-border %1$.1f%%, -gimbal-accent %1$.1f%%, -gimbal-accent %2$.1f%%, -gimbal-border %2$.1f%%);", a, b));
    }

    /** Eine feine Linie zwischen zwei Gruppen. */
    static Node line() {
        Region r = new Region();
        r.getStyleClass().add("media-line");
        return r;
    }

    /** Schmales Feld rechts neben Bild oder Video. */
    static ScrollPane panel(String title, Node... content) {
        VBox box = new VBox(16, Ui.label(title, "studio-title"));
        box.getChildren().addAll(content);
        box.getStyleClass().add("media-panel");
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("media-panel-scroll");
        return scroll;
    }

    /** Ein Abschnitt auf einer Seite: Linie, Ueberschrift, Inhalt. */
    static VBox section(String title, Node... rows) {
        VBox box = new VBox(14, line(), Ui.label(title, "section-title"));
        box.getChildren().addAll(rows);
        return box;
    }

    static String size(long bytes) {
        if (bytes < 1000) return bytes + " bytes";
        if (bytes < 1_000_000) return Math.round(bytes / 1000.0) + " KB";
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1e6);
    }
}
