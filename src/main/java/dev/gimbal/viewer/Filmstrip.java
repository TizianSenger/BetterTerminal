package dev.gimbal.viewer;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.Pictures;
import dev.gimbal.ui.Ui;
import javafx.geometry.Orientation;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Alle Bilder eines Ordners als schmaler Streifen. Geladen wird nur, was gerade zu sehen ist. */
final class Filmstrip extends ListView<Path> {
    private static final double HEIGHT = 86;
    private static final int THUMB = 96;
    /** So viele kleine Bilder bleiben im Speicher. */
    private static final int KEEP = 300;
    /** Grosse Fotos brauchen beim Lesen viel Speicher, deshalb nie viele auf einmal. */
    private static final Semaphore READING = new Semaphore(2);

    private final Consumer<Path> chosen;
    /** Leeres Feld = laesst sich nicht lesen; ein fehlendes ist noch unterwegs. */
    private final Map<Path, Image[]> thumbs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, Image[]> eldest) {
            return size() > KEEP;
        }
    };
    private boolean showing;

    /** @param chosen der Nutzer hat ein anderes Bild angeklickt */
    Filmstrip(Consumer<Path> chosen) {
        this.chosen = chosen;
        setOrientation(Orientation.HORIZONTAL);
        getStyleClass().add("filmstrip");
        setPrefHeight(HEIGHT);
        setMinHeight(HEIGHT);
        setFocusTraversable(false); // die Pfeiltasten gehoeren dem Bild
        setAccessibleText("Images in this folder");
        managedProperty().bind(visibleProperty());
        setVisible(false);
        setCellFactory(v -> new Cell());
        getSelectionModel().selectedItemProperty().addListener((o, a, p) -> {
            if (!showing && p != null) chosen.accept(p);
        });
    }

    /** Blockiert. */
    static List<Path> images(Path folder) throws IOException {
        try (Stream<Path> s = Files.list(folder)) {
            return s.filter(FileTypes::isImage).sorted(Comparator.comparing(p -> Texts.name(p).toLowerCase(Locale.ROOT))).toList();
        }
    }

    /** Zeigt den Ordner dieses Bildes; bei nur einem Bild gibt es nichts zu blaettern. */
    void show(Path image) {
        Async.run(() -> images(image.toAbsolutePath().getParent()), all -> {
            showing = true;
            if (!getItems().equals(all)) getItems().setAll(all);
            setVisible(all.size() > 1);
            int at = all.indexOf(image);
            getSelectionModel().clearAndSelect(at);
            // Ein paar davor sollen auch zu sehen sein, sonst geht der Blick nur nach vorn
            scrollTo(Math.max(0, at - 3));
            showing = false;
        }, t -> setVisible(false));
    }

    /** Die Datei hat sich geaendert, das kleine Bild stimmt nicht mehr. */
    void forget(Path image) {
        thumbs.remove(image);
        refresh();
    }

    private final class Cell extends ListCell<Path> {
        private final ImageView view = new ImageView();
        private final StackPane box = new StackPane(view);

        Cell() {
            view.setPreserveRatio(true);
            view.setFitHeight(HEIGHT - 26);
            view.setFitWidth(THUMB);
            box.setMinSize(THUMB * 0.7, HEIGHT - 26);
        }

        @Override
        protected void updateItem(Path p, boolean empty) {
            super.updateItem(p, empty);
            setGraphic(empty || p == null ? null : box);
            setTooltip(empty || p == null ? null : Ui.tooltip(Texts.name(p)));
            view.setImage(null);
            if (empty || p == null) return;
            Image[] known = thumbs.get(p);
            if (known != null) view.setImage(known.length == 0 ? null : known[0]);
            else load(p);
        }

        private void load(Path p) {
            Async.run(() -> {
                READING.acquire();
                try {
                    return p.equals(getItem()) ? Pictures.thumbnail(p, 2 * THUMB) : null; // schon weitergescrollt
                } finally {
                    READING.release();
                }
            }, image -> {
                if (image == null) return;
                thumbs.put(p, new Image[]{image});
                if (p.equals(getItem())) {
                    view.setImage(image);
                    Ui.reveal(view, 0, 0);
                }
            }, t -> thumbs.put(p, new Image[0]));
        }
    }
}
