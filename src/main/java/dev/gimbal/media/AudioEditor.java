package dev.gimbal.media;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.AudioEdit.State;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Die Oberflaeche zum Bearbeiten von Tonaufnahmen: Wellenform, darunter die Werkzeuge. */
public final class AudioEditor extends BorderPane implements MediaEditor {
    private static final double SKIP_SECONDS = 5;
    /** Laenge einer Blende, wenn nichts ausgewaehlt ist. */
    private static final int FADE_SECONDS = 2;
    /** Laengere Pausen kuerzt "Shorten pauses" auf dieses Mass. */
    private static final double PAUSE_SECONDS = 0.7;
    private static final double MAX_VOLUME = 30;

    private final AppContext app;
    private final Path file;
    private final Runnable leave;
    private final AudioEdit edit;
    private final WaveView wave;
    private final AudioPlayer player;
    private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper();
    private boolean measuring;
    /** Klang oder Tempo werden gerade gerechnet; so lange laesst sich nichts anderes aendern. */
    private boolean calculating;
    private final SoundPanel sound = new SoundPanel(() -> edit().now().effects(), next -> go(edit().now().with(next)));
    private final Slider speed = new Slider(0.5, 2, 1);
    private final Studio studio;
    private boolean showing;
    private final AnimationTimer follow = new AnimationTimer() {
        @Override
        public void handle(long now) {
            following();
        }
    };

    private final Button play = Ui.iconButton("fth-play", "Play or pause (Space)", () -> command("play"));
    private final Label time = Ui.label("", "muted");
    private final Slider volume = new Slider(-MAX_VOLUME, MAX_VOLUME, 0);
    private final Label decibels = Ui.label(db(0), "slider-value");
    private final Button undo = Ui.iconButton("fth-corner-up-left", "Undo (Ctrl+Z)", () -> command("undo"));
    private final Button redo = Ui.iconButton("fth-corner-up-right", "Redo (Ctrl+Y)", () -> command("redo"));
    private final Button cut = MediaUi.button("Delete", "fth-scissors", "Cut the selection out (Del)", () -> command("delete"));
    private final Button keep = MediaUi.button("Keep only", "fth-crop", "Keep the selection, drop the rest", this::keepSelection);
    private final Button parts = MediaUi.button("Save parts …", null, "One file per part between the split marks", this::saveParts);
    private final Button save = MediaUi.button("Save", "fth-save", "Save (Ctrl+S)", this::save);

    /** Die Aufnahme fuer die Zeitleiste. */
    private record Track(AudioEdit edit) implements WaveView.Model {
        @Override
        public long length() {
            return edit.length();
        }

        @Override
        public List<Long> joints() {
            return edit.now().cuts().joints();
        }

        @Override
        public List<Long> splits() {
            return edit.splitPositions();
        }

        @Override
        public double second() {
            return edit.heard().rate();
        }

        @Override
        public WaveView.Peaks peaks() {
            Take take = edit.take();
            return (from, length, width) -> WaveView.peaks(take, from, length, width);
        }
    }

    /** Eine gelesene Aufnahme, bereit zum Bearbeiten. */
    public static final class Recording {
        private final Sound sound;

        private Recording(Sound sound) {
            this.sound = sound;
        }
    }

    /** Liest die Datei. Blockiert. @param temp Ordner fuer Zwischendateien */
    public static Recording read(Path file, Path temp) throws IOException {
        Sound sound = MediaFiles.readSound(file, temp);
        if (sound.frames() == 0) throw new IOException("The recording is empty");
        return new Recording(sound);
    }

