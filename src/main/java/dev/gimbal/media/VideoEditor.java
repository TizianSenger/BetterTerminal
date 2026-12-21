package dev.gimbal.media;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.VideoEdit.Output;
import dev.gimbal.media.VideoEdit.State;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Die Oberflaeche zum Bearbeiten von Videos: oben die Vorschau, darunter Zeitleiste und Werkzeuge. */
public final class VideoEditor extends BorderPane implements MediaEditor {
    private static final double SKIP_MILLIS = 5000;
    private static final double MAX_VOLUME = 30;
    /** Springt die Vorschau, meldet JavaFX noch kurz die alte Stelle; so lange zaehlt das Ziel. */
    private static final long SEEK_NANOS = 500_000_000L;
    /** Diese Dateien lassen sich ueberschreiben, alle anderen werden als MP4 gespeichert. */
    private static final Set<String> OVERWRITE = Set.of("mp4", "m4v");

    private final AppContext app;
    private final Path file;
    private final Runnable leave;
    private final VideoEdit edit;
    private final VideoStage stage;
    private final VideoTrack track;
    private final WaveView timeline;
    private final MediaPlayer player;
    private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper();
    private final AnimationTimer follow = new AnimationTimer() {
        @Override
        public void handle(long now) {
            following(now);
        }
    };
    private boolean playing;
    private long seekUntil;
    /** Der laufende Export; null = keiner. */
    private Ffmpeg.Job exporting;
    private boolean closeAfterExport;
    private boolean disposed;

    private final Button play = Ui.iconButton("fth-play", "Play or pause (Space)", () -> command("play"));
    private final Label time = Ui.label("", "muted");
    private final Slider volume = new Slider(-MAX_VOLUME, MAX_VOLUME, 0);
    private final ToggleButton mute = MediaUi.tool(null, "fth-volume-x", "Mute", this::soundChanged);
    private final ToggleButton cropping = MediaUi.tool(null, "fth-crop", "Crop: drag a frame in the picture", this::toggleCrop);
    private final ComboBox<Ratio> ratio = Ratio.chooser();
    private final HBox cropOptions = new HBox(4, ratio, Ui.button("Remove crop", null, () -> change(edit().now().cropped(null))));
    private final ComboBox<Double> speed = new ComboBox<>();
    private final Button undo = Ui.iconButton("fth-corner-up-left", "Undo (Ctrl+Z)", () -> command("undo"));
    private final Button redo = Ui.iconButton("fth-corner-up-right", "Redo (Ctrl+Y)", () -> command("redo"));
    private final Button cut = MediaUi.button("Delete", "fth-scissors", "Cut the selection out (Del)", () -> command("delete"));
    private final Button keep = MediaUi.button("Keep only", "fth-minimize-2", "Keep the selection, drop the rest", this::keepSelection);
    private final Button save = MediaUi.button("Save", "fth-save", "Save (Ctrl+S)", this::save);
    private final Button stop = MediaUi.button("Stop export", "fth-x", "Stop the running export", this::stopExport);
    private final ExportPanel export;
    private final Node exportNode;
    /** Die Regler werden gerade nachgezogen, nicht vom Nutzer bewegt. */
    private boolean showing;

    /** Ein Video, bereit zum Bearbeiten. */
    public static final class Clip {
        private final Info info;

        private Clip(Info info) {
            this.info = info;
        }

        /** Hochkant gefilmt, aber quer gespeichert: JavaFX dreht das nicht, dann muss eine Vorschau her. */
        public boolean needsPreview() {
            return info.rotated();
        }
    }

    /** Liest, was in der Datei steckt. Blockiert. */
    public static Clip read(Path file) throws IOException {
        Info info = Ffmpeg.probe(file);
        if (!info.video()) throw new IOException("There is no picture in this file");
        return new Clip(info);
    }

