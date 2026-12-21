package dev.gimbal.media;

import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.media.ImageOps.Adjust;
import dev.gimbal.media.ImageOps.Look;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Slider;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Helligkeit, Farben und Schaerfe. Alle Regler zusammen sind ein Schritt, egal wie oft man an ihnen zieht. */
final class AdjustPanel {
    private final ImageEdit edit;
    private final Runnable changed;
    private final Slider brightness = slider(-1, 1);
    private final Slider contrast = slider(-1, 1);
    private final Slider saturation = slider(-1, 1);
    private final Slider exposure = slider(-2, 2);
    private final Slider temperature = slider(-1, 1);
    private final Slider sharpness = slider(0, 2);
    private final List<Slider> all = List.of(brightness, contrast, saturation, exposure, temperature, sharpness);
    /** Der Schritt, den die Regler gerade aendern; null = beim naechsten Ziehen entsteht einer. */
    private Step live;
    private boolean resetting;

    AdjustPanel(ImageEdit edit, Runnable changed) {
        this.edit = edit;
        this.changed = changed;
        for (Slider s : all) s.valueProperty().addListener((o, a, b) -> moved());
    }

    private static Slider slider(double min, double max) {
        return new Slider(min, max, 0);
    }

    Node node(Consumer<Step> add) {
        FlowPane looks = new FlowPane(6, 6,
                Ui.button("Black & white", null, () -> add.accept(look(Look.GRAYSCALE))),
                Ui.button("Sepia", null, () -> add.accept(look(Look.SEPIA))),
                Ui.button("Invert", null, () -> add.accept(look(Look.INVERT))));
        return MediaUi.panel("Adjust",
                percent("Brightness", brightness), percent("Contrast", contrast), percent("Saturation", saturation),
                MediaUi.slider("Exposure", exposure, 0, v -> String.format(Locale.ROOT, "%+.1f", v)),
                percent("Temperature", temperature), percent("Sharpen", sharpness),
                Ui.button("Reset", "fth-rotate-ccw", () -> all.forEach(s -> s.setValue(0)), "flat"),
                new VBox(8, Ui.label("Look", "row-label"), looks));
    }

    private static Node percent(String name, Slider slider) {
        return MediaUi.slider(name, slider, 0, v -> Math.round(v * 100) + " %");
    }

    private static Step look(Look look) {
        return Step.paint(img -> ImageOps.look(img, look));
    }

    private void moved() {
        if (resetting) return;
        Adjust a = new Adjust(brightness.getValue(), contrast.getValue(), saturation.getValue(), exposure.getValue(), temperature.getValue());
        double sharp = sharpness.getValue();
        Step now = Step.paint(img -> {
            BufferedImage out = a.none() ? img : ImageOps.adjust(img, a);
            return sharp > 0 ? ImageOps.sharpen(out, sharp) : out;
        });
        if (live == null) edit.add(now);
        else edit.amend(live, now);
        live = now;
        changed.run();
    }

    /** Nach Rueckgaengig oder einem anderen Werkzeug gehoeren die Regler nicht mehr zum letzten Schritt: zurueck auf 0. */
    void follow() {
        List<Step> steps = edit.steps();
        if (live == null || !steps.isEmpty() && steps.get(steps.size() - 1) == live) return;
        live = null;
        resetting = true;
        all.forEach(s -> s.setValue(0));
        resetting = false;
    }
}
