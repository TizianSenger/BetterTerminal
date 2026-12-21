package dev.gimbal.viewer;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.AudioEditor;
import dev.gimbal.media.ConvertDialog;
import dev.gimbal.media.Ffmpeg;
import dev.gimbal.media.MediaEditor;
import dev.gimbal.media.MediaFiles;
import dev.gimbal.media.VideoEditor;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.MediaCommands;
import dev.gimbal.ui.Ui;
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
import javafx.scene.layout.VBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaPlayer.Status;
import javafx.scene.media.MediaView;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * Spielt Videos und Audio ab und bearbeitet sie mit "Edit". Pausiert, sobald ein anderer Tab vorne ist. Was JavaFX nicht
 * kennt, etwa MKV, wandelt FFmpeg vorher in eine Vorschau um; die Datei selbst bleibt unberuehrt.
 */
public final class MediaTab extends FileTab implements MediaCommands.Target {
    private final AppContext app;
    private final BorderPane root = new BorderPane();
    private final StackPane screen = new StackPane();
    private final Slider seek = new Slider(0, 1, 0);
    private final Slider volume = new Slider(0, 1, 0.8);
    private final Label time = Ui.label("0:00 / 0:00", "muted");
    private final Button play;
    private final HBox bar;
    private MediaPlayer player;
    /** Solange bearbeitet wird; sonst null. */
    private MediaEditor editor;
    /** Umgewandelte Fassung zum Abspielen; null = JavaFX spielt die Datei selbst. */
    private Path preview;
    private boolean opening;
    private boolean disposed;

    public MediaTab(AppContext app, Path file) {
        super(file, FileTypes.icon(file));
        this.app = app;
        play = Ui.iconButton("fth-play", "Play / pause (Space)", this::toggle);
        volume.setPrefWidth(110);
        Ui.steps(volume, 0.05, 0.8);
        seek.setBlockIncrement(1);
        seek.setFocusTraversable(false);
        volume.setFocusTraversable(false);
        time.setMinWidth(Label.USE_PREF_SIZE);
        HBox.setHgrow(seek, Priority.ALWAYS);
        bar = new HBox(12, play, time, seek, Ui.icon("fth-volume-2", "muted-icon"), volume);
        bar.getChildren().addAll(Ui.button("Convert", "fth-repeat", () -> ConvertDialog.open(app, List.of(file())), "flat"),
                Ui.button("Edit", "fth-edit-2", this::edit, "flat"));
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().add("viewer-bar");
        screen.setMinSize(0, 0);
        screen.setFocusTraversable(true);
        root.setCenter(screen);
        root.setBottom(bar);
        root.getStyleClass().add("viewer");
        root.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (editing()) return; // dort gelten die Befehle zum Bearbeiten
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
        if (FileTypes.needsConversion(file)) convert();
        else start(true);
    }

    private Path previews() {
        return app.dirs.root().resolve("preview");
    }

    private void convert() {
        if (!Ffmpeg.available()) {
            cannotPlay();
            return;
        }
        screen.getChildren().setAll(Ui.label("Preparing a preview …", "muted"));
        Activity.Task task = app.activity.start("Preparing a preview of " + Texts.name(file()) + " …");
        Async.run(() -> MediaFiles.preview(file(), previews()), made -> {
            task.done("Prepared a preview of " + Texts.name(file()));
            if (disposed) {
                MediaFiles.discard(made);
                return;
            }
            preview = made;
            screen.getChildren().clear();
            if (!editing()) start(true);
        }, t -> {
            task.failed("Couldn't prepare a preview of " + Texts.name(file()));
            cannotPlay();
        });
    }

    private void start(boolean autoPlay) {
        try {
            open(autoPlay);
        } catch (MediaException e) {
            fail();
        }
    }

    // ---------------------------------------------------------------- Bearbeiten

    @Override
    public boolean editing() {
        return editor != null;
    }

    @Override
    public void edit() {
        if (editing() || opening) return;
        if (!"wav".equals(FileTypes.extension(file())) && !Ffmpeg.available()) {
            app.workspace().toast(Ffmpeg.MISSING, Tone.INFO);
            return;
        }
        opening = true;
        closePlayer(); // er haelt die Datei offen, dann liesse sie sich nicht ersetzen
        Async.run(this::prepare, ready -> {
            opening = false;
            if (disposed) {
                if (preview != null) MediaFiles.discard(preview);
                return;
            }
            editor = ready.get();
            modifiedProperty().bind(editor.modifiedProperty());
            root.setCenter((Node) editor);
            root.setBottom(null);
            editor.focus();
        }, t -> {
            opening = false;
            if (disposed) return;
            start(false);
            app.workspace().toast("Can't edit " + Texts.name(file()) + ": " + Texts.message(t), Tone.ERROR);
        });
    }

