package dev.gimbal.media;

import dev.gimbal.media.SoundEffects.Knob;
import dev.gimbal.media.SoundEffects.Preset;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Slider;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Regler fuer den Klang, fuer Aufnahmen und Videos dieselben. Gemeldet wird erst beim Loslassen: Rechnen dauert hier. */
final class SoundPanel {
    private final Supplier<SoundEffects> now;
    private final Consumer<SoundEffects> change;
    private final Map<Knob, Slider> sliders = new EnumMap<>(Knob.class);
    private final ComboBox<Preset> preset = new ComboBox<>();
    private boolean showing;

    /** @param now der jetzige Stand. @param change der Nutzer will diesen neuen */
    SoundPanel(Supplier<SoundEffects> now, Consumer<SoundEffects> change) {
        this.now = now;
        this.change = change;
        for (Knob k : Knob.values()) {
            Slider s = new Slider(k.min, 1, 0);
            sliders.put(k, s);
            MediaUi.onSettled(s, v -> {
                if (!showing) change.accept(now.get().with(k, Math.abs(v) < 0.02 ? 0 : v));
            });
        }
        preset.getItems().setAll(SoundEffects.PRESETS);
        preset.setPromptText("Your own mix");
        preset.setAccessibleText("Sound preset");
        preset.setMaxWidth(Double.MAX_VALUE);
        preset.setOnAction(e -> {
            if (!showing && preset.getValue() != null) change.accept(preset.getValue().effects());
        });
    }

    /** @param more weitere Abschnitte darunter */
    Node node(Node... more) {
        List<Node> rows = new ArrayList<>(List.of(preset));
        rows.add(MediaUi.section("Clean up", true, rows(Knob.NOISE, Knob.RUMBLE, Knob.ESSES, Knob.EVEN)));
        rows.add(MediaUi.section("Equalizer", true, rows(Knob.BASS, Knob.MIDS, Knob.TREBLE)));
        rows.add(MediaUi.section("Effects", true, rows(Knob.PITCH, Knob.ROOM, Knob.PHONE)));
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
        preset.setValue(SoundEffects.PRESETS.stream().filter(p -> p.effects().equals(effects)).findFirst().orElse(null));
        showing = false;
    }
}
