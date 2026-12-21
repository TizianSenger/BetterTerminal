package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.media.ImageFiles.Format;
import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.util.Duration;

import java.util.function.BiConsumer;

/** Speichern als: Format, bei JPEG die Qualitaet, und vorher schon die Groesse der Datei. */
final class SavePanel {
    private final ImageEdit edit;
    private final ComboBox<Format> format = new ComboBox<>();
    private final Slider quality = new Slider(10, 100, ImageFiles.QUALITY * 100);
    private final Label expected = Ui.label("", "muted", "wrap");
    /** Beim Ziehen am Regler nicht jeden Zwischenwert ausrechnen. */
    private final PauseTransition soon = new PauseTransition(Duration.millis(200));
    private long asked;

    SavePanel(ImageEdit edit, Format start) {
        this.edit = edit;
        format.getItems().setAll(Format.available());
        format.setValue(start);
        format.setAccessibleText("Format");
        soon.setOnFinished(e -> measure());
        quality.valueProperty().addListener((o, a, b) -> soon.playFromStart());
        format.valueProperty().addListener((o, a, b) -> measure());
    }

    Node node(BiConsumer<Format, Double> save) {
        Node qualityRow = MediaUi.slider("Quality", quality, ImageFiles.QUALITY * 100, v -> Math.round(v) + " %");
        qualityRow.managedProperty().bind(qualityRow.visibleProperty());
        qualityRow.visibleProperty().bind(format.valueProperty().map(Format::lossy));
        return MediaUi.panel("Save as", format, qualityRow, expected,
                Ui.button("Choose name …", "fth-save", () -> save.accept(format.getValue(), quality.getValue() / 100), "primary"));
    }

    /** Rechnet im Hintergrund aus, wie gross die Datei wird. */
    void measure() {
        long run = ++asked;
        Format f = format.getValue();
        double q = quality.getValue() / 100;
        if (f == Format.PNG_SET) {
            expected.setText("One file per size, for app icons. The image is centered on a square.");
            return;
        }
        Async.run(() -> ImageFiles.encode(edit.render(), f, q).length, bytes -> {
            if (run == asked) expected.setText("About " + MediaUi.size(bytes) + note(f));
        }, t -> {
            if (run == asked) expected.setText("");
        });
    }

    private static String note(Format f) {
        return switch (f) {
            case ICO -> ", with all sizes from 16 to 256 px";
            case PNG, TIFF -> ", without any loss";
            case GIF -> ", with at most 256 colors";
            default -> "";
        };
    }
}