    /**
     * @param playable dieselbe Aufnahme in einer Fassung, die JavaFX abspielt; oft die Datei selbst
     * @param leave    beendet die Bearbeitung; der Betrachter zeigt dann wieder die Datei
     */
    public VideoEditor(AppContext app, Path file, Clip clip, Path playable, Runnable leave) {
        this.app = app;
        this.file = file;
        this.leave = leave;
        edit = new VideoEdit(clip.info);
        player = new MediaPlayer(new Media(playable.toUri().toString()));
        player.setOnError(() -> {
            if (!disposed) app.workspace().toast("The preview can't be played: " + player.getError().getMessage(), Tone.WARNING);
        });
        stage = new VideoStage(player, clip.info.width(), clip.info.height(), this::cropped);
        track = new VideoTrack(edit, app.dirs.root().resolve("preview"));
        timeline = new WaveView(track, app.themes, this::moved);
        track.load(file, timeline::repaint);
        export = new ExportPanel(edit, file);
        exportNode = export.node(this::chooseName);
        getStyleClass().addAll("viewer", "video-editor");
        SplitPane split = new SplitPane(stage, timeline);
        split.setOrientation(javafx.geometry.Orientation.VERTICAL);
        split.setDividerPositions(0.72);
        split.getStyleClass().add("content-split");
        setCenter(split);
        setBottom(bar());
        refresh();
        moved();
    }

    /** Fuer Felder, deren Aktionen schon vor dem Konstruktor feststehen. */
    private VideoEdit edit() {
        return edit;
    }