    /** @param leave beendet die Bearbeitung; der Betrachter zeigt dann wieder die Datei */
    public AudioEditor(AppContext app, Path file, Recording recording, Runnable leave) {
        this.app = app;
        this.file = file;
        this.leave = leave;
        edit = new AudioEdit(recording.sound);
        wave = new WaveView(new Track(edit), app.themes, this::moved);
        player = new AudioPlayer(reason -> Platform.runLater(() -> app.workspace().toast(reason, Tone.WARNING)));
        getStyleClass().addAll("viewer", "audio-editor");
        studio = new Studio(this);
        setCenter(wave);
        setBottom(bar());
        volume.valueProperty().addListener((o, a, v) -> decibels.setText(db(v.doubleValue())));
        MediaUi.onSettled(volume, this::setVolume);
        MediaUi.onSettled(speed, this::setSpeed);
        studio.page("sound", "fth-sliders", "Sound", "Clean up the sound, equalizer, effects, speed (M)",
                sound.node(MediaUi.section("Tempo", MediaUi.slider("Speed", speed, 1, v -> String.format(Locale.ROOT, "%.2f×", v)))));
        HBox middle = new HBox(4, undo, redo);
        studio.top(Ui.label(Math.round(edit.sound.rate() / 100) / 10.0 + " kHz   ·   " + (edit.sound.channels() == 1 ? "mono" : edit.sound.channels() == 2 ? "stereo" : edit.sound.channels() + " channels"), "muted"),
                middle, MediaUi.button("Cancel", null, "Stop editing", this::cancel), MediaUi.button("Save as …", null, "Save a copy (Ctrl+Shift+S)", this::chooseName), save);
        refresh();
        moved();
        studio.show("sound");
    }

    /** Fuer Felder, deren Aktionen schon vor dem Konstruktor feststehen. */
    private AudioEdit edit() {
        return edit;
    }

    private Node bar() {
        volume.setPrefWidth(110);
        volume.setFocusTraversable(false);
        volume.setAccessibleText("Volume");
        save.getStyleClass().remove("flat");
        save.getStyleClass().add("primary");
        play.getStyleClass().add("studio-play");
        HBox left = new HBox(4, cut, keep,
                MediaUi.button("Fade in", "fth-trending-up", "The selection, otherwise the first " + FADE_SECONDS + " seconds", () -> fade(true)),
                MediaUi.button("Fade out", "fth-trending-down", "The selection, otherwise the last " + FADE_SECONDS + " seconds", () -> fade(false)),
                MediaUi.button("Split", "fth-columns", "Set or remove a split mark here (S)", () -> command("split")), parts);
        HBox middle = new HBox(8, Ui.iconButton("fth-rewind", "Back 5 seconds (J)", () -> command("back")), play,
                Ui.iconButton("fth-fast-forward", "Forward 5 seconds (L)", () -> command("forward")), time);
        HBox right = new HBox(6, Ui.icon("fth-volume-2"), volume, decibels,
                MediaUi.button("Normalize", "fth-bar-chart-2", "Bring the recording to a usual loudness", this::normalize),
                MediaUi.button("Shorten pauses", "fth-minimize-2", "Cut long silence down to " + PAUSE_SECONDS + " seconds", this::shortenPauses));
        FlowPane bar = new FlowPane(18, 4, left, middle, right);
        for (HBox b : new HBox[]{left, middle, right}) b.setAlignment(Pos.CENTER_LEFT);
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().addAll("viewer-bar", "media-bar", "studio-transport");
        return bar;
    }

    // ---------------------------------------------------------------- Zustand

    @Override
    public ReadOnlyBooleanProperty modifiedProperty() {
        return modified.getReadOnlyProperty();
    }

    @Override
    public void focus() {
        wave.requestFocus();
    }

    @Override
    public void dispose() {
        pause();
    }

    private double seconds(long frames) {
        return frames / (double) edit.heard().rate();
    }

    private long frames(double seconds) {
        return Math.round(seconds * edit.heard().rate());
    }

