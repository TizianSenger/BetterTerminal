package dev.nox.viewer;

import dev.nox.files.FileTypes;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaPlayer.Status;
import javafx.scene.media.MediaView;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.Optional;

/** Spielt Videos (MP4/H.264) und Audio ab. Pausiert, sobald ein anderer Tab vorne ist. */
public final class MediaTab extends NoxTab {
    private final Path file;
    private final BorderPane root = new BorderPane();
    private final StackPane screen = new StackPane();
    private final Slider seek = new Slider(0, 1, 0);
    private final Slider volume = new Slider(0, 1, 0.8);
    private final Label time = Ui.label("0:00 / 0:00", "muted");
    private final Button play;
    private MediaPlayer player;

    public MediaTab(Path file) {
        super(file.getFileName().toString(), FileTypes.icon(file));
        this.file = file;
        tooltipProperty().set(file.toString());
        play = Ui.iconButton("fth-play", "Abspielen / Pause (Leertaste)", this::toggle);
        volume.setPrefWidth(110);
        seek.setFocusTraversable(false);
        volume.setFocusTraversable(false);
        time.setMinWidth(Label.USE_PREF_SIZE);
        HBox.setHgrow(seek, Priority.ALWAYS);
        HBox bar = new HBox(12, play, time, seek, Ui.icon("fth-volume-2", "muted-icon"), volume);
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().add("viewer-bar");
        screen.setMinSize(0, 0);
        screen.setFocusTraversable(true);
        root.setCenter(screen);
        root.setBottom(bar);
        root.getStyleClass().add("viewer");
        root.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.SPACE) toggle();
            else if (e.getCode() == KeyCode.LEFT) skip(-5);
            else if (e.getCode() == KeyCode.RIGHT) skip(5);
            else return;
            e.consume();
        });
        screen.setOnMouseClicked(e -> {
            screen.requestFocus();
            toggle();
        });
        try {
            open();
        } catch (MediaException e) {
            fail();
        }
    }

    private void open() {
        Media media = new Media(file.toUri().toString());
        media.setOnError(this::fail);
        player = new MediaPlayer(media);
        player.setOnError(this::fail);
        player.volumeProperty().bind(volume.valueProperty());
        if (FileTypes.isVideo(file)) {
            MediaView view = new MediaView(player);
            view.setPreserveRatio(true);
            view.fitWidthProperty().bind(screen.widthProperty());
            view.fitHeightProperty().bind(screen.heightProperty());
            screen.getChildren().add(view);
        } else {
            screen.getChildren().add(Ui.icon("fth-music", "big-icon"));
        }
        player.statusProperty().addListener((o, a, s) ->
                play.setGraphic(Ui.icon(s == Status.PLAYING ? "fth-pause" : "fth-play")));
        player.currentTimeProperty().addListener((o, a, t) -> {
            if (!seek.isPressed()) seek.setValue(t.toSeconds());
            updateTime(t);
        });
        player.setOnReady(() -> {
            seek.setMax(Math.max(0.1, player.getTotalDuration().toSeconds()));
            updateTime(Duration.ZERO);
        });
        player.setOnEndOfMedia(() -> {
            player.pause();
            player.seek(Duration.ZERO);
        });
        seek.setOnMouseReleased(e -> player.seek(Duration.seconds(seek.getValue())));
        player.setAutoPlay(true);
    }

    private void fail() {
        screen.getChildren().setAll(Ui.label("Dieses Format kann nicht abgespielt werden. "
                + "Unterstützt werden MP4 mit H.264 sowie MP3, AAC und WAV.", "muted", "wrap"));
        play.setDisable(true);
        seek.setDisable(true);
    }

    private void toggle() {
        if (player == null) return;
        if (player.getStatus() == Status.PLAYING) player.pause();
        else player.play();
    }

    private void skip(double seconds) {
        if (player != null) player.seek(player.getCurrentTime().add(Duration.seconds(seconds)));
    }

    private void updateTime(Duration t) {
        time.setText(format(t) + " / " + format(player.getTotalDuration()));
    }

    static String format(Duration d) {
        if (d == null || d.isUnknown() || d.isIndefinite()) return "0:00";
        long s = (long) d.toSeconds();
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    /** Fuer den Oberflaechentest. */
    public String status() {
        return player == null ? "FEHLER" : player.getError() != null ? player.getError().toString() : String.valueOf(player.getStatus());
    }

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "file:" + file; }

    @Override
    public Optional<Path> directory() { return Optional.ofNullable(file.getParent()); }

    @Override
    public void onShown() { screen.requestFocus(); }

    @Override
    public void onHidden() {
        if (player != null && player.getStatus() == Status.PLAYING) player.pause();
    }

    @Override
    public void dispose() {
        if (player != null) player.dispose();
    }
}
