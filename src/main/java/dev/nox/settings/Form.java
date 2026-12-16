package dev.nox.settings;

import dev.nox.core.Settings;
import dev.nox.core.SettingsStore;
import dev.nox.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Function;

/** Baut Einstellungsseiten aus Zeilen mit Beschriftung und Bedienelement. Jede Aenderung gilt sofort. */
public final class Form extends VBox {
    private final SettingsStore store;

    public Form(SettingsStore store, String title, String subtitle) {
        super(22);
        this.store = store;
        VBox head = new VBox(4, Ui.label(title, "page-title"), Ui.label(subtitle, "muted", "wrap"));
        getChildren().add(head);
        getStyleClass().add("settings-page");
        setMaxWidth(760);
    }

    public Form section(String title, Node... rows) {
        if (rows.length > 0) rows[0].getStyleClass().add("first");
        VBox card = new VBox(rows);
        card.getStyleClass().addAll("card", "settings-card");
        getChildren().add(new VBox(10, Ui.label(title, "section-title"), card));
        return this;
    }

    public Form add(Node n) {
        getChildren().add(n);
        return this;
    }

    public static Node row(String label, String hint, Node control) {
        VBox text = new VBox(2, Ui.label(label, "row-label"));
        if (!hint.isEmpty()) text.getChildren().add(Ui.label(hint, "muted", "small", "wrap"));
        text.setMinWidth(130);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        // Felder duerfen in schmalen Fenstern schrumpfen, Knoepfe und Schalter nicht.
        if (control instanceof TextField || control instanceof ComboBox<?>) ((Region) control).setMinWidth(140);
        else if (control instanceof Region r && r.getMinWidth() == Region.USE_COMPUTED_SIZE) r.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(20, text, control);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("settings-row");
        return row;
    }

    public Node toggle(String label, String hint, Function<Settings, Boolean> get, BiConsumer<Settings, Boolean> set) {
        CheckBox box = new CheckBox();
        box.getStyleClass().add("toggle");
        box.setAccessibleText(label);
        box.setSelected(get.apply(store.get()));
        box.selectedProperty().addListener((o, a, v) -> store.update(s -> set.accept(s, v)));
        return row(label, hint, box);
    }

    public Node slider(String label, String hint, double min, double max, double step, DoubleFunction<String> format,
                       Function<Settings, Number> get, BiConsumer<Settings, Double> set) {
        Slider slider = new Slider(min, max, get.apply(store.get()).doubleValue());
        slider.setPrefWidth(190);
        slider.setMinWidth(70);
        slider.setBlockIncrement(step);
        slider.setAccessibleText(label);
        Label value = Ui.label(format.apply(slider.getValue()), "slider-value");
        double[] last = {slider.getValue()};
        slider.valueProperty().addListener((o, a, v) -> {
            double rounded = Math.round(v.doubleValue() / step) * step;
            value.setText(format.apply(rounded));
            if (Math.abs(rounded - last[0]) < step / 2) return;
            last[0] = rounded;
            store.update(s -> set.accept(s, rounded));
        });
        HBox box = new HBox(12, slider, value);
        box.setAlignment(Pos.CENTER_RIGHT);
        value.setMinWidth(Label.USE_PREF_SIZE);
        box.setMinWidth(150);
        return row(label, hint, box);
    }

    /** Wenige Moeglichkeiten nebeneinander, alle auf einen Blick. Fuer mehr als vier ist {@link #choice} besser. */
    public <T> Node segmented(String label, String hint, List<T> options, Function<T, String> name,
                              Function<Settings, T> get, BiConsumer<Settings, T> set) {
        HBox box = new HBox();
        box.getStyleClass().add("segmented");
        box.setMaxHeight(Region.USE_PREF_SIZE);
        ToggleGroup group = new ToggleGroup();
        for (T option : options) {
            ToggleButton b = new ToggleButton(name.apply(option));
            b.setToggleGroup(group);
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setAccessibleText(label + ": " + name.apply(option));
            b.setSelected(option.equals(get.apply(store.get())));
            b.selectedProperty().addListener((o, a, on) -> {
                if (on) store.update(s -> set.accept(s, option));
            });
            box.getChildren().add(b);
        }
        // Eine Auswahl gibt es immer: Der Klick auf das aktive Feld darf es nicht abwaehlen.
        group.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null && a != null) a.setSelected(true);
        });
        return row(label, hint, box);
    }

    public <T> Node choice(String label, String hint, List<T> options, Function<T, String> name,
                           Function<Settings, T> get, BiConsumer<Settings, T> set) {
        ComboBox<T> box = new ComboBox<>();
        box.getItems().setAll(options);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T t) {
                return t == null ? "" : name.apply(t);
            }

            @Override
            public T fromString(String s) {
                return null;
            }
        });
        box.setPrefWidth(230);
        box.setAccessibleText(label);
        box.setValue(get.apply(store.get()));
        box.valueProperty().addListener((o, a, v) -> {
            if (v != null) store.update(s -> set.accept(s, v));
        });
        return row(label, hint, box);
    }

    public Node text(String label, String hint, String placeholder, Function<Settings, String> get, BiConsumer<Settings, String> set) {
        TextField field = new TextField(get.apply(store.get()));
        field.setPromptText(placeholder);
        field.setPrefWidth(300);
        field.setAccessibleText(label);
        Runnable commit = () -> {
            if (!field.getText().trim().equals(get.apply(store.get()))) store.update(s -> set.accept(s, field.getText().trim()));
        };
        field.setOnAction(e -> commit.run());
        field.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) commit.run();
        });
        return row(label, hint, field);
    }
}
