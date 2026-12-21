package dev.gimbal.media;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.VideoEdit.Audio;
import dev.gimbal.media.VideoEdit.Fade;
import dev.gimbal.media.VideoEdit.Music;
import dev.gimbal.media.VideoEdit.State;
import dev.gimbal.media.VideoPlan.Output;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import javafx.util.StringConverter;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;

/** Die Oberflaeche zum Bearbeiten von Videos: oben die Vorschau, darunter Zeitleiste und Werkzeuge. */
public final class VideoEditor extends BorderPane implements MediaEditor {
    private static final double SKIP_MILLIS = 5000;
    private static final double MAX_VOLUME = 30;
    /** Springt die Vorschau, meldet JavaFX noch kurz die alte Stelle; so lange zaehlt das Ziel. */
    private static final long SEEK_NANOS = 500_000_000L;
    /** So lang ist das Stueck, das "Preview" rechnet, in Sekunden des fertigen Videos. */
    private static final double PREVIEW_SECONDS = 10;
    private static final Output PREVIEW = new Output(MediaFormat.MP4, 0, 720, true);
    private static final double MAX_FADE = 5;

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
    /** Die laufende Rechnung fuer "Preview"; null = keine. */
    private Ffmpeg.Job previewing;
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
    private final PreviewBox preview = new PreviewBox();
    private final StylePanel style;
    private final Node styleNode;
    private final SoundPanel sound = new SoundPanel(() -> edit().now().audio().effects(), next -> change(edit().now().with(edit().now().audio().with(next))));
    private final Node soundNode;
    private final TitlesPanel titles;
    private final Node titlesNode;
    private final CheckBox steady = new CheckBox("Steady a shaky recording");
    private final Slider fadeIn = new Slider(0, MAX_FADE, 0);
    private final Slider fadeOut = new Slider(0, MAX_FADE, 0);
    private final Slider musicVolume = new Slider(-MAX_VOLUME, 10, -12);
    private final Label musicName = Ui.label("", "muted", "wrap");
    private final Button noMusic = MediaUi.button("Remove music", null, "Leave the music out", () -> change(edit().now().with(edit().now().audio().with((Music) null))));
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
        track = new VideoTrack(edit, previews());
        timeline = new WaveView(track, app.themes, this::moved);
        track.load(file, timeline::repaint);
        export = new ExportPanel(edit, file);
        exportNode = export.node(this::chooseName);
        style = new StylePanel(app, new StylePanel.Subject() {
            @Override
            public Style style() {
                return edit.now().style();
            }

            @Override
            public void change(Style next, boolean amend) {
                tune(edit.now().with(next), amend);
            }
        });
        styleNode = style.node(MediaUi.section("Video", true, steady, seconds("Fade in", fadeIn), seconds("Fade out", fadeOut)));
        titles = new TitlesPanel(new TitlesPanel.Subject() {
            @Override
            public State state() {
                return edit.now();
            }

            @Override
            public void change(State next, boolean amend) {
                tune(next, amend);
            }

            @Override
            public long position() {
                return edit.now().cuts().source(timeline.cursor());
            }
        });
        titlesNode = titles.node();
        soundNode = sound.node(musicSection(), Ui.label("Press Preview to hear it.", "muted", "wrap"));
        steady.setTooltip(Ui.tooltip("Press Preview to see it. Works best with small shakes"));
        steady.setOnAction(e -> tune(edit.now().steady(steady.isSelected()), false));
        MediaUi.onSettled(fadeIn, v -> fadeChanged());
        MediaUi.onSettled(fadeOut, v -> fadeChanged());
        MediaUi.onSettled(musicVolume, v -> {
            Music m = edit.now().audio().music();
            if (!showing && m != null) change(edit.now().with(edit.now().audio().with(new Music(m.file(), Math.round(v), 0))));
        });
        getStyleClass().addAll("viewer", "video-editor");
        SplitPane split = new SplitPane(new StackPane(stage, preview), timeline);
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

    private static Node seconds(String name, Slider slider) {
        return MediaUi.slider(name, slider, 0, v -> String.format(Locale.ROOT, "%.1f s", v));
    }

    private Node musicSection() {
        noMusic.managedProperty().bind(noMusic.visibleProperty());
        return MediaUi.section("Music", true, musicName, MediaUi.button("Choose music …", "fth-music", "Play a sound file under the whole video", this::chooseMusic),
                MediaUi.slider("Music volume", musicVolume, -12, v -> Math.round(v) + " dB"), noMusic);
    }

