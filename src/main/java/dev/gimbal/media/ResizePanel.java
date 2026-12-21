package dev.gimbal.media;

import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.ui.Ui;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;

import java.util.function.Consumer;

/** Neue Groesse in Pixeln; ohne Haken bei "Keep proportions" auch verzerrt. */
final class ResizePanel {
    /** Groesser wird keine Seite, sonst reicht der Speicher nicht. */
    static final int MAX = 16_000;
    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private final TextField width = field("Width");
    private final TextField height = field("Height");
    private final CheckBox keep = new CheckBox("Keep proportions");
    private final Consumer<Step> add;
    private int imageWidth = 1;
    private int imageHeight = 1;
    private boolean linking;

    ResizePanel(Consumer<Step> add) {
        this.add = add;
        keep.setSelected(true);
        width.textProperty().addListener((o, a, v) -> link(v, height, (double) imageHeight / imageWidth));
        height.textProperty().addListener((o, a, v) -> link(v, width, (double) imageWidth / imageHeight));
        width.setOnAction(e -> apply());
        height.setOnAction(e -> apply());
    }

    private static TextField field(String name) {
        TextField f = new TextField();
        f.setAccessibleText(name);
        f.setPrefColumnCount(5);
        return f;
    }

    Node node() {
        HBox size = new HBox(6, width, Ui.label("×", "muted"), height, Ui.label("px", "muted"));
        size.setAlignment(Pos.CENTER_LEFT);
        FlowPane quick = new FlowPane(6, 6, scale("25 %", 0.25), scale("50 %", 0.5), scale("200 %", 2),
                Ui.button("Max. 1920 wide", null, () -> {
                    if (imageWidth > 1920) apply(1920, (int) Math.round(imageHeight * 1920.0 / imageWidth));
                }));
        return MediaUi.section("Exact size", size, keep, Ui.button("Apply", "fth-check", this::apply, "primary"), quick);
    }

    private Node scale(String name, double factor) {
        return Ui.button(name, null, () -> apply((int) Math.max(1, Math.round(imageWidth * factor)), (int) Math.max(1, Math.round(imageHeight * factor))));
    }

    /** Zeigt die Groesse des Bildes, sobald sie sich geaendert hat. */
    void follow(int w, int h) {
        if (w == imageWidth && h == imageHeight) return;
        imageWidth = w;
        imageHeight = h;
        linking = true;
        width.setText(String.valueOf(w));
        height.setText(String.valueOf(h));
        linking = false;
    }

    private void link(String typed, TextField other, double factor) {
        int v = parse(typed);
        if (linking || !keep.isSelected() || v < 1) return;
        linking = true;
        other.setText(String.valueOf(Math.max(1, Math.round(v * factor))));
        linking = false;
    }

    /** 0 = keine brauchbare Zahl. */
    static int parse(String text) {
        String t = text.strip();
        return t.matches("\\d{1,6}") ? Integer.parseInt(t) : 0;
    }

    private void apply() {
        apply(parse(width.getText()), parse(height.getText()));
    }

    private void apply(int w, int h) {
        boolean ok = w >= 1 && h >= 1 && w <= MAX && h <= MAX;
        width.pseudoClassStateChanged(ERROR, !ok);
        height.pseudoClassStateChanged(ERROR, !ok);
        if (!ok || w == imageWidth && h == imageHeight) return;
        add.accept(Step.reshape(img -> ImageOps.resize(img, w, h)));
    }
}
