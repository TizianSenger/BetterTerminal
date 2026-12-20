package dev.gimbal.ui;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Activity.Entry;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.format.DateTimeFormatter;

/**
 * Leise Anzeige in der Leiste unten, was Gimbal von sich aus tut. Laufendes bleibt mit Text stehen, Fertiges nach ein
 * paar Sekunden nur noch als kleines Symbol. Ein Klick zeigt die letzten Vorgaenge mit Uhrzeit.
 */
final class ActivityView extends Button {
    static final Duration SHOW_DONE = Duration.seconds(5);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");
    private static final PseudoClass IDLE = PseudoClass.getPseudoClass("idle");

    private final Activity activity;
    private final FontIcon spinner = Ui.icon("fth-loader");
    private final RotateTransition spin = new RotateTransition(Duration.seconds(1.2), spinner);
    private final PauseTransition linger = new PauseTransition(SHOW_DONE);

    ActivityView(Activity activity) {
        this.activity = activity;
        getStyleClass().addAll("flat", "horizon-item", "horizon-activity");
        setMnemonicParsing(false);
        setMinWidth(0);
        setFocusTraversable(false);
        setTooltip(Ui.tooltip("What Gimbal did on its own. Click for the recent list."));
        spin.setByAngle(360);
        spin.setCycleCount(Animation.INDEFINITE);
        spin.setInterpolator(Interpolator.LINEAR);
        linger.setOnFinished(e -> idle());
        setOnAction(e -> showRecent());
        activity.latestProperty().addListener((o, a, entry) -> show(entry));
        show(activity.latestProperty().get());
    }

    private void show(Entry e) {
        linger.stop();
        if (e == null) {
            idle();
            return;
        }
        setVisible(true);
        setManaged(true);
        pseudoClassStateChanged(IDLE, false);
        pseudoClassStateChanged(FAILED, e.failed());
        setText(e.text());
        if (e.running()) {
            setGraphic(spinner);
            if (Ui.animations()) spin.play();
        } else {
            spin.stop();
            spinner.setRotate(0);
            setGraphic(Ui.icon(e.failed() ? "fth-alert-triangle" : "fth-check"));
            linger.playFromStart();
        }
    }

    /** Nur noch ein gedaempftes Symbol, damit der Verlauf erreichbar bleibt; ohne Verlauf gar nichts. */
    private void idle() {
        spin.stop();
        boolean any = !activity.recent().isEmpty();
        setVisible(any);
        setManaged(any);
        setText("");
        setGraphic(Ui.icon("fth-activity"));
        pseudoClassStateChanged(IDLE, true);
        pseudoClassStateChanged(FAILED, false);
    }

    /** Fuer Tests: Was steht gerade da? Leer, wenn nur das Symbol oder nichts zu sehen ist. */
    String shownText() {
        return isVisible() ? getText() : "";
    }

    private void showRecent() {
        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("activity-menu");
        for (Entry e : activity.recent()) {
            Label line = new Label(TIME.format(e.started()) + "   " + e.text() + (e.running() ? "" : e.failed() ? "  (failed)" : ""));
            line.getStyleClass().add("activity-line");
            menu.getItems().add(new CustomMenuItem(line, false));
        }
        if (menu.getItems().isEmpty()) return;
        menu.show(this, Side.TOP, 0, 0);
    }
}