    private Node bar() {
        cropOptions.setAlignment(Pos.CENTER_LEFT);
        cropOptions.setVisible(false);
        cropOptions.managedProperty().bind(cropOptions.visibleProperty());
        ratio.setOnAction(e -> stage.setRatio(ratio.getValue().value()));
        speed.getItems().setAll(VideoEdit.MIN_SPEED, 0.5, 1.0, 1.25, 1.5, 2.0, 3.0, VideoEdit.MAX_SPEED);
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
        MediaUi.onSettled(volume, v -> soundChanged());
        mute.setDisable(!edit.info.sound());
        volume.setDisable(!edit.info.sound());
        save.getStyleClass().remove("flat");
        save.getStyleClass().add("primary");
        stop.managedProperty().bind(stop.visibleProperty());
        stop.setVisible(false);
        FlowPane bar = new FlowPane(4, 4, play, time, MediaUi.separator(), cut, keep, MediaUi.separator(), cropping, cropOptions,
                Ui.iconButton("fth-rotate-cw", "Rotate", () -> change(edit.now().turned())), speed, mute, volume,
                Ui.iconButton("fth-camera", "Save this frame as an image", this::saveFrame), MediaUi.separator(),
                MediaUi.button("Adjust", "fth-sliders", "Looks, light, colors and fades (C)", () -> command("adjust")),
                MediaUi.button("Text", "fth-type", "Show text in the video (T)", () -> command("text")),
                MediaUi.button("Sound", "fth-music", "Clean up the sound, equalizer, music (M)", () -> command("sound")),
                MediaUi.compare(stage::compare),
                MediaUi.button("Preview", "fth-film", "Calculate the next " + Math.round(PREVIEW_SECONDS) + " seconds as they will be exported (P)", () -> command("preview")),
                MediaUi.separator(), undo, redo, MediaUi.separator(), stop,
                MediaUi.button("Cancel", null, "Stop editing", this::cancel), save,
                MediaUi.button("Export …", null, "Save a copy, in any format (Ctrl+Shift+S)", () -> command("saveAs")));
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
        if (previewing != null) previewing.cancel();
        preview.close();
        track.cancel();
        player.dispose();
    }

    private void moved() {
        cut.setDisable(!timeline.hasSelection());
        keep.setDisable(!timeline.hasSelection());
        String selection = timeline.hasSelection() ? "   ·   selected " + clock(timeline.selectionTo() - timeline.selectionFrom()) : "";
        time.setText(clock(timeline.cursor()) + " / " + clock(edit.length()) + selection);
        if (!playing) seek(edit.now().cuts().source(timeline.cursor()));
        showLayers();
    }

    /** Titel und Blenden an der Abspielstelle. */
    private void showLayers() {
        State s = edit.now();
        long source = s.cuts().source(timeline.cursor());
        stage.setTitles(s.titles().stream().filter(t -> t.shows(source)).toList());
        double at = timeline.cursor() / 1000.0 / s.speed();
        double in = s.fade().in() > 0 ? 1 - at / s.fade().in() : 0;
        double out = s.fade().out() > 0 ? 1 - (s.seconds() - at) / s.fade().out() : 0;
        // Im Stand soll man auch am Anfang sehen, was man tut
        stage.setDark(playing ? Grade.clamp(Math.max(in, out)) : 0);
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
        Audio audio = s.audio();
        volume.setValue(audio.decibels());
        mute.setSelected(audio.muted());
        steady.setSelected(s.steady());
        fadeIn.setValue(s.fade().in());
        fadeOut.setValue(s.fade().out());
        if (audio.music() != null) musicVolume.setValue(audio.music().decibels());
        musicVolume.setDisable(audio.music() == null);
        noMusic.setVisible(audio.music() != null);
        musicName.setText(audio.music() == null ? "No music" : Texts.name(audio.music().file()));
        showing = false;
        player.setRate(s.speed());
        player.setMute(audio.muted());
        player.setVolume(Math.min(1, Math.pow(10, audio.decibels() / 20)));
        stage.show(s.crop(), s.turns());
        stage.setGrade(s.style().grade());
        style.follow();
        sound.follow();
        titles.follow();
        export.refresh();
    }

    private void change(State next) {
        pause();
        long before = edit.length();
        edit.set(next);
        shown(before);
    }

    /** Wie {@link #change}, aber das Video laeuft weiter: Am Schnitt aendert sich nichts. */
    private void tune(State next, boolean amend) {
        edit.set(next, amend);
        refresh();
        showLayers();
    }

    private void fadeChanged() {
        if (!showing) tune(edit.now().with(new Fade(Math.round(fadeIn.getValue() * 10) / 10.0, Math.round(fadeOut.getValue() * 10) / 10.0)), false);
    }

    /** Ein anderer Stand gilt: alles nachziehen. */
    private void shown(long lengthBefore) {
        refresh();
        timeline.changed(lengthBefore != edit.length());
        moved();
    }

