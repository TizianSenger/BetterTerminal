package dev.gimbal.ui;

import dev.gimbal.core.Async;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Function;

/** Schnellauswahl ueber der App: Befehle, Ordner oder Dateien. */
final class CommandPalette extends StackPane {

    private final TextField input = new TextField();
    private final ListView<PaletteItem> list = new ListView<>();
    private final VBox card = new VBox(input, list);
    /** Hoehe einer Zeile und einer Ueberschrift. */
    private static final double ROW = 44;
    private static final double HEADER = 28;
    private Function<String, List<PaletteItem>> provider = q -> List.of();
    private long query;
    private boolean searching;
    /** Enter kam, bevor die Treffer zur letzten Eingabe da waren. */
    private boolean runFirst;
    private Runnable onClosed = () -> {};

    CommandPalette() {
        getStyleClass().add("palette-backdrop");
        card.getStyleClass().add("palette");
        card.setMaxSize(640, USE_PREF_SIZE);
        list.setFocusTraversable(false);
        list.setCellFactory(l -> new Cell());
        list.setPlaceholder(Ui.label("Nothing found", "muted"));
        setAlignment(card, Pos.TOP_CENTER);
        getChildren().add(card);
        setVisible(false);

        setOnMousePressed(e -> {
            if (e.getTarget() == this) close();
        });
        input.textProperty().addListener((o, a, b) -> update());
        input.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            int i = list.getSelectionModel().getSelectedIndex();
            switch (e.getCode()) {
                case ESCAPE -> close();
                case DOWN -> select(i + 1);
                case UP -> select(i - 1);
                case PAGE_DOWN -> select(Math.min(i + 8, list.getItems().size() - 1));
                case PAGE_UP -> select(Math.max(i - 8, 0));
                case ENTER -> {
                    if (searching) runFirst = true;
                    else run(list.getSelectionModel().getSelectedItem());
                }
                default -> {
                    return;
                }
            }
            e.consume();
        });
    }

    /** @param provider laeuft im Hintergrund und darf Dateien lesen */
    void open(String placeholder, Function<String, List<PaletteItem>> provider, Runnable onClosed) {
        this.provider = provider;
        this.onClosed = onClosed;
        input.setPromptText(placeholder);
        list.getItems().clear();
        input.clear();
        update();
        setVisible(true);
        input.requestFocus();
        Ui.reveal(card, -14, 0);
    }

    void close() {
        if (!isVisible()) return;
        setVisible(false);
        onClosed.run();
    }

    private void run(PaletteItem item) {
        if (item == null || item.header()) return;
        close();
        item.action().run();
    }

    private void update() {
        long n = ++query;
        searching = true;
        runFirst = false;
        String text = input.getText();
        Function<String, List<PaletteItem>> p = provider;
        Async.run(() -> p.apply(text), items -> {
            if (n != query) return;
            searching = false;
            list.getItems().setAll(items);
            list.setPrefHeight(Math.max(44, items.stream().limit(9).mapToDouble(i -> i.header() ? HEADER : ROW).sum()) + 12);
            list.getSelectionModel().clearSelection();
            select(0, 1);
            if (runFirst && isVisible()) run(list.getSelectionModel().getSelectedItem());
        }, t -> {
            if (n != query) return;
            searching = false;
            list.getItems().clear();
        });
    }

    private void select(int i) {
        int now = list.getSelectionModel().getSelectedIndex();
        select(i, i < now ? -1 : 1);
    }

    /** Waehlt den Eintrag i, oder den naechsten in Richtung step, der keine Ueberschrift ist; ueber das Ende hinaus von vorn. */
    private void select(int i, int step) {
        int n = list.getItems().size();
        for (int k = 0; k < n; k++) {
            int at = Math.floorMod(i + k * step, n);
            if (!list.getItems().get(at).header()) {
                Ui.selectWrapped(list, at);
                return;
            }
        }
    }

    private final class Cell extends ListCell<PaletteItem> {
        private final Label title = Ui.label("", "palette-title");
        private final Label subtitle = Ui.label("", "muted", "small");
        private final Label shortcut = Ui.label("", "key");
        private final HBox box;

        Cell() {
            title.setMinWidth(USE_PREF_SIZE);
            shortcut.setMinWidth(USE_PREF_SIZE);
            box = new HBox(10, title, subtitle, Ui.spacer(), shortcut);
            box.setAlignment(Pos.CENTER_LEFT);
            box.setMinWidth(0);
            box.setPrefWidth(0);
            setOnMouseClicked(e -> run(getItem()));
        }

        @Override
        protected void updateItem(PaletteItem item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().remove("palette-header");
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            setPrefHeight(item.header() ? HEADER : ROW);
            setMouseTransparent(item.header());
            if (item.header()) getStyleClass().add("palette-header");
            title.setText(item.title());
            title.setGraphic(item.icon() == null ? null : Ui.icon(item.icon()));
            title.setGraphicTextGap(12);
            subtitle.setText(item.subtitle());
            shortcut.setText(item.shortcut());
            shortcut.setVisible(!item.shortcut().isEmpty());
            setGraphic(box);
        }
    }
}
