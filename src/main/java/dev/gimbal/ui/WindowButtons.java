package dev.gimbal.ui;

import dev.gimbal.theme.NativeFrame;
import javafx.css.PseudoClass;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

/**
 * Minimieren, Maximieren und Schliessen, wenn die Tabs in der Titelleiste stehen. Ueber dem Maximieren-Knopf
 * zeigt Windows 11 die Snap-Layouts; deshalb meldet {@link NativeFrame} dort Maus und Klick, nicht JavaFX.
 */
final class WindowButtons extends HBox implements NativeFrame.MaximizeButton {
    private static final PseudoClass HOVER = PseudoClass.getPseudoClass("native-hover");
    private static final PseudoClass PRESSED = PseudoClass.getPseudoClass("native-pressed");

    private final Stage stage;
    final Button minimize;
    final Button maximize;
    final Button close;

    /** @param close wie das Kreuz von Windows, damit Ungespeichertes erst nachfragt */
    WindowButtons(Stage stage, Runnable close) {
        this.stage = stage;
        minimize = Ui.iconButton("fth-minus", "Minimize", () -> stage.setIconified(true));
        maximize = Ui.iconButton("fth-square", "Maximize", this::click);
        this.close = Ui.iconButton("fth-x", "Close", close);
        this.close.getStyleClass().add("window-close");
        for (Button b : new Button[]{minimize, maximize, this.close}) b.getStyleClass().add("window-button");
        getStyleClass().add("window-buttons");
        getChildren().addAll(minimize, maximize, this.close);
        setMinWidth(USE_PREF_SIZE);
        stage.maximizedProperty().addListener((o, a, max) -> showMaximized(max));
        showMaximized(stage.isMaximized());
    }

    private void showMaximized(boolean max) {
        maximize.setGraphic(Ui.icon(max ? "fth-copy" : "fth-square"));
        maximize.getTooltip().setText(max ? "Restore" : "Maximize");
        maximize.setAccessibleText(maximize.getTooltip().getText());
    }

    @Override
    public void hover(boolean on) {
        maximize.pseudoClassStateChanged(HOVER, on);
    }

    @Override
    public void pressed(boolean on) {
        maximize.pseudoClassStateChanged(PRESSED, on);
    }

    @Override
    public void click() {
        stage.setMaximized(!stage.isMaximized());
    }
}
