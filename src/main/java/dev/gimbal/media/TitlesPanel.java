package dev.gimbal.media;

import dev.gimbal.media.Title.Design;
import dev.gimbal.media.Title.Motion;
import dev.gimbal.media.VideoEdit.State;
import dev.gimbal.ui.Ui;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Texte im Video: Vorlagen zum Anklicken, eine Liste und darunter die Felder fuer den ausgewaehlten. */
final class TitlesPanel implements VideoStage.TitleMover {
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
    private final Map<Design, Button> designs = new EnumMap<>(Design.class);
    private final ComboBox<Motion> motion = new ComboBox<>();
    private final Slider size = new Slider(0.03, 0.3, Title.DEFAULT_SIZE);
    private final ColorPicker color = new ColorPicker(Color.WHITE);
    private final Label time = Ui.label("", "muted");
    private final VBox fields;
    private Title selected;
    private boolean showing;
    /** Wer tippt, macht das in einem Schritt rueckgaengig, nicht Buchstabe fuer Buchstabe. */
    private boolean typing;

    TitlesPanel(Subject subject) {
        this.subject = subject;
        list.setPrefHeight(84);
        list.setFocusTraversable(false);
        list.setPlaceholder(Ui.label("Pick a style above to add text.", "muted"));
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
        text.setPrefRowCount(2);
        text.setAccessibleText("Text");
        text.textProperty().addListener((o, a, v) -> {
            if (showing || selected == null) return;
            change(selected.write(v), typing);
            typing = true;
        });
        text.focusedProperty().addListener((o, a, b) -> typing = false);
        motion.getItems().setAll(Motion.values());
        motion.setAccessibleText("Animation");
        motion.setOnAction(e -> set(t -> t.with(motion.getValue())));
        MediaUi.onSettled(size, v -> set(t -> t.sized(v)));
        color.getStyleClass().add("media-color");
        color.setTooltip(Ui.tooltip("Text color"));
        color.setOnAction(e -> set(t -> t.colored(rgb(color.getValue()))));
        HBox look = new HBox(10, Ui.label("Color"), color, Ui.spacer(), Ui.label("Animation"), motion);
        look.setAlignment(Pos.CENTER_LEFT);
        HBox where = new HBox(14, anchors(), new VBox(6, Ui.label("Drag the text in the picture, or click a corner.", "muted", "wrap"), time,
                new FlowPane(4, 4,
                        MediaUi.button("Starts here", null, "The text appears at the current position", () -> between(subject.position(), selected.to())),
                        MediaUi.button("Ends here", null, "The text disappears at the current position", () -> between(selected.from(), subject.position())))));
        fields = new VBox(12, text, MediaUi.slider("Size", size, Title.DEFAULT_SIZE, v -> Math.round(v * 100) + " %"), look, MediaUi.line(), where,
                MediaUi.button("Delete text", "fth-trash-2", "Remove this text", () -> change(null, false)));
        fields.managedProperty().bind(fields.visibleProperty());
        fields.setVisible(false);
    }

    Node node() {
        FlowPane cards = new FlowPane(8, 8);
        cards.setPrefWrapLength(100);
        for (Design d : Design.values()) {
            Button b = new Button(d.title);
            b.setContentDisplay(ContentDisplay.TOP);
            b.getStyleClass().add("title-card");
            b.setFocusTraversable(false);
            b.setTooltip(Ui.tooltip("Add text in this style, or change the selected one"));
            ImageView sample = new ImageView(SwingFXUtils.toFXImage(sample(d).layer(180, 76), null));
            sample.setPreserveRatio(true);
            b.prefWidthProperty().bind(cards.widthProperty().subtract(20).divide(3));
            sample.fitWidthProperty().bind(b.prefWidthProperty().subtract(14));
            b.setGraphic(sample);
            b.setOnAction(e -> pick(d));
            designs.put(d, b);
            cards.getChildren().add(b);
        }
        return Studio.sheet("Text", cards, list, fields);
    }

    private static Title sample(Design d) {
        return new Title("Aa", 0, 1, 0.5, 0.5, 0.5, preset(d), d, Motion.NONE);
    }