    private void soundChanged() {
        if (!showing) change(edit.now().with(edit.now().audio().mute(mute.isSelected()).louder(Math.round(volume.getValue() * 10) / 10.0)));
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
            case "adjust" -> panel(styleNode);
            case "text" -> panel(titlesNode);
            case "sound" -> panel(soundNode);
            case "preview" -> {
                if (preview.open()) preview.close();
                else calculatePreview();
            }
            case "cancel" -> {
                if (preview.open()) {
                    preview.close();
                } else if (cropping.isSelected()) {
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
            case "saveAs" -> panel(exportNode);
            default -> { } // Befehle fuer Bilder und Ton
        }
    }

    /** Oeffnet ein Feld rechts, ein zweiter Klick schliesst es wieder. */
    private void panel(Node node) {
        setRight(getRight() == node ? null : node);
        boolean colors = getRight() == styleNode;
        stage.setWatcher(colors ? style::histogram : null);
        if (colors) loadStill();
        focus();
    }

    /** Das Bild an der Abspielstelle, ohne Farben, fuer die kleinen Vorschauen der Looks. */
    private void loadStill() {
        State plain = edit.now().with(Style.NONE).with(List.<Title>of());
        long at = timeline.cursor();
        Async.run(() -> {
            Path png = MediaFiles.temp(previews(), ".png");
            try {
                MediaFiles.run(VideoPlan.still(edit.info, plain, at, file, png), new Ffmpeg.Job(), x -> { });
                return ImageIO.read(png.toFile());
            } finally {
                Files.deleteIfExists(png);
            }
        }, image -> {
            if (image != null) style.picture(image);
        });
    }

    private Path previews() {
        return app.dirs.root().resolve("preview");
    }

    private void chooseMusic() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose music");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Sound files", FileTypes.soundPatterns()));
        File chosen = chooser.showOpenDialog(getScene().getWindow());
        if (chosen != null) setMusic(chosen.toPath());
    }

    /** Legt Musik unter das Video, wenn in der Datei welche ist. */
    public void setMusic(Path chosen) {
        Async.run(() -> Ffmpeg.probe(chosen), info -> {
            if (info.sound()) change(edit.now().with(edit.now().audio().with(new Music(chosen, Math.round(musicVolume.getValue()), 0))));
            else app.workspace().toast("There is no sound in " + Texts.name(chosen), Tone.WARNING);
        }, t -> app.workspace().toast("Can't use " + Texts.name(chosen) + ": " + Texts.message(t), Tone.ERROR));
    }

    /** Rechnet ein Stueck genau wie beim Export; ruhiges Bild, Klang und Musik gibt es nur so vorab. */
    private void calculatePreview() {
        if (previewing != null) return;
        pause();
        State s = edit.now();
        long length = Math.round(PREVIEW_SECONDS * 1000 * s.speed());
        long from = Math.max(0, Math.min(timeline.cursor(), edit.length() - Math.min(edit.length(), 1000)));
        State part = s.window(from, Math.min(edit.length(), from + length));
        Ffmpeg.Job job = new Ffmpeg.Job();
        previewing = job;
        Activity.Task task = app.activity.start("Calculating a preview …");
        Async.run(() -> {
            Path made = MediaFiles.temp(previews(), ".mp4");
            try {
                MediaFiles.run(VideoPlan.export(edit.info, part, PREVIEW, file, made), job, done -> { });
                return made;
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(made);
                throw e;
            }
        }, made -> {
            previewing = null;
            task.done("The preview is ready");
            if (disposed) MediaFiles.discard(made);
            else preview.play(made);
        }, t -> {
            previewing = null;
            task.failed("Couldn't calculate the preview");
            if (!disposed) app.workspace().toast("Couldn't calculate the preview: " + Texts.message(t), Tone.ERROR);
        });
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
        long at = timeline.cursor();
        Path target = ImageFiles.freeName(file, "-frame", "png");
        Async.run(() -> {
            MediaFiles.run(VideoPlan.still(edit.info, s, at, file, target), new Ffmpeg.Job(), x -> { });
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
        if (own() == null) {
            setRight(exportNode);
            return;
        }
        String kept = Trash.available() ? "The original goes to the recycle bin." : "There is no recycle bin here, the original will be gone.";
        String tracks = edit.info.sounds().size() > 1 ? " Only the first sound track is kept." : "";
        if (app.workspace().confirm("Save video", "Overwrite " + Texts.name(file) + "? " + kept + tracks, "Overwrite")) export(overwriting(), file);
    }

    /** Das Format der Datei selbst; null, wenn Gimbal es nur lesen kann. */
    private MediaFormat own() {
        MediaFormat f = MediaFormat.of(FileTypes.extension(file));
        return f != null && f.video() ? f : null;
    }

    private Output overwriting() {
        return new Output(own(), 0, 0, export.output().exact());
    }

    private void chooseName(Output out) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export video");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.setInitialFileName(Texts.name(ImageFiles.copyName(file, out.format().extension)));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(out.format().toString(), "*." + out.format().extension));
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
        double seconds = Math.max(0.1, VideoPlan.fast(edit.info, state, out) ? state.cuts().length() / 1000.0 : state.seconds());
        Async.run(() -> {
            Path temp = Files.createTempFile(ImageFiles.folder(target), ".gimbal-", ".tmp");
            try {
                int[] shown = {-1};
                MediaFiles.run(VideoPlan.export(edit.info, state, out, file, temp), job, done -> {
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
            if (out.format().video()) edit.history.saved(state);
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
                if (own() != null) {
                    export(overwriting(), file);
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
