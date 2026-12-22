package dev.gimbal.media;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.files.FileTypes;
import dev.gimbal.media.Converter.Kind;
import dev.gimbal.media.ExportPanel.Resolution;
import dev.gimbal.media.Style.Look;
import dev.gimbal.media.VideoEdit.Boost;
import dev.gimbal.media.VideoPlan.Output;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Umwandeln in ein anderes Format: eine oder viele Dateien auf einmal, auf Wunsch mit einem Look, Videos auch zu einem. */
public final class ConvertDialog {
    private final AppContext app;
    private final Kind kind;
    private final ListView<Path> files = new ListView<>();
    private final ComboBox<Object> format = new ComboBox<>();
    private final ComboBox<Resolution> resolution = Resolution.fill(new ComboBox<>());
    private final CheckBox limited = new CheckBox("Limit the file size");
    private final Slider megabytes = new Slider(1, 100, 10);
    private final Slider quality = new Slider(10, 100, ImageFiles.QUALITY * 100);
    private final ComboBox<Look> look = new ComboBox<>();
    private final CheckBox smooth = new CheckBox("Smooth motion: 60 frames per second");
    private final CheckBox larger = new CheckBox("Upscale to 4K");
    private final CheckBox join = new CheckBox("Join them into one video, in this order");
    private final ComboBox<Double> transition = new ComboBox<>();
    private final Node limitRow = MediaUi.slider("At most, per file", megabytes, 10, v -> Math.round(v) + " MB");
    private final Node qualityRow = MediaUi.slider("Quality", quality, ImageFiles.QUALITY * 100, v -> Math.round(v) + " %");
    private final Label note = Ui.label("", "muted", "wrap");

    private ConvertDialog(AppContext app, Kind kind, List<Path> start) {
        this.app = app;
        this.kind = kind;
        files.getItems().setAll(start);
    }

    /** Was gerade umgewandelt wird; nur auf dem JavaFX-Thread benutzt. */
    private static final List<Ffmpeg.Job> RUNNING = new ArrayList<>();

    /** Bricht alle Umwandlungen ab. Was schon fertig ist, bleibt. */
    public static void stop(AppContext app) {
        if (RUNNING.isEmpty()) app.workspace().toast("Nothing is being converted right now.", Tone.INFO);
        List.copyOf(RUNNING).forEach(Ffmpeg.Job::cancel);
    }

    /** Fragt, in welches Format, und wandelt um. Dateien anderer Art als die erste bleiben aussen vor. */
    public static void open(AppContext app, List<Path> chosen) {
        List<Path> known = chosen.stream().filter(p -> Kind.of(p) != null).toList();
        if (known.isEmpty()) {
            app.workspace().toast("Choose an image, a video or a sound file.", Tone.INFO);
            return;
        }
        Kind kind = Kind.of(known.get(0));
        if (Converter.targets(kind).isEmpty()) {
            app.workspace().toast(Ffmpeg.MISSING, Tone.INFO);
            return;
        }
        ConvertDialog d = new ConvertDialog(app, kind, known.stream().filter(p -> Kind.of(p) == kind).toList());
        if (Dialogs.show(app.workspace().scene(), "Convert", d.content(), "Convert")) d.start();
    }

    // ---------------------------------------------------------------- Aufbau

