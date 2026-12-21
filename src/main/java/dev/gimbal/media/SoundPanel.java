package dev.gimbal.media;

import dev.gimbal.media.SoundEffects.Knob;
import dev.gimbal.media.SoundEffects.Preset;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Slider;
import javafx.scene.layout.FlowPane;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Regler fuer den Klang, fuer Aufnahmen und Videos dieselben. Gemeldet wird erst beim Loslassen: Rechnen dauert hier. */
final class SoundPanel {
    private final Supplier<SoundEffects> now;
    private final Consumer<SoundEffects> change;
    private final Map<Knob, Slider> sliders = new EnumMap<>(Knob.class);
    private final Map<Preset, Button> presets = new LinkedHashMap<>();
    private boolean showing;

    /** @param now der jetzige Stand. @param change der Nutzer will diesen neuen */
    SoundPanel(Supplier<SoundEffects> now, Consumer<SoundEffects> change) {
        this.now = now;
        this.change = change;
        for (Knob k : Knob.values()) {
            Slider s = new Slider(k.min, 1, 0);
            sliders.put(k, s);
            MediaUi.onSettled(s, v -> {
                if (!showing) change.accept(now.get().with(k, Math.abs(v) < 0.005 ? 0 : v));
            });
        }
        for (Preset p : SoundEffects.PRESETS) {
            Button b = new Button(p.name());
            b.getStyleClass().add("chip");
            b.setFocusTraversable(false);
            b.setOnAction(e -> change.accept(p.effects()));
            presets.put(p, b);
        }
    }

    /** @param more weitere Abschnitte darunter */
    Node node(Node... more) {
        List<Node> rows = new ArrayList<>();
        FlowPane chips = new FlowPane(5, 5);
        chips.getChildren().addAll(presets.values());
        rows.add(chips);
        rows.add(MediaUi.section("Clean up", rows(Knob.NOISE, Knob.RUMBLE, Knob.ESSES, Knob.EVEN)));
        rows.add(MediaUi.section("Equalizer", rows(Knob.BASS, Knob.MIDS, Knob.TREBLE)));
        rows.add(MediaUi.section("Effects", rows(Knob.PITCH, Knob.ROOM, Knob.PHONE)));
        rows.addAll(List.of(more));
        rows.add(MediaUi.button("Reset", "fth-rotate-ccw", "Back to the original sound", () -> change.accept(SoundEffects.NONE)));
        return MediaUi.panel("Sound", rows.toArray(Node[]::new));
    }

    private Node[] rows(Knob... knobs) {
        Node[] out = new Node[knobs.length];
        for (int i = 0; i < knobs.length; i++) {
            Knob k = knobs[i];
            out[i] = MediaUi.slider(k.title, sliders.get(k), 0, v -> String.valueOf(Math.round(v * 100)));
            if (!k.help.isEmpty()) sliders.get(k).setTooltip(Ui.tooltip(k.help));
        }
        return out;
    }

    /** Zeigt den jetzigen Stand, etwa nach Rueckgaengig. */
    void follow() {
        SoundEffects effects = now.get();
        showing = true;
        sliders.forEach((k, s) -> s.setValue(effects.get(k)));
        showing = false;
        presets.forEach((p, b) -> {
            b.getStyleClass().remove("active");
            if (p.effects().equals(effects)) b.getStyleClass().add("active");
        });
    }
}