    /** Die Farbe, in der eine Vorlage am besten aussieht. */
    private static int preset(Design d) {
        return switch (d) {
            case NEON -> 0xFF3EC8;
            case CAPTION -> 0xFFD93B;
            case LOWER_THIRD -> 0x4FD1A5;
            default -> 0xFFFFFF;
        };
    }

    private Node anchors() {
        GridPane grid = new GridPane(4, 4);
        grid.getStyleClass().add("anchor-grid");
        String[] rows = {"Top", "Middle", "Bottom"};
        String[] columns = {" left", "", " right"};
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 3; x++) {
                double nx = x / 2.0;
                double ny = y / 2.0;
                Button b = new Button();
                String name = x == 1 && y == 1 ? "Center" : rows[y] + columns[x];
                b.setAccessibleText(name);
                b.setTooltip(Ui.tooltip(name));
                b.setFocusTraversable(false);
                b.setOnAction(e -> set(t -> t.at(nx, ny)));
                grid.add(b, x, y);
            }
        }
        grid.setMinSize(GridPane.USE_PREF_SIZE, GridPane.USE_PREF_SIZE);
        return grid;
    }

    /** Ein Klick auf eine Vorlage aendert den ausgewaehlten Text; ist keiner ausgewaehlt, entsteht hier ein neuer. */
    private void pick(Design d) {
        if (selected != null && selected.shows(subject.position())) {
            change(selected.with(d).colored(preset(d)), false);
            return;
        }
        long at = subject.position();
        Title t = Title.of(d == Design.LOWER_THIRD ? "Your name\nWhat you do" : "Your text", at, at + LENGTH).with(d).colored(preset(d));
        if (d == Design.LOWER_THIRD) t = t.at(0, 1).sized(0.055).with(Motion.SLIDE);
        State now = subject.state();
        selected = t;
        subject.change(now.titled(null, t), false);
        text.requestFocus();
        text.selectAll();
    }

    Title selected() {
        return selected;
    }

    @Override
    public void pick(Title t) {
        select(t);
    }

    @Override
    public void move(Title old, Title next, boolean amend) {
        replace(old, next, amend);
    }

    /** Waehlt einen Text aus, etwa weil er im Bild oder in der Zeitleiste angeklickt wurde. */
    void select(Title t) {
        selected = t;
        typing = false;
        follow();
    }

    /** Tauscht einen Text aus, den jemand mit der Maus bewegt. */
    void replace(Title old, Title next, boolean amend) {
        selected = next;
        subject.change(subject.state().titled(old, next), amend);
    }

    private void change(Title next, boolean amend) {
        Title old = selected;
        selected = next;
        subject.change(subject.state().titled(old, next), amend);
    }

    private void set(java.util.function.UnaryOperator<Title> how) {
        if (!showing && selected != null) change(how.apply(selected), false);
    }

    private static int rgb(Color c) {
        return (int) Math.round(c.getRed() * 255) << 16 | (int) Math.round(c.getGreen() * 255) << 8 | (int) Math.round(c.getBlue() * 255);
    }

    private void between(long from, long to) {
        // Liegt das Ende nun vor dem Anfang, zieht das andere mit
        change(selected.between(from, to > from ? to : from == selected.from() ? from + 1 : from + LENGTH), false);
    }

    /** Zeigt den jetzigen Stand, etwa nach Rueckgaengig. */
    void follow() {
        List<Title> titles = subject.state().titles();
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
        designs.forEach((d, b) -> {
            b.getStyleClass().remove("active");
            if (selected != null && selected.design() == d) b.getStyleClass().add("active");
        });
        if (selected != null) {
            if (!text.getText().equals(selected.text())) text.setText(selected.text());
            motion.setValue(selected.motion());
            size.setValue(selected.size());
            color.setValue(Color.rgb(selected.rgb() >> 16 & 0xFF, selected.rgb() >> 8 & 0xFF, selected.rgb() & 0xFF));
            // Wie die Uhr der Zeitleiste: Zeit im geschnittenen Video, nicht in der Aufnahme
            CutList cuts = subject.state().cuts();
            time.setText(AudioEditor.clock(cuts.position(selected.from()) / 1000.0) + " to " + AudioEditor.clock(cuts.position(selected.to()) / 1000.0));
        }
        showing = false;
    }
}
