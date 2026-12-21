package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Liegt ueber dem Bild, waehrend die KI rechnet: was sie tut, wie weit sie ist und ein Knopf zum Abbrechen. */
final class BusyPane extends StackPane {
    private final Label what = Ui.label("", "section-title");
    private final Label rest = Ui.label("", "muted");
    private final ProgressBar bar = new ProgressBar();
    private long started;

    BusyPane(Runnable cancel) {
        getStyleClass().add("busy-pane");
        bar.setPrefWidth(280);
        VBox box = new VBox(12, what, bar, rest, Ui.button("Cancel", null, cancel));
        box.getStyleClass().add("busy-box");
        box.setAlignment(Pos.CENTER);
        box.setMaxSize(VBox.USE_PREF_SIZE, VBox.USE_PREF_SIZE);
        getChildren().add(box);
        setVisible(false);
    }

    void begin(String text) {
        what.setText(text);
        rest.setText("Runs on this computer, nothing is uploaded.");
        bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        started = System.nanoTime();
        setVisible(true);
        Ui.reveal(this, 0, 0);
    }

    /** @param part Anteil, der fertig ist, von 0 bis 1 */
    void progress(double part) {
        bar.setProgress(part);
        double seconds = (System.nanoTime() - started) / 1e9;
        // Am Anfang laesst sich noch nichts schaetzen
        if (part < 0.08 || seconds < 3) return;
        long left = Math.round(seconds / part * (1 - part));
        rest.setText(left < 2 ? "Almost done" : left < 90 ? "About " + left + " seconds left" : "About " + Math.round(left / 60.0) + " minutes left");
    }

    void end() {
        setVisible(false);
    }
}
