package dev.gimbal.ui;

import java.util.Locale;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.Workspace.Tone;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Kurze Hinweise unten rechts. Klick schliesst sie. */
final class ToastLayer extends VBox {
    private static final int MAX = 4;

    ToastLayer() {
        super(8);
        setAlignment(Pos.BOTTOM_RIGHT);
        setPickOnBounds(false);
        getStyleClass().add("toast-layer");
    }

    void show(String message, Tone tone) {
        String icon = switch (tone) {
            case INFO -> "fth-info";
            case SUCCESS -> "fth-check-circle";
            case WARNING -> "fth-alert-triangle";
            case ERROR -> "fth-alert-octagon";
        };
        Label text = Ui.label(shorten(message), "wrap");
        text.setMaxWidth(380);
        HBox toast = new HBox(10, Ui.icon(icon), text);
        toast.setAlignment(Pos.CENTER_LEFT);
        toast.setMaxWidth(USE_PREF_SIZE);
        toast.getStyleClass().addAll("toast", "toast-" + tone.name().toLowerCase(Locale.ROOT));
        getChildren().add(toast);
        if (getChildren().size() > MAX) getChildren().remove(0);
        Ui.reveal(toast, 18, 0);
        toast.setOnMouseClicked(e -> getChildren().remove(toast));
        PauseTransition wait = new PauseTransition(Duration.seconds(tone == Tone.ERROR ? 9 : 4));
        wait.setOnFinished(e -> Ui.animate(toast.opacityProperty(), 0, 250, () -> getChildren().remove(toast)));
        wait.play();
    }

    private static String shorten(String s) {
        if (s == null || s.isBlank()) return "Unknown error";
        return Texts.shorten(s, 500);
    }
}
