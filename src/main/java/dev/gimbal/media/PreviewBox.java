package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.util.Duration;

import java.nio.file.Path;

/** Zeigt ein fertig gerechnetes Stueck Video ueber der Bearbeitung, in Schleife, bis man zurueckgeht. */
final class PreviewBox extends BorderPane {
    private final StackPane screen = new StackPane();
    private MediaPlayer player;
    private Path file;

    PreviewBox() {
        getStyleClass().add("video-preview");
        screen.setMinSize(0, 0);
        HBox bar = new HBox(10, Ui.label("This is how the exported video looks and sounds.", "muted"), Ui.spacer(),
                MediaUi.button("Back to editing", "fth-x", "Close the preview (Esc)", this::close));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("viewer-bar");
        setCenter(screen);
        setTop(bar);
        setVisible(false);
    }

    /** @param made gehoert ab jetzt diesem Feld, es raeumt die Datei weg */
    void play(Path made) {
        close();
        file = made;
        player = new MediaPlayer(new Media(made.toUri().toString()));
        MediaPlayer own = player;
        own.setOnEndOfMedia(() -> {
            if (own == player) own.seek(Duration.ZERO);
        });
        own.setAutoPlay(true);
        MediaView view = new MediaView(own);
        view.setPreserveRatio(true);
        view.fitWidthProperty().bind(screen.widthProperty());
        view.fitHeightProperty().bind(screen.heightProperty());
        screen.getChildren().setAll(view);
        setVisible(true);
    }

    boolean open() {
        return file != null;
    }

    void close() {
        if (file == null) return;
        player.dispose();
        player = null;
        screen.getChildren().clear();
        MediaFiles.discard(file);
        file = null;
        setVisible(false);
    }
}
