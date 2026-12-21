package dev.gimbal.media;

import dev.gimbal.media.VideoEdit.Output;
import dev.gimbal.media.VideoEdit.Preset;
import dev.gimbal.ui.Ui;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.function.Consumer;

/** Voreinstellungen statt Codec-Fragen; wer es genau wissen will, kopiert den FFmpeg-Befehl. */
final class ExportPanel {
    private final VideoEdit edit;
    private final Path file;
    private final ComboBox<Preset> preset = new ComboBox<>();
    private final Slider megabytes = new Slider(1, 100, 10);
    private final Slider width = new Slider(160, 1280, 640);
    private final CheckBox exact = new CheckBox("Exact cut");
    private final Label note = Ui.label("", "muted", "wrap");

    ExportPanel(VideoEdit edit, Path file) {
        this.edit = edit;
        this.file = file;
        for (Preset p : Preset.values()) if (!p.soundOnly() || edit.info.sound()) preset.getItems().add(p);
        preset.setValue(Preset.ORIGINAL);
        preset.setAccessibleText("Preset");
        preset.setMaxWidth(Double.MAX_VALUE);
        exact.setTooltip(Ui.tooltip("Slower, but accurate to the frame"));
        preset.valueProperty().addListener((o, a, b) -> refresh());
        exact.selectedProperty().addListener((o, a, b) -> refresh());
    }

    Output output() {
        return new Output(preset.getValue(), megabytes.getValue(), (int) Math.round(width.getValue() / 2) * 2, exact.isSelected());
    }

    Node node(Consumer<Output> export) {
        VBox size = MediaUi.slider("At most", megabytes, 10, v -> Math.round(v) + " MB");
        VBox wide = MediaUi.slider("Width", width, 640, v -> Math.round(v) + " px");
        only(size, preset.valueProperty().isEqualTo(Preset.SMALL));
        only(wide, preset.valueProperty().isEqualTo(Preset.GIF));
        only(exact, preset.valueProperty().isEqualTo(Preset.ORIGINAL));
        return MediaUi.panel("Export", preset, size, wide, exact, note,
                Ui.button("Choose name …", "fth-save", () -> export.accept(output()), "primary"),
                Ui.button("Copy command", "fth-copy", () -> Ui.copy(command()), "flat"));
    }

    private static void only(Node node, BooleanBinding when) {
        node.visibleProperty().bind(when);
        node.managedProperty().bind(when);
    }

    String command() {
        Output out = output();
        return VideoEdit.command(VideoEdit.export(edit.info, edit.now(), out, file, ImageFiles.copyName(file, out.preset().extension)));
    }

    void refresh() {
        note.setText(preset.getValue() != Preset.ORIGINAL ? "" : VideoEdit.fast(edit.now(), output())
                ? "Quick and without loss. The cut can be off by about a second."
                : "The video is encoded again, that takes a moment.");
    }
}