    /** Liest die Datei im Hintergrund. @return baut danach auf dem JavaFX-Thread die Oberflaeche */
    private Supplier<MediaEditor> prepare() throws IOException {
        if (!FileTypes.isVideo(file())) {
            AudioEditor.Recording recording = AudioEditor.read(file(), previews());
            return () -> new AudioEditor(app, file(), recording, this::leaveEditor);
        }
        VideoEditor.Clip clip = VideoEditor.read(file());
        if (preview == null && (clip.needsPreview() || FileTypes.needsConversion(file()))) preview = MediaFiles.preview(file(), previews());
        return () -> new VideoEditor(app, file(), clip, preview == null ? file() : preview, this::leaveEditor);
    }

    private void leaveEditor() {
        modifiedProperty().unbind();
        modifiedProperty().set(false);
        editor.dispose();
        editor = null;
        // Nach dem Speichern zeigt die alte Vorschau nicht mehr, was in der Datei steht
        if (preview != null) MediaFiles.discard(preview);
        preview = null;
        root.setCenter(screen);
        root.setBottom(bar);
        if (FileTypes.needsConversion(file())) convert();
        else start(false);
        screen.requestFocus();
    }

    @Override
    public void command(String command) {
        if (editing()) editor.command(command);
    }

    @Override
    public boolean confirmClose() {
        return !editing() || editor.confirmClose();
    }

    private void closePlayer() {
        if (player == null) return;
        player.volumeProperty().unbind();
        player.dispose();
        player = null;
        screen.getChildren().clear();
    }

    // ---------------------------------------------------------------- Abspielen

    private void open(boolean autoPlay) {
        Media media = new Media((preview == null ? file() : preview).toUri().toString());
        media.setOnError(() -> {
            if (player == null || player.getMedia() == media) fail();
        });
        MediaPlayer own = new MediaPlayer(media);
        player = own;
        player.setOnError(() -> {
            if (player == own) fail();
        });
        player.volumeProperty().bind(volume.valueProperty());
        if (FileTypes.isVideo(file())) {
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
            if (player != own) return; // ein schon geschlossener meldet sich noch
            if (!seek.isPressed()) seek.setValue(t.toSeconds());
            updateTime(t);
        });
        player.setOnReady(() -> {
            if (player != own) return;
            seek.setMax(Math.max(0.1, player.getTotalDuration().toSeconds()));
            updateTime(Duration.ZERO);
        });
        player.setOnEndOfMedia(() -> {
            own.pause();
            own.seek(Duration.ZERO);
        });
        seek.setOnMouseReleased(e -> player.seek(Duration.seconds(seek.getValue())));
        player.setAutoPlay(autoPlay);
    }

    /** JavaFX kann die Datei nicht abspielen, etwa ein MP4 mit HEVC vom Handy: einmal umwandeln und neu versuchen. */
    private void fail() {
        if (disposed || editing() || opening) return;
        closePlayer();
        if (preview == null && Ffmpeg.available()) convert();
        else cannotPlay();
    }

    private void cannotPlay() {
        if (disposed) return;
        VBox box = new VBox(10, Ui.label("This file can't be played." + (Ffmpeg.available() ? "" : " Without FFmpeg, Gimbal plays "
                + "MP4 with H.264 as well as MP3, AAC and WAV."), "muted", "wrap"),
                Ui.button("Open with another program", "fth-external-link", () -> app.workspace().openUrl(file().toUri().toString())));
        box.setAlignment(Pos.CENTER);
        box.setMaxSize(VBox.USE_PREF_SIZE, VBox.USE_PREF_SIZE);
        screen.getChildren().setAll(box);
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
    public void onShown() {
        if (editing()) editor.focus();
        else screen.requestFocus();
    }

    @Override
    public void onHidden() {
        if (editing()) editor.command("pause");
        if (player != null && player.getStatus() == Status.PLAYING) player.pause();
    }

    @Override
    public void dispose() {
        disposed = true;
        if (editing()) editor.dispose();
        closePlayer();
        if (preview != null) MediaFiles.discard(preview);
    }
}
