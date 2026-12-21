package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.media.Gpu.Powers;
import dev.gimbal.media.VideoEdit.Boost;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Mehr Bildpunkte und mehr Bilder je Sekunde fuer ein Video. */
final class EnhancePanel {
    private static final Map<Integer, String> SIDES = new LinkedHashMap<>();
    private static final double[] RATES = {0, 30, 60, 120};

    static {
        SIDES.put(0, "Original");
        SIDES.put(1080, "Full HD");
        SIDES.put(1440, "1440p");
        SIDES.put(2160, "4K");
    }

    private final Ffmpeg.Info info;
    private final Supplier<Boost> now;
    private final Consumer<Boost> change;
    private final Map<Integer, Button> sides = new LinkedHashMap<>();
    private final Map<Double, Button> rates = new LinkedHashMap<>();
    private final Label card = Ui.label("Looking at your graphics card …", "muted", "wrap");

    EnhancePanel(Ffmpeg.Info info, Supplier<Boost> now, Consumer<Boost> change) {
        this.info = info;
        this.now = now;
        this.change = change;
    }

    Node node() {
        FlowPane larger = new FlowPane(6, 6);
        SIDES.forEach((side, name) -> {
            Button b = chip(name, () -> change.accept(new Boost(side, now.get().fps())));
            b.setDisable(side > 0 && side <= Math.min(info.width(), info.height()));
            sides.put(side, b);
            larger.getChildren().add(b);
        });
        FlowPane smoother = new FlowPane(6, 6);
        for (double fps : RATES) {
            Button b = chip(fps == 0 ? "Original" : Math.round(fps) + " fps", () -> change.accept(new Boost(now.get().side(), fps)));
            b.setDisable(fps > 0 && fps <= info.fps() + 1);
            rates.put(fps, b);
            smoother.getChildren().add(b);
        }
        Async.run(Gpu::powers, p -> card.setText(describe(p)), t -> card.setText(""));
        return Studio.sheet("Enhance",
                Ui.label("Upscale", "section-title"),
                Ui.label("Now " + info.width() + " × " + info.height() + ". Larger, with smooth and sharp edges.", "muted", "wrap"), larger,
                MediaUi.section("Smooth motion",
                        Ui.label("Now " + Math.round(info.fps()) + " frames per second. Gimbal calculates the frames in between, so that choppy videos and slow motion run smoothly.",
                                "muted", "wrap"), smoother),
                MediaUi.line(), card, Ui.label("Press Preview to see the result.", "muted", "wrap"));
    }

    private static Button chip(String name, Runnable action) {
        Button b = new Button(name);
        b.getStyleClass().add("chip");
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static String describe(Powers p) {
        if (p.smooth() >= 0) return "Your graphics card calculates both, that is quick.";
        return p.enlarge() >= 0 ? "Your graphics card does the upscaling. New frames are calculated on the processor, that takes a while."
                : "No suitable graphics card found. The processor does the work, that takes a while.";
    }

    void follow() {
        Boost b = now.get();
        sides.forEach((side, button) -> mark(button, side == b.side()));
        rates.forEach((fps, button) -> mark(button, Double.compare(fps, b.fps()) == 0));
    }

    private static void mark(Button b, boolean on) {
        b.getStyleClass().remove("active");
        if (on) b.getStyleClass().add("active");
    }
}