    static String clock(double seconds) {
        long tenths = Math.round(seconds * 10);
        return String.format(Locale.ROOT, "%d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10);
    }

    private static String db(double value) {
        return String.format(Locale.ROOT, "%+.1f dB", value);
    }

    private void moved() {
        cut.setDisable(!wave.hasSelection());
        keep.setDisable(!wave.hasSelection());
        String selection = wave.hasSelection() ? "   ·   selected " + clock(seconds(wave.selectionTo() - wave.selectionFrom())) : "";
        time.setText(clock(seconds(wave.cursor())) + " / " + clock(seconds(edit.length())) + selection);
    }

    private void refresh() {
        modified.set(edit.history.modified());
        save.setDisable(!modified.get());
        undo.setDisable(!edit.history.canUndo());
        redo.setDisable(!edit.history.canRedo());
        parts.setDisable(edit.splitPositions().isEmpty());
        showing = true;
        volume.setValue(edit.now().decibels());
        speed.setValue(edit.now().speed());
        showing = false;
        sound.follow();
    }

    /** Fuehrt eine Aenderung aus und zeigt das Ergebnis; das Abspielen haelt dabei an. */
    private void change(Runnable work) {
        pause();
        long before = edit.length();
        work.run();
        refresh();
        wave.changed(before != edit.length());
        moved();
    }

    /** Ein neuer Stand mit anderem Klang oder Tempo. */
    private void go(State next) {
        if (!next.equals(edit.now())) go(next, () -> edit.history.push(next));
    }

    /** Wechselt zu einem Stand; passt die gerechnete Aufnahme nicht dazu, entsteht im Hintergrund erst eine neue. */
    private void go(State next, Runnable work) {
        if (calculating) return;
        if (edit.fits(next)) {
            change(work);
            return;
        }
        if (!Ffmpeg.available()) {
            refresh();
            app.workspace().toast(Ffmpeg.MISSING, Tone.INFO);
            return;
        }
        pause();
        calculating = true;
        setDisable(true);
        Activity.Task task = app.activity.start("Calculating the sound …");
        Async.run(() -> MediaFiles.effects(file, edit.sound, next, edit.frames(next.speed()), app.dirs.root().resolve("preview")), made -> {
            task.done("The sound is ready");
            calculated();
            edit.hear(made, next);
            change(work);
        }, t -> {
            task.failed("Couldn't change the sound");
            calculated();
            refresh();
            app.workspace().toast("Couldn't change the sound: " + Texts.message(t), Tone.ERROR);
        });
    }

    private void calculated() {
        calculating = false;
        setDisable(false);
        focus();
    }

    private void setSpeed(double factor) {
        double rounded = Math.round(factor * 20) / 20.0;
        if (!showing && Double.compare(rounded, edit.now().speed()) != 0) go(edit.now().faster(rounded, edit.frames(rounded)));
    }

    // ---------------------------------------------------------------- Abspielen

    private void following() {
        long at = player.position();
        if (at < 0) {
            pause();
            return;
        }
        wave.follow(at);
        moved();
    }

    private void showPlaying(boolean on) {
        play.setGraphic(Ui.icon(on ? "fth-pause" : "fth-play"));
    }

    private void pause() {
        player.stop();
        follow.stop();
        showPlaying(false);
    }

    /** Spielt die Auswahl, sonst ab der Stelle; am Ende geht es von vorn los. */
    private void play() {
        boolean selected = wave.hasSelection();
        long start = selected ? wave.selectionFrom() : 0;
        long end = selected ? wave.selectionTo() : edit.length();
        long from = wave.cursor() < start || wave.cursor() >= end ? start : wave.cursor();
        player.play(edit.take(), edit.heard().format(), from, end);
        showPlaying(true);
        follow.start();
    }

    private void skip(double seconds) {
        boolean on = player.playing();
        pause();
        wave.setCursor(wave.cursor() + frames(seconds));
        moved();
        if (on) play();
    }

    // ---------------------------------------------------------------- Befehle

    @Override
    public void command(String command) {
        if (calculating) return;
        switch (command) {
            case "play" -> {
                if (player.playing()) pause();
                else play();
            }
            case "pause" -> pause();
            case "back" -> skip(-SKIP_SECONDS);
            case "forward" -> skip(SKIP_SECONDS);
            case "start" -> wave.selectFromCursor();
            case "end" -> wave.selectToCursor();
            case "cancel" -> wave.select(0, 0);
            case "delete" -> deleteSelection();
            case "split" -> change(() -> edit.split(wave.cursor()));
            case "undo" -> go(edit.history.before(), edit.history::undo);
            case "redo" -> go(edit.history.after(), edit.history::redo);
            case "sound" -> {
                studio.toggle("sound");
                focus();
            }
            case "save" -> save();
            case "saveAs" -> chooseName();
            default -> { } // Befehle fuer Bilder
        }
    }

    private void deleteSelection() {
        if (!wave.hasSelection()) return;
        long from = wave.selectionFrom();
        long to = wave.selectionTo();
        if (to - from >= edit.length()) {
            app.workspace().toast("Nothing would be left of the recording.", Tone.INFO);
            return;
        }
        change(() -> edit.delete(from, to));
        wave.setCursor(from);
        moved();
    }

    private void keepSelection() {
        long from = wave.selectionFrom();
        long to = wave.selectionTo();
        change(() -> edit.keep(from, to));
        wave.setCursor(0);
        moved();
    }

    private void fade(boolean in) {
        long all = edit.length();
        long some = Math.min(all, frames(FADE_SECONDS));
        long from = wave.hasSelection() ? wave.selectionFrom() : in ? 0 : all - some;
        long to = wave.hasSelection() ? wave.selectionTo() : in ? some : all;
        change(() -> edit.fade(from, to, in));
    }

    private void setVolume(double db) {
        double rounded = Math.round(db * 10) / 10.0;
        if (!showing && Double.compare(rounded, edit.now().decibels()) != 0) change(() -> edit.volume(rounded));
    }

    private void normalize() {
        State state = edit.now();
        measure("Measuring the loudness", () -> AudioEdit.normalizing(edit.heard(), state), db -> {
            if (db.isNaN()) app.workspace().toast("There is nothing to hear in this recording.", Tone.INFO);
            else setVolume(Math.max(-MAX_VOLUME, Math.min(MAX_VOLUME, db)));
        });
    }

    private void shortenPauses() {
        State state = edit.now();
        measure("Looking for pauses", () -> AudioEdit.shortenPauses(edit.heard(), state, PAUSE_SECONDS), cuts -> {
            long saved = state.cuts().length() - cuts.length();
            if (saved > 0) change(() -> edit.history.push(state.with(cuts)));
            app.workspace().toast(saved > 0 ? "Shortened by " + clock(seconds(saved)) + "." : "No long pauses found.", Tone.INFO);
        });
    }

    /** Misst im Hintergrund; das Ergebnis zaehlt nur, wenn sich inzwischen nichts geaendert hat. */
    private <T> void measure(String what, Callable<T> work, Consumer<T> then) {
        if (measuring) return;
        measuring = true;
        State before = edit.now();
        Activity.Task task = app.activity.start(what + " …");
        Async.run(work, result -> {
            measuring = false;
            task.done(what + " is done");
            if (edit.now() == before) then.accept(result);
        }, t -> {
            measuring = false;
            task.failed(what + " failed: " + Texts.message(t));
        });
    }

    private void cancel() {
        if (modified.get() && !app.workspace().confirm("Discard changes", "Discard your changes to " + Texts.name(file) + "?", "Discard")) return;
        pause();
        leave.run();
    }

    // ---------------------------------------------------------------- Speichern

    private void save() {
        if (!modified.get()) return;
        if (!overwritable()) {
            chooseName();
            return;
        }
        String kept = Trash.available() ? "The original goes to the recycle bin." : "There is no recycle bin here, the original will be gone.";
        if (app.workspace().confirm("Save recording", "Overwrite " + Texts.name(file) + "? " + kept, "Overwrite")) write(file);
    }

    /** Manche Formate kann Gimbal nur lesen, etwa AIFF. */
    private boolean overwritable() {
        return MediaFiles.writable().contains(FileTypes.extension(file));
    }

    private void chooseName() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save recording as");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.setInitialFileName(Texts.name(ImageFiles.copyName(file, overwritable() ? FileTypes.extension(file) : "wav")));
        for (String e : MediaFiles.writable()) {
            FileChooser.ExtensionFilter filter = new FileChooser.ExtensionFilter(e.toUpperCase(Locale.ROOT), "*." + e);
            chooser.getExtensionFilters().add(filter);
            if (e.equals(FileTypes.extension(file))) chooser.setSelectedExtensionFilter(filter);
        }
        File chosen = chooser.showSaveDialog(getScene().getWindow());
        if (chosen != null) write(chosen.toPath());
    }