    private Node content() {
        files.setPrefSize(440, 130);
        files.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Path p, boolean empty) {
                super.updateItem(p, empty);
                setText(empty || p == null ? null : Texts.name(p));
            }
        });
        files.getSelectionModel().select(0);
        HBox tools = new HBox(6, MediaUi.button("Add files …", "fth-plus", "Convert several files at once", this::addFiles),
                MediaUi.button("Up", "fth-arrow-up", "Move the selected file up", this::up),
                MediaUi.button("Remove", "fth-x", "Don't convert the selected file", () -> {
                    if (files.getItems().size() > 1) files.getItems().remove(files.getSelectionModel().getSelectedIndex());
                    refresh();
                }));
        format.getItems().setAll(Converter.targets(kind));
        String now = FileTypes.extension(files.getItems().get(0));
        // Vorgewaehlt ist das erste, das die Datei noch nicht hat
        format.setValue(format.getItems().stream().filter(f -> !extension(f).equals(now)).findFirst().orElseThrow());
        format.setMaxWidth(Double.MAX_VALUE);
        format.setAccessibleText("Format");
        look.getItems().setAll(Looks.BUILT_IN);
        look.setValue(Look.ORIGINAL);
        look.setMaxWidth(Double.MAX_VALUE);
        look.setAccessibleText("Look");
        look.setConverter(new StringConverter<>() {
            @Override
            public String toString(Look l) {
                return l == null ? "" : l == Look.ORIGINAL ? "Keep the colors" : "Look: " + l.name();
            }

            @Override
            public Look fromString(String s) {
                return Look.ORIGINAL;
            }
        });
        Async.run(new Looks(app.dirs.root().resolve("looks.json"))::all, all -> look.getItems().setAll(all));
        transition.getItems().setAll(0.0, 0.5, 1.0, 2.0);
        transition.setValue(0.0);
        transition.setMaxWidth(Double.MAX_VALUE);
        transition.setAccessibleText("Transition");
        transition.setConverter(new StringConverter<>() {
            @Override
            public String toString(Double d) {
                return d == null || d == 0 ? "Hard cut between the videos" : "Crossfade, " + (d == Math.rint(d) ? String.valueOf(d.intValue()) : d.toString()) + " s";
            }

            @Override
            public Double fromString(String s) {
                return 0.0;
            }
        });
        for (Node n : new Node[]{resolution, limited, limitRow, qualityRow, look, larger, smooth, join, transition}) n.managedProperty().bind(n.visibleProperty());
        format.setOnAction(e -> refresh());
        limited.setOnAction(e -> refresh());
        look.setOnAction(e -> refresh());
        join.setOnAction(e -> refresh());
        larger.setOnAction(e -> refresh());
        smooth.setOnAction(e -> refresh());
        resolution.setOnAction(e -> refresh());
        refresh();
        VBox box = new VBox(10, files, tools, Ui.label("Convert to", "row-label"), format, resolution, limited, limitRow, qualityRow, look, larger, smooth, join, transition, note);
        box.setPrefWidth(440);
        return box;
    }

    private static String extension(Object format) {
        return format instanceof MediaFormat m ? m.extension : ((ImageFiles.Format) format).extension();
    }

    private void refresh() {
        Object f = format.getValue();
        boolean video = f instanceof MediaFormat m && m.video();
        boolean picture = kind == Kind.IMAGE;
        boolean several = kind == Kind.VIDEO && files.getItems().size() > 1;
        resolution.setVisible(video && !larger.isSelected());
        larger.setVisible(video && !joining());
        smooth.setVisible(video && !joining());
        limited.setVisible(video);
        limitRow.setVisible(video && limited.isSelected());
        qualityRow.setVisible(f instanceof ImageFiles.Format i && i.lossy());
        join.setVisible(several && video);
        transition.setVisible(join.isVisible() && join.isSelected());
        look.setVisible(picture || kind == Kind.VIDEO && !(f instanceof MediaFormat m && m.soundOnly()) && !joining());
        note.setText("The new file goes next to the original, which stays as it is."
                + (video && !joining() && !larger.isSelected() && !smooth.isSelected() ? " Where possible, picture and sound are taken over without any loss." : ""));
    }

    private boolean joining() {
        return join.isSelected() && join.isVisible();
    }

    private void addFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Add files");
        chooser.setInitialDirectory(ImageFiles.folder(files.getItems().get(0)).toFile());
        List<File> chosen = dev.gimbal.ui.Native.openMany(chooser, files.getScene().getWindow());
        if (chosen != null) add(chosen.stream().map(File::toPath).toList());
    }

    private void add(List<Path> more) {
        for (Path p : more) if (Kind.of(p) == kind && !files.getItems().contains(p)) files.getItems().add(p);
        refresh();
    }

    private void up() {
        int at = files.getSelectionModel().getSelectedIndex();
        if (at < 1) return;
        Path p = files.getItems().remove(at);
        files.getItems().add(at - 1, p);
        files.getSelectionModel().clearAndSelect(at - 1);
    }

    // ---------------------------------------------------------------- Umwandeln

    private void start() {
        List<Path> sources = List.copyOf(files.getItems());
        Style style = Style.NONE.with(look.isVisible() ? look.getValue() : Look.ORIGINAL);
        if (format.getValue() instanceof ImageFiles.Format f) {
            double q = quality.getValue() / 100;
            run(app, sources, (p, job, progress) -> Converter.picture(p, f, q, style));
            return;
        }
        MediaFormat f = (MediaFormat) format.getValue();
        Boost boost = joining() || !f.video() ? Boost.NONE : new Boost(larger.isSelected() ? 2160 : 0, smooth.isSelected() ? 60 : 0);
        int side = f.video() && boost.side() > 0 ? 0 : f.video() ? resolution.getValue().side() : f == MediaFormat.GIF ? 640 : 0;
        Output out = new Output(f, f.video() && limited.isSelected() ? megabytes.getValue() : 0, side, false);
        if (joining()) run(app, List.of(sources.get(0)), (p, job, progress) -> Converter.join(sources, out, transition.getValue() == null ? 0 : transition.getValue(), job, progress::accept));
        else run(app, sources, (p, job, progress) -> Converter.media(p, out, style, boost, job, progress::accept));
    }

    @FunctionalInterface
    private interface Work {
        Path convert(Path source, Ffmpeg.Job job, Progress progress) throws IOException;
    }

    @FunctionalInterface
    private interface Progress {
        void accept(double part);
    }

    private record Result(List<Path> made, List<String> failed) {}

    /** Eine Datei nach der anderen; eine kaputte haelt die uebrigen nicht auf. */
    private static void run(AppContext app, List<Path> sources, Work work) {
        Ffmpeg.Job job = new Ffmpeg.Job();
        RUNNING.add(job);
        Activity.Task task = app.activity.start("Converting " + Texts.name(sources.get(0)) + " …");
        Async.run(() -> {
            List<Path> made = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (int i = 0; i < sources.size(); i++) {
                String name = Texts.name(sources.get(i));
                String count = sources.size() > 1 ? " (" + (i + 1) + " of " + sources.size() + ")" : "";
                task.progress("Converting " + name + count);
                int[] shown = {0};
                try {
                    made.add(work.convert(sources.get(i), job, part -> {
                        int percent = (int) Math.min(99, part * 100);
                        if (percent > shown[0]) task.progress("Converting " + name + count + ", " + percent + " %");
                        shown[0] = Math.max(shown[0], percent);
                    }));
                } catch (CancellationException e) {
                    throw e;
                } catch (IOException | RuntimeException e) {
                    failed.add(name + ": " + Texts.message(e));
                }
            }
            return new Result(made, failed);
        }, r -> {
            RUNNING.remove(job);
            finished(app, task, r);
        }, t -> {
            RUNNING.remove(job);
            task.failed("Stopped converting");
        });
    }

    private static void finished(AppContext app, Activity.Task task, Result r) {
        if (!r.failed().isEmpty()) {
            task.failed("Couldn't convert " + Texts.count(r.failed().size(), "file", "files"));
            app.workspace().toast("Couldn't convert " + String.join("\n", r.failed()), Tone.ERROR);
        }
        if (r.made().isEmpty()) return;
        String text = r.made().size() == 1 ? "Saved " + Texts.name(r.made().get(0)) : "Converted " + r.made().size() + " files";
        if (r.failed().isEmpty()) task.done(text);
        app.workspace().toast(text, Tone.SUCCESS);
        if (r.made().size() == 1) app.workspace().openFile(r.made().get(0));
    }
}
