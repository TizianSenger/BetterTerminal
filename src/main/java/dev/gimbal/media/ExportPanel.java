package dev.gimbal.media;

import dev.gimbal.media.VideoPlan.Output;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.function.Consumer;

/** Format, Aufloesung und Groesse statt Codec-Fragen; wer es genau wissen will, kopiert den FFmpeg-Befehl. */
final class ExportPanel {
    private final VideoEdit edit;
    private final Path file;
    private final ComboBox<MediaFormat> format = new ComboBox<>();
    private final ComboBox<Resolution> resolution = new ComboBox<>();
    private final CheckBox limited = new CheckBox("Limit the file size");
    private final Slider megabytes = new Slider(1, 100, 10);
    private final Slider width = new Slider(160, 1280, 640);
    private final CheckBox exact = new CheckBox("Exact cut");
    private final Label note = Ui.label("", "muted", "wrap");
    private final Button copy = Ui.button("Copy command", "fth-copy", () -> Ui.copy(plan().command()), "flat");

    /** Eine Aufloesung zur Auswahl. @param side kuerzere Seite in Bildpunkten, 0 = wie das Original */
    record Resolution(String name, int side) {
        static final Resolution ORIGINAL = new Resolution("Original size", 0);

        static ComboBox<Resolution> fill(ComboBox<Resolution> box) {
            box.getItems().setAll(ORIGINAL, new Resolution("At most 1080p", 1080), new Resolution("At most 720p", 720), new Resolution("At most 480p", 480));
            box.setValue(ORIGINAL);
            box.setAccessibleText("Resolution");
            box.setMaxWidth(Double.MAX_VALUE);
            return box;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    ExportPanel(VideoEdit edit, Path file) {
        this.edit = edit;
        this.file = file;
        for (MediaFormat f : MediaFormat.values()) if (!f.soundOnly() || edit.info.sound()) format.getItems().add(f);
        format.setValue(MediaFormat.MP4);
        format.setAccessibleText("Format");
        format.setMaxWidth(Double.MAX_VALUE);
        Resolution.fill(resolution);
        limited.setTooltip(Ui.tooltip("For chat and email, where large files don't get through"));
        exact.setTooltip(Ui.tooltip("Slower, but accurate to the frame"));
        format.valueProperty().addListener((o, a, b) -> refresh());
        resolution.valueProperty().addListener((o, a, b) -> refresh());
        limited.selectedProperty().addListener((o, a, b) -> refresh());
        exact.selectedProperty().addListener((o, a, b) -> refresh());
    }

    Output output() {
        MediaFormat f = format.getValue();
        int side = f == MediaFormat.GIF ? (int) Math.round(width.getValue()) : f.video() ? resolution.getValue().side() : 0;
        return new Output(f, f.video() && limited.isSelected() ? megabytes.getValue() : 0, side, exact.isSelected());
    }

    private final VBox sizeRow = MediaUi.slider("At most", megabytes, 10, v -> Math.round(v) + " MB");
    private final VBox widthRow = MediaUi.slider("Width", width, 640, v -> Math.round(v) + " px");

    Node node(Consumer<Output> export) {
        for (Node n : new Node[]{resolution, limited, sizeRow, widthRow, exact}) n.managedProperty().bind(n.visibleProperty());
        refresh();
        return MediaUi.panel("Export", format, resolution, limited, sizeRow, widthRow, exact, note,
                Ui.button("Choose name …", "fth-save", () -> export.accept(output()), "primary"), copy);
    }

    private VideoPlan plan() {
        Output out = output();
        return VideoPlan.export(edit.info, edit.now(), out, file, ImageFiles.copyName(file, out.format().extension));
    }

    void refresh() {
        MediaFormat f = format.getValue();
        resolution.setVisible(f.video());
        limited.setVisible(f.video());
        sizeRow.setVisible(f.video() && limited.isSelected());
        widthRow.setVisible(f == MediaFormat.GIF);
        exact.setVisible(f.video());
        // Farbtabelle und Titel sind eigene Dateien, die es nur waehrend des Exports gibt
        copy.setDisable(!plan().files().isEmpty());
        note.setText(!f.video() ? "" : VideoPlan.fast(edit.info, edit.now(), output())
                ? "Quick and without loss. The cut can be off by about a second."
                : "The video is encoded again, that takes a moment.");
    }
}
