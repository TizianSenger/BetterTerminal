package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.scene.control.ComboBox;

import java.util.List;

/** Ein Seitenverhaeltnis zum Zuschneiden. @param value Breite durch Hoehe, 0 = frei */
record Ratio(String name, double value) {
    static final List<Ratio> ALL = List.of(new Ratio("Free", 0), new Ratio("1:1", 1), new Ratio("4:3", 4 / 3.0),
            new Ratio("3:2", 3 / 2.0), new Ratio("16:9", 16 / 9.0), new Ratio("9:16", 9 / 16.0));

    static ComboBox<Ratio> chooser() {
        ComboBox<Ratio> box = new ComboBox<>();
        box.getItems().setAll(ALL);
        box.setValue(ALL.get(0));
        box.setAccessibleText("Aspect ratio");
        box.setTooltip(Ui.tooltip("Aspect ratio"));
        box.setFocusTraversable(false);
        return box;
    }

    @Override
    public String toString() {
        return name;
    }
}