    /** Schreibt die Datei; danach zeigt der Betrachter sie. */
    public void write(Path target) {
        State state = edit.now();
        Sound heard = edit.heard(); // waehrend des Schreibens kann schon etwas anderes gelten
        saving(Texts.name(target), () -> MediaFiles.writeSound(heard, state, target, file), () -> {
            edit.history.saved(state);
            refresh();
            if (modified.get()) return; // inzwischen weitergearbeitet
            pause();
            leave.run();
            if (!target.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) app.workspace().openFile(target);
        });
    }

    /** Aus "rede.wav" werden rede-1.wav, rede-2.wav und so weiter. */
    private void saveParts() {
        List<State> all = edit.parts();
        Sound heard = edit.heard();
        String extension = overwritable() ? FileTypes.extension(file) : "wav";
        List<Path> targets = new ArrayList<>();
        for (int i = 1; i <= all.size(); i++) targets.add(file.resolveSibling(ImageFiles.baseName(file) + "-" + i + "." + extension));
        int there = (int) targets.stream().filter(Files::exists).count();
        if (there > 0 && !app.workspace().confirm("Save parts", "Overwrite " + Texts.count(there, "existing file", "existing files") + "?", "Overwrite")) return;
        saving(all.size() + " parts", () -> {
            for (int i = 0; i < all.size(); i++) MediaFiles.writeSound(heard, all.get(i), targets.get(i), file);
        }, () -> { });
    }