    private Node bar() {
        cropOptions.setAlignment(Pos.CENTER_LEFT);
        cropOptions.setVisible(false);
        cropOptions.managedProperty().bind(cropOptions.visibleProperty());
        ratio.setOnAction(e -> stage.setRatio(ratio.getValue().value()));
        speed.getItems().setAll(VideoEdit.MIN_SPEED, 1.0, 1.25, 1.5, 2.0, 3.0, VideoEdit.MAX_SPEED);
        speed.setConverter(new StringConverter<>() {
            @Override
            public String toString(Double v) {
                return v == null ? "" : (v == Math.rint(v) ? String.valueOf(v.intValue()) : v.toString()) + "×";
            }

            @Override
            public Double fromString(String s) {
                return Double.valueOf(s.replace("×", ""));
            }
        });
        speed.setTooltip(Ui.tooltip("Speed"));
        speed.setAccessibleText("Speed");
        speed.setFocusTraversable(false);
        speed.setOnAction(e -> {
            if (!showing && speed.getValue() != null) change(edit.now().faster(speed.getValue()));
        });
        volume.setPrefWidth(90);
        volume.setFocusTraversable(false);
        volume.setAccessibleText("Volume");
        volume.setTooltip(Ui.tooltip("Volume, the middle leaves it as it is"));
        volume.valueProperty().addListener((o, a, v) -> {
            if (!volume.isValueChanging()) soundChanged();
        });
        volume.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) soundChanged(); // einmal ziehen ist einmal rueckgaengig
        });
        mute.setDisable(!edit.info.sound());
        volume.setDisable(!edit.info.sound());
        save.getStyleClass().remove("flat");
        save.getStyleClass().add("primary");
        stop.managedProperty().bind(stop.visibleProperty());
        stop.setVisible(false);
        FlowPane bar = new FlowPane(4, 4, play, time, MediaUi.separator(), cut, keep, MediaUi.separator(), cropping, cropOptions,
                Ui.iconButton("fth-rotate-cw", "Rotate", () -> change(edit.now().turned())), speed, mute, volume,
                Ui.iconButton("fth-camera", "Save this frame as an image", this::saveFrame),
                MediaUi.separator(), undo, redo, MediaUi.separator(), stop,
                MediaUi.button("Cancel", null, "Stop editing", this::cancel), save,
                MediaUi.button("Export …", null, "Save a copy, as MP4, GIF or sound (Ctrl+Shift+S)", () -> command("saveAs")));
        bar.getStyleClass().addAll("viewer-bar", "media-bar");
        return bar;
    }

    // ---------------------------------------------------------------- Zustand

    @Override
    public ReadOnlyBooleanProperty modifiedProperty() {
        return modified.getReadOnlyProperty();
    }

    @Override
    public void focus() {
        timeline.requestFocus();
    }

    @Override
    public void dispose() {
        disposed = true;
        pause();
        stopExport();
        track.cancel();
        player.dispose();
    }

    private void moved() {
        cut.setDisable(!timeline.hasSelection());
        keep.setDisable(!timeline.hasSelection());
        String selection = timeline.hasSelection() ? "   ·   selected " + clock(timeline.selectionTo() - timeline.selectionFrom()) : "";
        time.setText(clock(timeline.cursor()) + " / " + clock(edit.length()) + selection);
        if (!playing) seek(edit.now().cuts().source(timeline.cursor()));
    }

    private static String clock(long millis) {
        return AudioEditor.clock(millis / 1000.0);
    }

    private void refresh() {
        State s = edit.now();
        modified.set(edit.history.modified());
        save.setDisable(!modified.get() || exporting != null);
        undo.setDisable(!edit.history.canUndo());
        redo.setDisable(!edit.history.canRedo());
        showing = true;
        speed.setValue(s.speed());
        volume.setValue(s.decibels());
        mute.setSelected(s.muted());
        showing = false;
        player.setRate(s.speed());
        player.setMute(s.muted());
        player.setVolume(Math.min(1, Math.pow(10, s.decibels() / 20)));
        stage.show(s.crop(), s.turns());
        export.refresh();
    }

    private void change(State next) {
        pause();
        long before = edit.length();
        edit.set(next);
        shown(before);
    }

    /** Ein anderer Stand gilt: alles nachziehen. */
    private void shown(long lengthBefore) {
        refresh();
        timeline.changed(lengthBefore != edit.length());
        moved();
    }

    private void soundChanged() {
        if (!showing) change(edit.now().sound(mute.isSelected(), Math.round(volume.getValue() * 10) / 10.0));
    }

    private void toggleCrop() {
        cropOptions.setVisible(cropping.isSelected());
        stage.setCropping(cropping.isSelected());
        focus();
    }

    private void cropped(ImageOps.Box box) {
        change(edit.now().cropped(box));
    }

    // ---------------------------------------------------------------- Abspielen

    private void seek(long source) {
        seekUntil = System.nanoTime() + SEEK_NANOS;
        player.seek(Duration.millis(source));
    }

    private long end() {
        return timeline.hasSelection() ? timeline.selectionTo() : edit.length();
    }

    private void play() {
        long start = timeline.hasSelection() ? timeline.selectionFrom() : 0;
        long from = timeline.cursor() < start || timeline.cursor() >= end() ? start : timeline.cursor();
        playing = true;
        timeline.follow(from);
        seek(edit.now().cuts().source(from));
        player.play();
        play.setGraphic(Ui.icon("fth-pause"));
        follow.start();
    }

    private void pause() {
        playing = false;
        follow.stop();
        player.pause();
        play.setGraphic(Ui.icon("fth-play"));
    }

    /** Laeuft die Vorschau in eine herausgeschnittene Stelle, springt sie zum naechsten Stueck. */
    private void following(long now) {
        long source = Math.round(player.getCurrentTime().toMillis());
        long expected = edit.now().cuts().source(timeline.cursor());
        if (now < seekUntil && Math.abs(source - expected) > 400) return; // der Sprung ist noch unterwegs
        CutList cuts = edit.now().cuts();
        long next = cuts.next(source);
        long position = next < 0 ? edit.length() : cuts.position(next);
        if (position >= end() || player.getStatus() == MediaPlayer.Status.STOPPED) {
            pause();
            timeline.follow(Math.min(position, end()));
            moved();
            return;
        }
        timeline.follow(position);
        moved();
        if (next > source) seek(next);
    }

    private void skip(double millis) {
        boolean on = playing;
        pause();
        timeline.setCursor(timeline.cursor() + Math.round(millis));
        moved();
        if (on) play();
    }

    // ---------------------------------------------------------------- Befehle

    @Override
    public void command(String command) {
        switch (command) {
            case "play" -> {
                if (playing) pause();
                else play();
            }
            case "pause" -> pause();
            case "back" -> skip(-SKIP_MILLIS);
            case "forward" -> skip(SKIP_MILLIS);
            case "start" -> timeline.selectFromCursor();
            case "end" -> timeline.selectToCursor();
            case "cancel" -> {
                if (cropping.isSelected()) {
                    cropping.setSelected(false);
                    toggleCrop();
                } else {
                    timeline.select(0, 0);
                }
            }
            case "delete" -> deleteSelection();
            case "undo", "redo" -> {
                pause();
                long before = edit.length();
                if ("undo".equals(command)) edit.history.undo();
                else edit.history.redo();
                shown(before);
            }
            case "save" -> save();
            case "saveAs" -> {
                setRight(getRight() == null ? exportNode : null);
                focus();
            }
            default -> { } // Befehle fuer Bilder und Ton
        }
    }

    private void deleteSelection() {
        if (!timeline.hasSelection()) return;
        long from = timeline.selectionFrom();
        CutList left = edit.now().cuts().without(from, timeline.selectionTo());
        if (left.length() == 0) {
            app.workspace().toast("Nothing would be left of the video.", Tone.INFO);
            return;
        }
        change(edit.now().with(left));
        timeline.setCursor(from);
        moved();
    }

    private void keepSelection() {
        change(edit.now().with(edit.now().cuts().only(timeline.selectionFrom(), timeline.selectionTo())));
        timeline.setCursor(0);
        moved();
    }

    /** Das Bild an dieser Stelle als PNG neben dem Video; danach laesst es sich gleich bearbeiten. */
    private void saveFrame() {
        pause();
        State s = edit.now();
        long at = Math.min(s.cuts().source(timeline.cursor()), Math.max(0, Math.round(edit.info.seconds() * 1000 - 1000 / edit.info.fps())));
        Path target = ImageFiles.freeName(file, "-frame", "png");
        Async.run(() -> {
            Ffmpeg.run(VideoEdit.still(s, at, file, target), new Ffmpeg.Job(), x -> { });
            if (!Files.isRegularFile(target)) throw new IOException("there is no picture at this position");
            return null;
        }, x -> {
            app.activity.note("Saved " + Texts.name(target));
            app.workspace().openFile(target);
        }, t -> app.workspace().toast("Couldn't save the frame: " + Texts.message(t), Tone.ERROR));
    }

    private void cancel() {
        if (modified.get() && !app.workspace().confirm("Discard changes", "Discard your changes to " + Texts.name(file) + "?", "Discard")) return;
        leave.run();
    }

    // ---------------------------------------------------------------- Speichern

    private void save() {
        if (!modified.get() || exporting != null) return;
        if (!OVERWRITE.contains(FileTypes.extension(file))) {
            setRight(exportNode);
            return;
        }
        String kept = Trash.available() ? "The original goes to the recycle bin." : "There is no recycle bin here, the original will be gone.";
        if (app.workspace().confirm("Save video", "Overwrite " + Texts.name(file) + "? " + kept, "Overwrite")) {
            export(new Output(VideoEdit.Preset.ORIGINAL, 0, 0, export.output().exact()), file);
        }
    }

    private void chooseName(Output out) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export video");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.setInitialFileName(Texts.name(ImageFiles.copyName(file, out.preset().extension)));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(out.preset().toString(), "*." + out.preset().extension));
        File chosen = chooser.showSaveDialog(getScene().getWindow());
        if (chosen != null) export(out, chosen.toPath());
    }

    private void stopExport() {
        closeAfterExport = false;
        if (exporting != null) exporting.cancel();
    }

    /** Rechnet im Hintergrund, mit Fortschritt in der Leiste unten. Erst das fertige Video ersetzt eine vorhandene Datei. */
    void export(Output out, Path target) {
        if (exporting != null) {
            app.workspace().toast("An export is already running.", Tone.INFO);
            return;
        }
        State state = edit.now();
        String name = Texts.name(target);
        Ffmpeg.Job job = new Ffmpeg.Job();
        exporting = job;
        stop.setVisible(true);
        save.setDisable(true);
        Activity.Task task = app.activity.start("Exporting " + name + " …");
        double seconds = Math.max(0.1, VideoEdit.fast(state, out) ? state.cuts().length() / 1000.0 : state.seconds());
        Async.run(() -> {
            Path temp = Files.createTempFile(ImageFiles.folder(target), ".gimbal-", ".tmp");
            try {
                int[] shown = {-1};
                Ffmpeg.run(VideoEdit.export(edit.info, state, out, file, temp), job, done -> {
                    int percent = (int) Math.min(99, done / seconds * 100);
                    if (percent > shown[0]) task.progress("Exporting " + name + ", " + percent + " %");
                    shown[0] = Math.max(shown[0], percent);
                });
                return Exported.of(temp, target);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(temp);
                throw e;
            }
        }, done -> exported(done, state, out, task), t -> {
            finished();
            if (t instanceof CancellationException) {
                task.failed("Stopped exporting " + name);
                return;
            }
            task.failed("Couldn't export " + name);
            app.workspace().toast("Couldn't export " + name + ": " + Texts.message(t), Tone.ERROR);
        });
    }

    private record Exported(Path temp, Path target) {
        static Exported of(Path temp, Path target) {
            return new Exported(temp, target);
        }
    }

    private void finished() {
        exporting = null;
        stop.setVisible(false);
        refresh();
    }

    private static boolean same(Path a, Path b) {
        return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
    }

    private void exported(Exported done, State state, Output out, Activity.Task task) {
        boolean own = same(done.target(), file);
        boolean close = closeAfterExport;
        if (own && !disposed) {
            disposed = true;
            pause();
            player.dispose(); // haelt sonst die Datei fest
        }
        Async.run(() -> {
            try {
                MediaFiles.replace(done.target(), done.temp());
            } finally {
                Files.deleteIfExists(done.temp());
            }
            return Files.size(done.target());
        }, bytes -> {
            String text = "Saved " + Texts.name(done.target()) + ", " + MediaUi.size(bytes);
            task.done(text);
            app.workspace().toast(text, Tone.SUCCESS);
            if (!out.preset().soundOnly() && out.preset() != VideoEdit.Preset.GIF) edit.history.saved(state);
            if (own) {
                modified.set(false);
                leave.run();
                if (close) closeTab();
                return;
            }
            finished();
            app.workspace().openFile(done.target());
        }, t -> {
            task.failed("Couldn't save " + Texts.name(done.target()));
            app.workspace().toast("Couldn't save " + Texts.name(done.target()) + ": " + Texts.message(t), Tone.ERROR);
            if (own) leave.run();
            else finished();
        });
    }

    private void closeTab() {
        List.copyOf(app.workspace().tabs()).stream().filter(t -> t instanceof dev.gimbal.ui.FileTab f && same(f.file(), file))
                .forEach(app.workspace()::closeTab);
    }

    /** Ein Video zu speichern dauert; der Tab bleibt so lange offen und schliesst sich danach selbst. */
    @Override
    public boolean confirmClose() {
        if (exporting != null) {
            if (!app.workspace().confirm("Export is running", "Closing stops the export of " + Texts.name(file) + ".", "Stop and close")) return false;
            stopExport();
            return true;
        }
        if (!modified.get()) return true;
        return switch (Dialogs.askSave(app.workspace().scene(), Texts.name(file))) {
            case DISCARD -> true;
            case CANCEL -> false;
            case SAVE -> {
                if (OVERWRITE.contains(FileTypes.extension(file))) {
                    export(new Output(VideoEdit.Preset.ORIGINAL, 0, 0, export.output().exact()), file);
                    closeAfterExport = true;
                    app.workspace().toast("Saving takes a moment, the tab closes when it's done.", Tone.INFO);
                } else {
                    setRight(exportNode);
                }
                yield false;
            }
        };
    }
}
