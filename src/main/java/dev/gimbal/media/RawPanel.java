package dev.gimbal.media;

import dev.gimbal.raw.RawPhoto.Settings;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.Slider;

import java.util.Locale;
import java.util.function.Consumer;

/** Die Seite "RAW": Licht und Weissabgleich, bevor aus den Messwerten der Kamera ein Bild wird. */
final class RawPanel {
    private static final double MOST_STOPS = 4;

    private final Slider exposure = new Slider(-MOST_STOPS, MOST_STOPS, 0);
    private final Slider temperature = new Slider(-1, 1, 0);
    private final Slider tint = new Slider(-1, 1, 0);
    private final Consumer<Settings> change;
    /** Die Regler folgen gerade dem Stand; das ist keine Aenderung. */
    private boolean following;

    RawPanel(Consumer<Settings> change) {
        this.change = change;
        MediaUi.track(temperature, "#4c7dff", "#8a8f98", "#ffb340");
        MediaUi.track(tint, "#3fbf5f", "#8a8f98", "#d65fd6");
        for (Slider s : new Slider[]{exposure, temperature, tint}) MediaUi.onSettled(s, v -> changed());
    }

    Node node() {
        return Studio.sheet("RAW", Ui.label("Develops the photo again from what the sensor measured. Bright skies and dark corners still hold details here that are gone in a JPEG.", "muted", "wrap"),
                MediaUi.slider("Exposure of the photo", exposure, 0, v -> String.format(Locale.ROOT, "%+.1f EV", v)),
                MediaUi.slider("White balance", temperature, 0, RawPanel::percent),
                MediaUi.slider("White balance tint", tint, 0, RawPanel::percent),
                Ui.label("Everything on the other pages is applied after this.", "muted", "wrap"));
    }

    private static String percent(double v) {
        return String.valueOf(Math.round(v * 100));
    }

    private void changed() {
        if (!following) change.accept(new Settings(exposure.getValue(), temperature.getValue(), tint.getValue()));
    }

    /** Zeigt den Stand, etwa nach Rueckgaengig. */
    void follow(Settings now) {
        following = true;
        exposure.setValue(now.exposure());
        temperature.setValue(now.temperature());
        tint.setValue(now.tint());
        following = false;
    }
}
