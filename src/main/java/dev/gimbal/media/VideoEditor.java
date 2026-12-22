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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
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
import java.util.ArrayList;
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
    private static final int PREVIEW_SIDE = 720;
    /** Vergroessert man das Video, soll man das in der Vorschau auch sehen. */
    private static final int LARGE_PREVIEW_SIDE = 1080;
    private static final double MAX_FADE = 5;
    /** So viel Stille bleibt zwischen zwei Saetzen stehen. */
    private static final double PAUSE_SECONDS = 0.35;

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
    /** Der Player ist schon freigegeben, etwa nach dem Speichern; danach darf ihn nichts mehr anfassen. */
    private boolean playerGone;

    private final Studio studio;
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
    private final ToggleButton split = MediaUi.tool(null, "fth-columns", "Before and after side by side (B)", () -> command("compare"));
    private final EnhancePanel enhance;
    private final AreaHandles areas;
    private final Button stop = MediaUi.button("Stop export", "fth-x", "Stop the running export", this::stopExport);
    private final ExportPanel export;
    private final PreviewBox preview = new PreviewBox();
    private final StylePanel style;
    private final SoundPanel sound = new SoundPanel(() -> edit().now().audio().effects(), next -> change(edit().now().with(edit().now().audio().with(next))));
    private final TitlesPanel titles;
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
        style = new StylePanel(app, new StylePanel.Subject() {
            @Override
            public Style style() {
                return edit.now().style();
            }

            @Override
            public void change(Style next, boolean amend) {
                tune(edit.now().with(next), amend);
            }

            @Override
            public void peek(Style look) {
                stage.setStyle(look == null ? edit.now().style() : look);
            }
        });
        areas = stage.setAreas(style);
        style.onAreasMoved(areas::draw);
        enhance = new EnhancePanel(edit.info, () -> edit.now().boost(), next -> tune(edit.now().with(next), false));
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
        steady.setTooltip(Ui.tooltip("Press Preview to see it. Works best with small shakes"));
        steady.setOnAction(e -> tune(edit.now().steady(steady.isSelected()), false));
        MediaUi.onSettled(fadeIn, v -> fadeChanged());
        MediaUi.onSettled(fadeOut, v -> fadeChanged());
        MediaUi.onSettled(musicVolume, v -> {
            Music m = edit.now().audio().music();
            if (!showing && m != null) change(edit.now().with(edit.now().audio().with(new Music(m.file(), Math.round(v), 0))));
        });
        track.setTitles(new VideoTrack.Titles() {
            @Override
            public void move(int title, long from, long to, boolean amend) {
                Title old = edit.now().titles().get(title);
                titles.replace(old, old.between(from, to), amend);
            }

            @Override
            public void pick(int title) {
                titles.select(edit.now().titles().get(title));
                studio.show("text");
            }

            @Override
            public int selected() {
                Title t = titles.selected();
                return t == null ? -1 : edit.now().titles().indexOf(t); // unveraenderliche Listen vertragen kein null
            }
        });
        getStyleClass().addAll("viewer", "video-editor");
        MediaUi.keepFocus(this, this::focus);
        studio = new Studio(this);
        style.addTo(studio, MediaUi.section("Video", seconds("Fade in", fadeIn), seconds("Fade out", fadeOut), steady));
        studio.gap();
        studio.page("text", "fth-type", "Text", "Titles that move (T)", titles.node());
        studio.page("sound", "fth-music", "Sound", "Clean up the sound, equalizer, music (M)", sound.node(musicSection(), Ui.label("Press Preview to hear it.", "muted", "wrap")));
        studio.page("enhance", "fth-trending-up", "Enhance", "4K and smooth motion (6)", enhance.node());
        studio.page("export", "fth-share", "Export", "Save a copy, in any format (Ctrl+Shift+S)", export.node(this::chooseName));
        studio.shownProperty().addListener((o, a, id) -> opened(id));
        VBox below = new VBox(transport(), timeline);
        VBox.setVgrow(timeline, Priority.ALWAYS);
        SplitPane panes = new SplitPane(new StackPane(stage, preview), below);
        panes.setOrientation(javafx.geometry.Orientation.VERTICAL);
        panes.setDividerPositions(0.7);
        panes.getStyleClass().add("content-split");
        setCenter(panes);
        top();
        refresh();
        moved();
        studio.show(StylePanel.LOOKS);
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
        return MediaUi.section("Music", musicName, MediaUi.button("Choose music …", "fth-music", "Play a sound file under the whole video", this::chooseMusic),
                MediaUi.slider("Music volume", musicVolume, -12, v -> Math.round(v) + " dB"), noMusic);
    }

    /** Je nach Seite laesst sich im Bild etwas anderes anfassen. */
    private void opened(String id) {
        boolean colors = StylePanel.LIGHT.equals(id) || StylePanel.COLOR.equals(id);
        stage.setWatcher(colors ? style::histogram : null);
        areas.setActive(StylePanel.AREAS.equals(id));
        stage.setTitleMover("text".equals(id) ? titles : null);
        if (StylePanel.LOOKS.equals(id) || StylePanel.LIGHT.equals(id)) loadStill();
        focus();
    }

    private void top() {
        save.getStyleClass().remove("flat");
        save.getStyleClass().add("primary");
        stop.managedProperty().bind(stop.visibleProperty());
        stop.setVisible(false);
        Label about = Ui.label(edit.info.width() + " × " + edit.info.height() + "   ·   " + Math.round(edit.info.fps()) + " fps", "muted");
        HBox middle = new HBox(4, undo, redo, MediaUi.separator(), MediaUi.compare(stage::compare), split, MediaUi.separator(),
                MediaUi.button("Preview", "fth-film", "Calculate the next " + Math.round(PREVIEW_SECONDS) + " seconds as they will be exported (P)", () -> command("preview")));
        middle.setAlignment(Pos.CENTER);
        studio.top(about, middle, stop, MediaUi.button("Cancel", null, "Stop editing", this::cancel), save);
    }

    /** Abspielen in der Mitte, Schneiden links, Bild und Ton rechts. */
    private Node transport() {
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
            if (showing || speed.getValue() == null) return;
            if (!timeline.hasSelection()) {
                change(edit.now().faster(speed.getValue()));
                return;
            }
            // Mit Auswahl: nur sie, etwa als Zeitlupe; die Grenzen gelten in der Quelle und bleiben beim Schneiden, wo sie sind
            CutList cuts = edit.now().cuts();
            change(edit.now().paced(cuts.source(timeline.selectionFrom()), cuts.source(timeline.selectionTo()), speed.getValue()));
            app.workspace().toast(Double.compare(speed.getValue(), 1) == 0 ? "The selection plays at normal speed again"
                    : "The selection plays at " + speed.getConverter().toString(speed.getValue()), Tone.INFO);
        });
        volume.setPrefWidth(90);
        Ui.steps(volume, 1, 0);
        volume.setFocusTraversable(false);
        volume.setAccessibleText("Volume");
        volume.setTooltip(Ui.tooltip("Volume, the middle leaves it as it is"));
        MediaUi.onSettled(volume, v -> soundChanged());
        mute.setDisable(!edit.info.sound());
        volume.setDisable(!edit.info.sound());
        HBox left = new HBox(4, cut, keep, MediaUi.button("Cut pauses", "fth-mic-off", "Cut out every moment in which nobody speaks", this::cutPauses));
        HBox right = new HBox(4, cropping, cropOptions, Ui.iconButton("fth-rotate-cw", "Rotate", () -> change(edit.now().turned())), insets(), speed, mute, volume,
                Ui.iconButton("fth-camera", "Save this frame as an image", this::saveFrame));
        return Studio.transport(left, play, time, this::command, right);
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
        stage.detach();
        if (!playerGone) player.dispose();
        playerGone = true;
    }

    private void moved() {
        cut.setDisable(!timeline.hasSelection());
        keep.setDisable(!timeline.hasSelection());
        // Mit Auswahl gilt das Tempo nur fuer sie
        State now = edit.now();
        boolean was = showing;
        showing = true;
        speed.setValue(timeline.hasSelection() ? now.factorAt(now.cuts().source(timeline.selectionFrom())) : now.speed());
        showing = was;
        speed.getTooltip().setText(timeline.hasSelection() ? "Speed of the selection" : "Speed");
        String selection = timeline.hasSelection() ? "   ·   selected " + clock(timeline.selectionTo() - timeline.selectionFrom()) : "";
        time.setText(clock(timeline.cursor()) + " / " + clock(edit.length()) + selection);
        if (!playing) seek(edit.now().cuts().source(timeline.cursor()));
        showLayers();
    }

    /** Titel und Blenden an der Abspielstelle. */
    private void showLayers() {
        State s = edit.now();
        long source = s.cuts().source(timeline.cursor());
        stage.setTitles(s.titles().stream().filter(t -> t.shows(source)).map(t -> new VideoStage.Shown(t, pose(s, t))).toList());
        stage.setInsets(s.insets().stream().filter(i -> i.shows(source)).toList());
        double at = s.outSeconds(timeline.cursor());
        double in = s.fade().in() > 0 ? 1 - at / s.fade().in() : 0;
        double out = s.fade().out() > 0 ? 1 - (s.seconds() - at) / s.fade().out() : 0;
        // Im Stand soll man auch am Anfang sehen, was man tut
        stage.setDark(playing ? Grade.clamp(Math.max(in, out)) : 0);
    }

    /** Im Stand steht jeder Text fertig da, sonst koennte man ihn am Anfang nicht sehen. */
    private Title.Pose pose(State s, Title t) {
        if (!playing) return new Title.Pose(1, 0, 0);
        double from = s.outSeconds(s.cuts().position(t.from()));
        double to = s.outSeconds(s.cuts().position(t.to()));
        return t.pose(s.outSeconds(timeline.cursor()) - from, to - from);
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
        if (!playerGone) {
            player.setRate(s.speed() * s.factorAt(s.cuts().source(timeline.cursor())));
            player.setMute(audio.muted());
            player.setVolume(Math.min(1, Math.pow(10, audio.decibels() / 20)));
        }
        stage.show(s.crop(), s.turns());
        stage.setStyle(s.style());
        style.follow();
        sound.follow();
        titles.follow();
        enhance.follow();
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
        timeline.redraw();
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
        if (!playerGone) player.seek(Duration.millis(source));
    }

    private long end() {
        return timeline.hasSelection() ? timeline.selectionTo() : edit.length();
    }

    private void play() {
        if (playerGone) return;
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
        if (!playerGone) player.pause();
        play.setGraphic(Ui.icon("fth-play"));
    }

    /** Laeuft die Vorschau in eine herausgeschnittene Stelle, springt sie zum naechsten Stueck. */
    private void following(long now) {
        if (playerGone) {
            follow.stop();
            return;
        }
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
        // Teile mit eigenem Tempo: die Vorschau laeuft dort schneller oder langsamer
        double rate = edit.now().speed() * edit.now().factorAt(source);
        if (Double.compare(player.getRate(), rate) != 0) player.setRate(rate);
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
            case "adjust", StylePanel.LOOKS -> studio.toggle(StylePanel.LOOKS);
            case StylePanel.LIGHT, StylePanel.COLOR, StylePanel.EFFECTS, StylePanel.AREAS, "text", "sound", "enhance" -> studio.toggle(command);
            case "compare" -> {
                split.setSelected(!stage.split());
                stage.setSplit(split.isSelected());
                focus();
            }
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
            case "saveAs" -> studio.toggle("export");
            default -> { } // Befehle fuer Bilder und Ton
        }
    }

    /** Schneidet Pausen heraus, wie es fuer Vortraege und Vlogs ueblich ist. Gemessen wird am Ton der Zeitleiste. */
    private void cutPauses() {
        AudioEdit heard = track.sound();
        if (heard == null) {
            app.workspace().toast(edit.info.sound() ? "The sound is still loading, try again in a moment." : "This video has no sound.", Tone.INFO);
            return;
        }
        State before = edit.now();
        double perMilli = heard.sound.rate() / 1000.0;
        AudioEdit.State same = heard.now().with(before.cuts().scaled(perMilli));
        Async.run(() -> AudioEdit.shortenPauses(heard.sound, same, PAUSE_SECONDS).scaled(1 / perMilli), cuts -> {
            long saved = before.cuts().length() - cuts.length();
            if (edit.now() != before) return; // inzwischen weitergearbeitet
            if (saved > 0) change(before.with(cuts));
            app.workspace().toast(saved > 0 ? "Cut out " + clock(saved) + " of silence." : "No pauses found.", Tone.INFO);
        });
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

    /** Knopf fuer Bild im Bild: ein Video dazu, und fuer jedes da ist Ecke, Groesse und Entfernen. */
    private Node insets() {
        javafx.scene.control.MenuButton b = new javafx.scene.control.MenuButton(null, Ui.icon("fth-copy"));
        b.setTooltip(Ui.tooltip("Picture in picture"));
        b.setAccessibleText("Picture in picture");
        b.getStyleClass().add("icon-button");
        b.setFocusTraversable(false);
        b.setOnShowing(e -> {
            List<javafx.scene.control.MenuItem> items = new ArrayList<>();
            items.add(Ui.menuItem("Add a video …", "fth-plus", this::chooseInset));
            String[] corners = {"Top left", "Top right", "Bottom left", "Bottom right"};
            for (VideoEdit.Inset i : edit.now().insets()) {
                javafx.scene.control.Menu m = new javafx.scene.control.Menu(Texts.name(i.file()));
                for (int c = 0; c < corners.length; c++) {
                    int where = c;
                    javafx.scene.control.MenuItem corner = Ui.menuItem(corners[c], c == i.corner() ? "fth-check" : null, () -> change(edit.now().inset(i, i.at(where))));
                    m.getItems().add(corner);
                }
                m.getItems().add(new javafx.scene.control.SeparatorMenuItem());
                for (double share : new double[]{0.25, 0.35, 0.5}) {
                    m.getItems().add(Ui.menuItem(Math.round(share * 100) + " % wide", Double.compare(share, i.width()) == 0 ? "fth-check" : null,
                            () -> change(edit.now().inset(i, i.sized(share)))));
                }
                m.getItems().add(new javafx.scene.control.SeparatorMenuItem());
                m.getItems().add(Ui.menuItem("Remove", "fth-x", () -> change(edit.now().inset(i, null))));
                items.add(m);
            }
            b.getItems().setAll(items);
        });
        b.getItems().add(Ui.menuItem("Add a video …", "fth-plus", this::chooseInset));
        return b;
    }

    private void chooseInset() {
        if (getScene() == null) return; // der Editor ist schon zu
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose a video to show in the picture");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Videos", FileTypes.videoPatterns()));
        File chosen = dev.gimbal.ui.Native.open(chooser, getScene().getWindow());
        if (chosen != null) addInset(chosen.toPath());
    }

    /** Legt ein Video ins Bild: ueber die Auswahl, sonst ab dem Cursor so lange, wie es dauert. Unten rechts, gut ein Drittel breit. */
    public void addInset(Path chosen) {
        Async.run(() -> Ffmpeg.probe(chosen), info -> {
            if (!info.video()) {
                app.workspace().toast("There is no picture in " + Texts.name(chosen), Tone.WARNING);
                return;
            }
            State s = edit.now();
            long from = timeline.hasSelection() ? timeline.selectionFrom() : timeline.cursor();
            long to = timeline.hasSelection() ? timeline.selectionTo() : Math.min(edit.length(), from + Math.round(info.seconds() * 1000));
            if (to <= from) to = edit.length();
            change(s.inset(null, new VideoEdit.Inset(chosen, s.cuts().source(from), s.cuts().source(to), 3, 0.35)));
            app.workspace().toast(Texts.name(chosen) + " shows in the bottom right corner", Tone.INFO);
        }, t -> app.workspace().toast("Can't use " + Texts.name(chosen) + ": " + Texts.message(t), Tone.ERROR));
    }

    private void chooseMusic() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose music");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Sound files", FileTypes.soundPatterns()));
        File chosen = dev.gimbal.ui.Native.open(chooser, getScene().getWindow());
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
                MediaFiles.run(VideoPlan.export(edit.info, part, new Output(MediaFormat.MP4, 0, s.boost().side() > 0 ? LARGE_PREVIEW_SIDE : PREVIEW_SIDE, true), file, made, Gpu.powers()), job, done -> { });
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
            studio.show("export");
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
        File chosen = dev.gimbal.ui.Native.save(chooser, getScene().getWindow());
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
                MediaFiles.run(VideoPlan.export(edit.info, state, out, file, temp, Gpu.powers()), job, done -> {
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
            stage.detach();
            player.dispose(); // haelt sonst die Datei fest
            playerGone = true;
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
                    studio.show("export");
                }
                yield false;
            }
        };
    }
}
