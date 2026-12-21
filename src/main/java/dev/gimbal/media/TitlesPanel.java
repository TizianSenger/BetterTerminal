package dev.gimbal.media;

import dev.gimbal.media.Title.Place;
import dev.gimbal.media.VideoEdit.State;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** Texte im Video: eine Liste und darunter die Felder fuer den ausgewaehlten. */
final class TitlesPanel {
    /** Das Video, um dessen Texte es geht. */
    interface Subject {
        State state();

        /** @param amend gehoert noch zur vorigen Aenderung */
        void change(State next, boolean amend);

        /** Die Abspielstelle in der Quelle, in Millisekunden. */
        long position();
    }

    /** So lange steht ein neuer Text. */
    private static final long LENGTH = 3000;

    private final Subject subject;
    private final ListView<Title> list = new ListView<>();
    private final TextArea text = new TextArea();
    private final ComboBox<Place> place = new ComboBox<>();
    private final Slider size = new Slider(0.03, 0.3, Title.DEFAULT_SIZE);
    private final ColorPicker color = new ColorPicker(Color.WHITE);
    private final CheckBox box = new CheckBox("Dark box behind the text");
    private final Label time = Ui.label("", "muted");
    private final VBox fields;
    private Title selected;
    private boolean showing;
    /** Wer tippt, macht das in einem Schritt rueckgaengig, nicht Buchstabe fuer Buchstabe. */
    private boolean typing;

    TitlesPanel(Subject subject) {
        this.subject = subject;
        list.setPrefHeight(96);
        list.setPlaceholder(Ui.label("No text yet", "muted"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Title t, boolean empty) {
                super.updateItem(t, empty);
                setText(empty || t == null ? null : t.text().isBlank() ? "(empty)" : t.text().replace('\n', ' '));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> {
            if (!showing) select(t);
        });
        text.setPrefRowCount(3);
        text.setAccessibleText("Text");
        text.textProperty().addListener((o, a, v) -> {
            if (showing || selected == null) return;
            change(new Title(v, selected.from(), selected.to(), selected.place(), selected.size(), selected.rgb(), selected.box()), typing);
            typing = true;
        });
        text.focusedProperty().addListener((o, a, b) -> typing = false);
        place.getItems().setAll(Place.values());
        place.setMaxWidth(Double.MAX_VALUE);
        place.setAccessibleText("Position");
        place.setOnAction(e -> look());
        MediaUi.onSettled(size, v -> look());
        color.getStyleClass().add("media-color");
        color.setTooltip(Ui.tooltip("Text color"));
        color.setOnAction(e -> look());
        box.setOnAction(e -> look());
        FlowPane times = new FlowPane(6, 6,
                MediaUi.button("Starts here", null, "The text appears at the current position", () -> between(subject.position(), selected.to())),
                MediaUi.button("Ends here", null, "The text disappears at the current position", () -> between(selected.from(), subject.position())));
        fields = new VBox(10, text, place, MediaUi.slider("Size", size, Title.DEFAULT_SIZE, v -> Math.round(v * 100) + " %"), color, box, time, times,
                MediaUi.button("Delete text", "fth-trash-2", "Remove this text", () -> change(null, false)));
        fields.managedProperty().bind(fields.visibleProperty());
        fields.setVisible(false);
    }

    Node node() {
        return MediaUi.panel("Text", Ui.button("Add text here", "fth-plus", this::add, "primary"), list, fields);
    }

    private void add() {
        long at = subject.position();
        Title t = new Title("Your text", at, at + LENGTH, Place.BOTTOM, Title.DEFAULT_SIZE, 0xFFFFFF, false);
        State now = subject.state();
        selected = t;
        subject.change(now.titled(null, t), false);
        text.requestFocus();
        text.selectAll();
    }

    private void select(Title t) {
        selected = t;
        typing = false;
        follow();
    }

    private void change(Title next, boolean amend) {
        Title old = selected;
        selected = next;
        subject.change(subject.state().titled(old, next), amend);
    }

    private void look() {
        if (showing || selected == null) return;
        Color c = color.getValue();
        int rgb = (int) Math.round(c.getRed() * 255) << 16 | (int) Math.round(c.getGreen() * 255) << 8 | (int) Math.round(c.getBlue() * 255);
        change(new Title(selected.text(), selected.from(), selected.to(), place.getValue(), size.getValue(), rgb, box.isSelected()), false);
    }

    private void between(long from, long to) {
        // Liegt das Ende nun vor dem Anfang, zieht das andere mit
        long end = to > from ? to : from == selected.from() ? from + 1 : from + LENGTH;
        change(new Title(selected.text(), from, end, selected.place(), selected.size(), selected.rgb(), selected.box()), false);
    }

    /** Zeigt den jetzigen Stand, etwa nach Rueckgaengig. */
    void follow() {
        var titles = subject.state().titles();
        if (selected == null || !titles.contains(selected)) {
            // Nach Rueckgaengig sieht derselbe Text anders aus; er steht aber noch an seinem Platz
            int at = list.getSelectionModel().getSelectedIndex();
            selected = at >= 0 && at < titles.size() ? titles.get(at) : null;
        }
        showing = true;
        if (!list.getItems().equals(titles)) list.getItems().setAll(titles);
        if (selected == null) list.getSelectionModel().clearSelection();
        else list.getSelectionModel().select(selected);
        fields.setVisible(selected != null);
        if (selected != null) {
            if (!text.getText().equals(selected.text())) text.setText(selected.text());
            place.setValue(selected.place());
            size.setValue(selected.size());
            color.setValue(Color.rgb(selected.rgb() >> 16 & 0xFF, selected.rgb() >> 8 & 0xFF, selected.rgb() & 0xFF));
            box.setSelected(selected.box());
            time.setText(AudioEditor.clock(selected.from() / 1000.0) + " to " + AudioEditor.clock(selected.to() / 1000.0));
        }
        showing = false;
    }
}
