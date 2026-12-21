package dev.gimbal.ui;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.value.WritableValue;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/** Kleine Bausteine fuer die Oberflaeche. */
public final class Ui {
    private static boolean animations = true;

    private Ui() {}

    public static void setAnimations(boolean on) {
        animations = on;
    }

    public static boolean animations() {
        return animations;
    }

    public static FontIcon icon(String code, String... styleClasses) {
        FontIcon i = new FontIcon(code);
        i.getStyleClass().addAll(styleClasses);
        return i;
    }

    public static Label label(String text, String... styleClasses) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styleClasses);
        return l;
    }

    public static Button iconButton(String icon, String tooltip, Runnable action) {
        Button b = new Button();
        b.setGraphic(icon(icon));
        b.getStyleClass().add("icon-button");
        b.setFocusTraversable(false);
        b.setAccessibleText(tooltip);
        b.setTooltip(tooltip(tooltip));
        b.setOnAction(e -> action.run());
        return b;
    }

    public static Button button(String text, String icon, Runnable action, String... styleClasses) {
        Button b = new Button(text);
        if (icon != null) b.setGraphic(icon(icon));
        b.getStyleClass().addAll(styleClasses);
        if (action != null) b.setOnAction(e -> action.run());
        return b;
    }

    public static MenuItem menuItem(String text, String icon, Runnable action) {
        MenuItem i = new MenuItem(text, icon == null ? null : icon(icon));
        i.setMnemonicParsing(false); // Unterstriche in Dateinamen sind keine Kuerzel
        i.setOnAction(e -> action.run());
        return i;
    }

    /**
     * Macht einen Regler bequem: Pfeiltasten gehen einen Schritt, mit Umschalt zehn, Doppelklick stellt ihn zurueck.
     *
     * @param normal der Wert, auf den der Doppelklick zurueckstellt
     */
    public static void steps(Slider slider, double step, double normal) {
        slider.setBlockIncrement(step); // ab Werk 10, bei Werten von 0 bis 1 also gleich alles
        slider.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (!e.isShiftDown() || e.getCode() != KeyCode.LEFT && e.getCode() != KeyCode.RIGHT) return;
            slider.adjustValue(slider.getValue() + (e.getCode() == KeyCode.LEFT ? -10 : 10) * step);
            e.consume();
        });
        slider.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) slider.setValue(normal);
        });
    }

    /** Text in die Zwischenablage legen. */
    public static void copy(String text) {
        ClipboardContent c = new ClipboardContent();
        c.putString(text);
        Clipboard.getSystemClipboard().setContent(c);
    }

    /** Bei Umschaltern: Ein Klick auf den aktiven darf nichts abwaehlen. */
    public static void keepOneSelected(ToggleGroup group) {
        group.selectedToggleProperty().addListener((o, before, now) -> {
            if (now == null && before != null) before.setSelected(true);
        });
    }

    /** Waehlt in einer Liste den Eintrag i; ueber das Ende hinaus geht es am Anfang weiter. */
    public static void selectWrapped(ListView<?> list, int i) {
        if (list.getItems().isEmpty()) return;
        int n = Math.floorMod(i, list.getItems().size());
        list.getSelectionModel().select(n);
        list.scrollTo(Math.max(0, n - 4));
    }

    public static Tooltip tooltip(String text) {
        Tooltip t = new Tooltip(text);
        t.setShowDelay(Duration.millis(400));
        return t;
    }

    /** Meldet etwas an, solange das Element in einem Fenster steht. @param start liefert, was zum Abmelden noetig ist */
    public static void whileShown(Node node, java.util.function.Supplier<Runnable> start) {
        Runnable[] stop = {null};
        node.sceneProperty().addListener((o, a, scene) -> {
            if (stop[0] != null) stop[0].run();
            stop[0] = scene == null ? null : start.get();
        });
    }

    public static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    /** Weich einblenden und dabei leicht hochgleiten. */
    public static void reveal(Node n, double fromY, double delayMs) {
        if (!animations) return;
        n.setOpacity(0);
        n.setTranslateY(fromY);
        FadeTransition fade = new FadeTransition(Duration.millis(260), n);
        fade.setToValue(1);
        TranslateTransition move = new TranslateTransition(Duration.millis(320), n);
        move.setToY(0);
        move.setInterpolator(Interpolator.SPLINE(0.16, 1, 0.3, 1));
        ParallelTransition both = new ParallelTransition(fade, move);
        both.setDelay(Duration.millis(delayMs));
        both.play();
    }

    /** Wert animieren; ohne Animationen sofort setzen. @return haelt die Animation an */
    public static <T> Runnable animate(WritableValue<T> target, T to, double millis, Runnable onDone) {
        if (!animations) {
            target.setValue(to);
            if (onDone != null) onDone.run();
            return () -> { };
        }
        Timeline t = new Timeline(new KeyFrame(Duration.millis(millis),
                new KeyValue(target, to, Interpolator.SPLINE(0.16, 1, 0.3, 1))));
        if (onDone != null) t.setOnFinished(e -> onDone.run());
        t.play();
        return t::stop;
    }
}