    @FunctionalInterface
    private interface Writing {
        void run() throws IOException;
    }

    private void saving(String what, Writing work, Runnable done) {
        Activity.Task task = app.activity.start("Saving " + what + " …");
        Async.run(() -> {
            work.run();
            return null;
        }, x -> {
            task.done("Saved " + what);
            app.workspace().toast("Saved " + what, Tone.SUCCESS);
            done.run();
        }, t -> {
            task.failed("Couldn't save " + what);
            app.workspace().toast("Couldn't save " + what + ": " + Texts.message(t), Tone.ERROR);
        });
    }

    @Override
    public boolean confirmClose() {
        if (!modified.get()) return true;
        return switch (Dialogs.askSave(app.workspace().scene(), Texts.name(file))) {
            case SAVE -> saveNow();
            case DISCARD -> true;
            case CANCEL -> false;
        };
    }

    /** Speichert sofort, das Fenster wartet so lange: Danach ist der Tab zu, vielleicht auch Gimbal. */
    private boolean saveNow() {
        if (!overwritable()) {
            chooseName();
            return false;
        }
        try {
            MediaFiles.writeSound(edit.heard(), edit.now(), file, file);
            edit.history.saved(edit.now());
            return true;
        } catch (IOException | RuntimeException e) {
            app.workspace().toast("Couldn't save " + Texts.name(file) + ": " + Texts.message(e), Tone.ERROR);
            return false;
        }
    }
}
