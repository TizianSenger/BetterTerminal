package dev.gimbal.media;

import dev.gimbal.ai.Vision;
import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.media.ImageFiles.Format;
import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Redaction;
import dev.gimbal.media.ImageOps.Shape;
import dev.gimbal.raw.RawPhoto;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.ImageStage;
import dev.gimbal.ui.Ui;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/**
 * Die Oberflaeche zum Bearbeiten eines Bildes: oben das Bild, unten die Werkzeuge. Was getan wird, merkt sich
 * {@link ImageEdit}; gerechnet wird im Hintergrund, das Fenster bleibt auch bei grossen Fotos bedienbar.
 */
public final class ImageEditor extends BorderPane implements MediaEditor {
    /** Ein Werkzeug fuer die Maus. Hoechstens eins von shape und redaction ist gesetzt. */
    enum Tool {
        MOVE("fth-mouse-pointer", "Select and move marks, drag the image", null, null),
        CROP("fth-crop", "Crop: drag a frame, Enter applies it", null, null),
        ARROW("fth-arrow-up-right", "Arrow", Shape.ARROW, null),
        LINE("fth-minus", "Line", Shape.LINE, null),
        RECT("fth-square", "Frame", Shape.RECT, null),
        ELLIPSE("fth-circle", "Ellipse", Shape.ELLIPSE, null),
        HIGHLIGHT("fth-edit-3", "Highlighter", Shape.HIGHLIGHT, null),
        PEN("fth-edit-2", "Pen", Shape.PEN, null),
        TEXT("fth-type", "Text: click where it goes", Shape.TEXT, null),
        STEP("fth-hash", "Numbered steps: 1, 2, 3 …", Shape.STEP, null),
        BLACK("fth-eye-off", "Black out, e.g. a password", null, Redaction.BLACK),
        PIXELATE("fth-grid", "Pixelate", null, Redaction.PIXELATE),
        BLUR("fth-droplet", "Blur", null, Redaction.BLUR),
        ERASE("fth-delete", "Brush: paint over what should be removed or selected, Alt takes away", null, null),
        PICK("fth-target", "Pick a color: a click copies it", null, null);

        final String icon;
        final String tooltip;
        final Shape shape;
        final Redaction redaction;

        Tool(String icon, String tooltip, Shape shape, Redaction redaction) {
            this.icon = icon;
            this.tooltip = tooltip;
            this.shape = shape;
            this.redaction = redaction;
        }
    }

    /** Schrift und Nummern sind so viel groesser als der Strich. */
    private static final double TEXT_SCALE = 6;
    /** Zum Entfernen uebermalt man grosszuegig. */
    private static final double BRUSH_SCALE = 6;
    private static final int ERASER = 0xFFFF3B5C;
    /** So nah muss die Maus an etwas sein, in Punkten auf dem Schirm. */
    private static final double REACH = 8;
    /** Laengere Seite eines 4K-Bildes. */
    private static final int UHD = 3840;
    private static final String RAW = "raw";

    private final AppContext app;
    private final Path file;
    private final Runnable leave;
    private final ImageEdit edit;
    private final ImageStage stage = new ImageStage();
    private final ImageOverlay overlay = new ImageOverlay(stage);
    private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper();

    private final Map<Tool, ToggleButton> tools = new EnumMap<>(Tool.class);
    private final ComboBox<Ratio> ratio = Ratio.chooser();
    private final Slider straighten = new Slider(-15, 15, 0);
    private final Label degrees = Ui.label("0°", "muted");
    private final HBox cropOptions = new HBox(4, ratio, Ui.button("Crop", "fth-check", () -> command("apply")), Ui.label("Straighten", "muted"), straighten, degrees);
    private final ColorPicker color = new ColorPicker(Color.web("#e5484d"));
    private final Slider thickness = new Slider(1, 40, 4);
    private final Label info = Ui.label("", "muted");
    private final Button undo = Ui.iconButton("fth-corner-up-left", "Undo (Ctrl+Z)", () -> command("undo"));
    private final Button redo = Ui.iconButton("fth-corner-up-right", "Redo (Ctrl+Y)", () -> command("redo"));
    private final Button save = Ui.button("Save", "fth-save", this::save, "primary");

    private final StylePanel style;
    private final ResizePanel resize;
    /** null = keine Rohdaten */
    private final RawPanel develop;
    private final SavePanel saveAs;
    private final Studio studio;
    private final AreaHandles areas;
    private final CompareSlider split = new CompareSlider(this::frame, () -> { });
    private final ToggleButton splitButton = MediaUi.tool(null, "fth-columns", "Before and after side by side (B)", () -> command("compare"));
    /** Farbe und Strich; nur zu sehen, wenn das Werkzeug sie braucht. */
    private final HBox penOptions = new HBox(6);
    private final BusyPane busy = new BusyPane(this::stopThinking);
    private final CheckBox withAi = new CheckBox("Draw new details with AI");
    /** Was die KI gleich aendert, rot ueber dem Bild; null = nichts ausgewaehlt. */
    private Selection selection;
    private final Label selectionHint = Ui.label("", "selection-hint");
    private final Button selectionGo = Ui.button("Remove", "fth-check", () -> command("apply"), "primary");
    private final HBox selectionBar = new HBox(10, Ui.icon("fth-target"), selectionHint, selectionGo,
            MediaUi.button("Discard", "fth-x", "Forget the selection (Esc)", () -> command("cancel")));
    /** Der Pinselstrich nimmt weg statt hinzuzufuegen (Alt). */
    private boolean taking;
    /** Wo die Maus ueber dem Bild ist, in Bildpunkten; null = woanders. */
    private Point2D mouse;
    /** Was die KI gerade rechnet; null = nichts. */
    private Vision.Job thinking;
    /** Ein Look, der nur zum Ausprobieren zu sehen ist; null = keiner. */
    private Style peeked;

    private Tool tool = Tool.MOVE;
    /** Der Schritt, den der Regler "Straighten" gerade aendert; null = beim naechsten Ziehen entsteht einer. */
    private Step straightened;
    private final Map<Step, Angle> angles = new IdentityHashMap<>();
    /** True, waehrend der Regler "Straighten" nur dem Stand folgt; das ist dann kein Ziehen. */
    private boolean following;
    private final Image originalImage;
    private BufferedImage shown;
    private boolean rendering;
    private boolean outdated;
    private boolean comparing;

    private CropBox crop;
    private CropBox.Grip grip;
    /** Wo die Maus gedrueckt wurde, in Bildpunkten; null = nicht gedrueckt. */
    private Point2D from;
    private final List<double[]> path = new ArrayList<>();
    private Step selected;
    /** Die Markierung unter der Maus beim Werkzeug "Select"; null = keine. */
    private Step underMouse;
    private TextField typing;

    /**
     * @param original die Bildpunkte, image dasselbe zum Anzeigen; beides rechnet der Aufrufer im Hintergrund aus
     * @param raw      die Rohdaten, aus denen es entwickelt ist; null = ein gewoehnliches Bild
     * @param leave    beendet die Bearbeitung; der Betrachter zeigt dann wieder die Datei
     */
    public ImageEditor(AppContext app, Path file, BufferedImage original, Image image, RawPhoto raw, Runnable leave) {
        this.app = app;
        this.file = file;
        this.leave = leave;
        edit = new ImageEdit(original);
        shown = edit.original();
        originalImage = image;
        getStyleClass().addAll("viewer", "image-editor");
        MediaUi.keepFocus(this, this::focus);

        style = new StylePanel(app, new StylePanel.Subject() {
            @Override
            public Style style() {
                return edit.style();
            }

            @Override
            public void change(Style next, boolean amend) {
                peeked = null;
                edit.style(next, amend);
                changed();
            }

            @Override
            public void peek(Style look) {
                if (look == null && peeked == null) return;
                peeked = look;
                render();
            }
        });
        resize = new ResizePanel(this::add);
        Format format = ImageFiles.writable(file);
        saveAs = new SavePanel(edit, raw != null ? Format.JPEG : format == null ? Format.PNG : format);
        style.picture(edit.original());
        areas = new AreaHandles(this::frame, style);
        style.onAreasMoved(this::draw);
        style.canFind(this::findSubject);
        studio = new Studio(this);
        if (raw != null && raw.developed()) {
            develop = new RawPanel(settings -> {
                edit.develop(raw, settings);
                changed();
            });
            studio.page(RAW, "fth-camera", "RAW", "Exposure and white balance from the sensor data", develop.node());
            studio.gap();
        } else {
            develop = null;
        }
        style.addTo(studio);
        studio.gap();
        studio.page("ai", "fth-cpu", "AI", "Remove things, portraits, repair (7)", aiPage());
        studio.page("size", "fth-maximize-2", "Size", "Upscale to 4K, or any other size (6)", sizePage());
        studio.page("save", "fth-share", "Export", "Save a copy, in any format (Ctrl+Shift+S)", saveAs.node(this::chooseName));
        studio.shownProperty().addListener((o, a, id) -> {
            areas.setActive(StylePanel.AREAS.equals(id));
            if ("save".equals(id)) saveAs.measure();
            focus();
        });
        if (format == null) save.setTooltip(Ui.tooltip("This format can only be read, Gimbal saves a copy"));

        ratio.setOnAction(e -> {
            if (ratio.getValue().value() > 0) crop = centered();
            draw();
        });
        cropOptions.setAlignment(Pos.CENTER_LEFT);
        cropOptions.managedProperty().bind(cropOptions.visibleProperty());
        straighten.setPrefWidth(110);
        Ui.steps(straighten, 0.1, 0);
        straighten.setFocusTraversable(false);
        straighten.setAccessibleText("Straighten");
        straighten.setTooltip(Ui.tooltip("Turn a crooked picture by a few degrees"));
        straighten.valueProperty().addListener((o, a, v) -> straighten(Math.round(v.doubleValue() * 10) / 10.0));
        color.getStyleClass().add("media-color");
        color.setTooltip(Ui.tooltip("Color of marks and borders"));
        color.setFocusTraversable(false);
        // Auf einem 4K-Screenshot waeren vier Punkte kaum zu sehen
        thickness.setValue(Math.max(3, Math.min(20, Math.max(shown.getWidth(), shown.getHeight()) / 300.0)));
        thickness.setPrefWidth(80);
        Ui.steps(thickness, 1, 4);
        thickness.setTooltip(Ui.tooltip("Thickness and text size"));
        thickness.setFocusTraversable(false);
        thickness.setAccessibleText("Thickness");

        selectionBar.getStyleClass().add("selection-bar");
        selectionBar.setAlignment(Pos.CENTER_LEFT);
        selectionBar.setMaxSize(HBox.USE_PREF_SIZE, HBox.USE_PREF_SIZE);
        selectionBar.setVisible(false);
        StackPane.setAlignment(selectionBar, Pos.TOP_CENTER);
        StackPane.setMargin(selectionBar, new javafx.geometry.Insets(12));
        setCenter(new StackPane(stage, selectionBar, busy));
        setBottom(dock());
        top();
        stage.show(originalImage);
        stage.overlay(split.layer());
        stage.overlay(areas.layer());
        stage.setOnLayout(this::draw);
        stage.setOnMousePressed(this::pressed);
        stage.setOnMouseDragged(this::dragged);
        stage.setOnMouseReleased(this::released);
        stage.setOnMouseMoved(e -> hover(e.getX(), e.getY()));
        stage.setOnMouseExited(e -> {
            mouse = null;
            underMouse = null;
            draw();
        });
        select(Tool.MOVE);
        changed();
        studio.show(develop == null ? StylePanel.LOOKS : RAW);
        if (raw != null && !raw.developed()) app.workspace().toast(raw.problem() + " You are editing the picture the camera made itself.", Tone.INFO);
    }

    /** Wo das fertige Bild auf der Flaeche liegt. */
    private Bounds frame() {
        Point2D a = stage.toStage(0, 0);
        Point2D b = stage.toStage(shown.getWidth(), shown.getHeight());
        return new BoundingBox(a.getX(), a.getY(), b.getX() - a.getX(), b.getY() - a.getY());
    }

    private Node sizePage() {
        FlowPane factors = new FlowPane(6, 6);
        for (int f : new int[]{2, 4}) factors.getChildren().add(Ui.button(f + "× larger", "fth-maximize-2", () -> enlarge(f)));
        factors.getChildren().add(Ui.button("To 4K", "fth-monitor", () -> enlarge((double) UHD / Math.max(shown.getWidth(), shown.getHeight()))));
        return Studio.sheet("Size", Ui.label("Upscale", "section-title"),
                Ui.label("Makes small pictures larger. With AI, fine details are drawn anew.", "muted", "wrap"), withAi, factors, resize.node());
    }

    private Node aiPage() {
        withAi.setSelected(Vision.available());
        withAi.setDisable(!Vision.available());
        Label note = Ui.label(Vision.available() ? "Everything runs on this computer, no picture leaves it." : Vision.MISSING, "muted", "wrap");
        VBox all = new VBox(16,
                group("Select", ai("Select the subject", "fth-user", "Finds the main person or thing; then change it with every slider", () -> findSubject(false)),
                        ai("Select the background", "fth-image", "Everything but the subject; then change it with every slider", () -> findSubject(true))),
                group("Remove", ai("Paint over something", "fth-delete", "Paint over what should disappear", this::paintOver),
                        ai("Remove the subject", "fth-user-x", "Finds the main person or thing and removes it", () -> find(Selection.Purpose.REMOVE, false)),
                        ai("Remove the background", "fth-scissors", "Keeps only the subject, on a transparent background", () -> find(Selection.Purpose.CUT_OUT, true))),
                group("Portrait", ai("Bright eyes", "fth-eye", "Makes the eyes a little brighter and clearer", () -> findFaces(Retouch::brightEyes)),
                        ai("Soft skin", "fth-smile", "Smooths the skin in every face", () -> findFaces(Retouch::softSkin))),
                group("Repair", ai("Repair a pixelated picture", "fth-grid", "Draws blocky or very coarse pictures anew", this::repair)));
        all.setDisable(!Vision.available());
        return Studio.sheet("AI", note, all);
    }

    private static Node group(String title, Node... buttons) {
        VBox box = new VBox(6, Ui.label(title, "section-title"));
        box.getChildren().addAll(buttons);
        return box;
    }

    private static Button ai(String title, String icon, String help, Runnable action) {
        Button b = Ui.button(title, icon, action, "ai-button");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setTooltip(Ui.tooltip(help));
        b.setFocusTraversable(false);
        return b;
    }

    // ---------------------------------------------------------------- KI

    private void stopThinking() {
        if (thinking != null) thinking.cancel();
    }

    /** Laesst die KI rechnen; so lange ist nur Abbrechen moeglich. */
    private <T> void think(String what, Callable<T> work, Consumer<T> then, Vision.Job job) {
        if (thinking != null) return;
        thinking = job;
        busy.begin(what + " …");
        for (Node n : new Node[]{getTop(), getRight(), getBottom()}) n.setDisable(true);
        Activity.Task task = app.activity.start(what + " …");
        Async.run(work, result -> {
            task.done(what + " is done");
            calm();
            then.accept(result);
        }, t -> {
            calm();
            if (t instanceof CancellationException) {
                task.failed("Stopped: " + what);
                return;
            }
            task.failed(what + " failed");
            app.workspace().toast(what + " failed: " + Texts.message(t), Tone.ERROR);
        });
    }

    private void calm() {
        thinking = null;
        busy.end();
        for (Node n : new Node[]{getTop(), getRight(), getBottom()}) n.setDisable(false);
        focus();
    }

    private record Thought(BufferedImage in, BufferedImage out) {}

    /** Aendert das Bild selbst, unter Farben und Markierungen. @param geometry es wird dabei groesser */
    private void think(String what, Retouch.Work work, boolean geometry) {
        think(what, work, geometry, () -> { });
    }

    /** @param after laeuft nur, wenn es geklappt hat */
    private void think(String what, Retouch.Work work, boolean geometry, Runnable after) {
        Vision.Job job = new Vision.Job();
        think(what, () -> {
            BufferedImage in = geometry && !edit.canScale() ? edit.render() : edit.base();
            return new Thought(in, work.run(in, job, part -> Platform.runLater(() -> busy.progress(part))));
        }, t -> {
            Step step = Step.ready(t.in(), t.out(), geometry, img -> {
                try {
                    return work.run(img, new Vision.Job(), part -> { });
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            after.run();
            edit.insertBelow(step, geometry ? (double) t.out().getWidth() / t.in().getWidth() : 1);
            crop = null;
            changed();
        }, job);
    }

    // ---------------------------------------------------------------- Auswahl

    /** Sucht das Motiv und zeigt rot, was die Aufgabe aendern wuerde. Erst nach dem Bestaetigen passiert etwas. */
    private void find(Selection.Purpose purpose, boolean background) {
        Vision.Job job = new Vision.Job();
        think("Looking for the subject", () -> Vision.subject(edit.base(), job, part -> Platform.runLater(() -> busy.progress(part))),
                subject -> choose(Selection.found(subject, purpose, background)), job);
    }

    /** Wie in Lightroom: das Motiv oder alles dahinter auswaehlen, danach mit allen Reglern aendern. */
    private void findSubject(boolean background) {
        find(Selection.Purpose.AREA, background);
    }

    private void paintOver() {
        choose(Selection.painted(shown.getWidth(), shown.getHeight()));
    }

    private void choose(Selection s) {
        selection = s;
        select(Tool.ERASE);
        showSelection();
    }

    private void showSelection() {
        selectionBar.setVisible(selection != null);
        if (selection == null) return;
        selectionHint.setText(selection.empty() ? "Paint over what should go." : selection.hint());
        selectionGo.setText(selection.purpose.action);
        selectionGo.setDisable(selection.empty());
        draw();
    }

    private void dropSelection() {
        selection = null;
        showSelection();
        draw();
    }

    /** Tut, wofuer ausgewaehlt wurde. */
    private void useSelection() {
        Selection s = selection;
        if (s == null || s.empty()) return;
        switch (s.purpose) {
            case REMOVE -> think("Removing it", Retouch.remove(s.mask(), s.found), false, this::dropSelection);
            case CUT_OUT -> think("Cutting out the subject", Retouch.cutOut(s.subject()), false, this::dropSelection);
            case AREA -> {
                dropSelection();
                select(Tool.MOVE);
                // Die Maske gehoert zum Bild, wie es jetzt ist; weiter gerade richten faengt von hier an
                resetStraighten();
                style.addAreas(List.of(Area.of(Mask.of(s.subject()), s.background, Grade.NONE)));
                studio.show(StylePanel.AREAS);
            }
        }
    }

    @FunctionalInterface
    private interface Portrait {
        List<Area> areas(List<Vision.Face> faces, int width, int height);
    }

    private void findFaces(Portrait portrait) {
        Vision.Job job = new Vision.Job();
        think("Looking for faces", () -> {
            BufferedImage image = edit.base();
            return portrait.areas(Vision.faces(image, job), image.getWidth(), image.getHeight());
        }, areas -> {
            if (areas.isEmpty()) {
                app.workspace().toast("No face found in this picture.", Tone.INFO);
                return;
            }
            style.addAreas(areas);
            // Nicht zu den Bereichen springen: Deren Griffe laegen genau auf dem Gesicht
            app.workspace().toast("Done. Fine-tune it under Areas.", Tone.SUCCESS);
        }, job);
    }

    private void repair() {
        think("Repairing the picture", (image, job, progress) -> {
            int block = Mask.blockSize(image);
            // Ohne erkennbare Kloetzchen ist es nur unscharf; dann steckt meist etwa halb so viel darin
            return Retouch.repair(block > 1 ? block : 2).run(image, job, progress);
        }, false);
    }

    private void enlarge(double factor) {
        VideoPlan.Size size = Enlarger.size(shown.getWidth(), shown.getHeight(), factor);
        if (size.width() <= shown.getWidth()) {
            app.workspace().toast("The picture is already that large.", Tone.INFO);
            return;
        }
        if (withAi.isSelected() && Retouch.canEnlarge(shown.getWidth(), shown.getHeight())) {
            think("Enlarging to " + size.width() + " × " + size.height(), Retouch.enlarge(size), true);
            return;
        }
        if (withAi.isSelected() && Vision.available()) app.workspace().toast("The picture is too large for the AI, Gimbal enlarges it without.", Tone.INFO);
        app.activity.note("Enlarging to " + size.width() + " × " + size.height());
        add(Step.reshape(img -> Enlarger.apply(img, size)));
    }

    private void top() {
        for (Button b : new Button[]{save, undo, redo}) b.setFocusTraversable(false);
        HBox middle = new HBox(4, undo, redo, MediaUi.separator(), MediaUi.compare(this::compare), splitButton);
        middle.setAlignment(Pos.CENTER);
        studio.top(info, middle, MediaUi.button("Cancel", null, "Stop editing", this::cancel), save);
    }

    /** Die Werkzeuge, mittig unter dem Bild. */
    private Node dock() {
        ToggleGroup group = new ToggleGroup();
        for (Tool t : Tool.values()) tools.put(t, MediaUi.tool(group, t.icon, t.tooltip, () -> select(t)));
        tools.get(Tool.ERASE).setDisable(!Vision.available());
        // Nur so breit wie noetig; ein FlowPane nimmt sonst immer die ganze Zeile
        FlowPane bar = new FlowPane(3, 4) {
            @Override
            protected double computePrefWidth(double height) {
                double sum = getInsets().getLeft() + getInsets().getRight();
                for (Node n : getManagedChildren()) sum += Math.ceil(n.prefWidth(-1)) + getHgap();
                return Math.min(sum, getPrefWrapLength());
            }
        };
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().addAll("media-bar", "studio-dock");
        for (Tool t : Tool.values()) {
            if (t == Tool.ARROW || t == Tool.BLACK || t == Tool.ERASE) bar.getChildren().add(MediaUi.separator());
            bar.getChildren().add(tools.get(t));
            if (t == Tool.CROP) bar.getChildren().addAll(cropOptions, shapeMenu());
        }
        penOptions.getChildren().addAll(MediaUi.separator(), color, thickness);
        penOptions.setAlignment(Pos.CENTER_LEFT);
        penOptions.managedProperty().bind(penOptions.visibleProperty());
        bar.getChildren().add(penOptions);
        bar.setMaxWidth(FlowPane.USE_PREF_SIZE);
        bar.prefWrapLengthProperty().bind(stage.widthProperty().subtract(60));
        StackPane area = new StackPane(bar);
        area.getStyleClass().add("studio-dock-area");
        return area;
    }

    private Node shapeMenu() {
        MenuButton menu = new MenuButton("Shape", Ui.icon("fth-refresh-cw"));
        menu.setFocusTraversable(false);
        menu.getItems().addAll(
                Ui.menuItem("Rotate right", "fth-rotate-cw", () -> add(Step.reshape(img -> ImageOps.rotate(img, 1), a -> a.rotated(true)))),
                Ui.menuItem("Rotate left", "fth-rotate-ccw", () -> add(Step.reshape(img -> ImageOps.rotate(img, -1), a -> a.rotated(false)))),
                Ui.menuItem("Flip horizontally", "fth-code", () -> add(Step.reshape(img -> ImageOps.flip(img, true), a -> a.flipped(true)))),
                Ui.menuItem("Flip vertically", "fth-chevrons-down", () -> add(Step.reshape(img -> ImageOps.flip(img, false), a -> a.flipped(false)))),
                Ui.menuItem("Invert the colors", "fth-refresh-ccw", () -> add(Step.paint(ImageOps::invert))),
                Ui.menuItem("Resize …", "fth-minimize-2", () -> studio.show("size")),
                Ui.menuItem("Add a border in the chosen color", "fth-layout", this::addBorder));
        return menu;
    }

    // ---------------------------------------------------------------- Zustand

    @Override
    public ReadOnlyBooleanProperty modifiedProperty() {
        return modified.getReadOnlyProperty();
    }

    @Override
    public void focus() {
        stage.requestFocus();
    }

    /** True, solange das gezeigte Bild noch nicht zum letzten Schritt passt oder die KI rechnet. */
    public boolean rendering() {
        return rendering || thinking != null;
    }

    /** Zum Speichern fehlt noch die Angabe, als was. */
    private void askFormat() {
        studio.show("save");
    }

    private CropBox centered() {
        return CropBox.centered(shown.getWidth(), shown.getHeight(), ratio.getValue().value());
    }

    private void select(Tool t) {
        commitText();
        if (t != Tool.ERASE && selection != null) dropSelection();
        tool = t;
        tools.get(t).setSelected(true);
        cropOptions.setVisible(t == Tool.CROP);
        penOptions.setVisible(t.shape != null || t == Tool.PICK || t == Tool.ERASE);
        crop = t == Tool.CROP && ratio.getValue().value() > 0 ? centered() : null;
        selected = null;
        stage.setCursor(t == Tool.MOVE ? Cursor.DEFAULT : Cursor.CROSSHAIR);
        focus();
        draw();
    }

    private void add(Step step) {
        // Gedreht oder zugeschnitten passt die Auswahl nicht mehr
        if (selection != null) dropSelection();
        edit.add(step);
        crop = null;
        changed();
    }

    private void straighten(double angle) {
        degrees.setText(String.format(java.util.Locale.ROOT, "%.1f°", angle));
        if (following) return;
        if (straightened == null && angle == 0) return;
        Step before = straightened;
        // Weiter gezogen wird das Bild vor dem Drehen gedreht, nicht das schon gedrehte noch einmal
        int[] size = before == null ? new int[]{shown.getWidth(), shown.getHeight()} : angles.get(before).size();
        int w = size[0];
        int h = size[1];
        Step now = Step.reshape(img -> ImageOps.straighten(img, angle), a -> a.straightened(angle, w, h), a -> a.upright(angle, w, h));
        angles.put(now, new Angle(angle, size));
        straightened = now;
        if (before == null) {
            add(now);
        } else {
            edit.amend(before, now);
            crop = null;
            changed();
        }
    }

    /** Winkel und Bildgroesse vor dem Drehen, je Schritt des Reglers "Straighten". */
    private record Angle(double degrees, int[] size) {}

    /**
     * Der Regler zeigt den Winkel des letzten Schritts, wenn das ein Geraderichten ist, sonst 0. So springt er bei
     * Rueckgaengig und Wiederholen mit, und weiteres Ziehen aendert diesen Schritt statt noch einmal zu drehen.
     */
    private void followStraighten() {
        Step latest = edit.steps().stream().filter(angles::containsKey).filter(edit::isLatest).findFirst().orElse(null);
        straightened = latest;
        following = true;
        try {
            straighten.setValue(latest == null ? 0 : angles.get(latest).degrees());
        } finally {
            following = false;
        }
    }

    private void resetStraighten() {
        // Dieser Schritt ist abgeschlossen, der Regler nimmt ihn nicht wieder auf
        if (straightened != null) angles.remove(straightened);
        straightened = null;
        following = true;
        try {
            straighten.setValue(0);
        } finally {
            following = false;
        }
    }

    /** Die Schritte sind anders: Knoepfe nachziehen und das Bild neu berechnen. */
    private void changed() {
        modified.set(edit.modified());
        undo.setDisable(!edit.canUndo());
        redo.setDisable(!edit.canRedo());
        save.setDisable(!modified.get());
        if (selected != null && !edit.steps().contains(selected)) selected = null;
        style.follow();
        if (develop != null) develop.follow(edit.developed());
        followStraighten();
        render();
    }

    private record Picture(BufferedImage pixels, Image image, int[][] histogram) {}

    /** Hoechstens eine Berechnung gleichzeitig; kommt waehrenddessen etwas dazu, folgt danach genau eine mit dem neuesten Stand. */
    private void render() {
        if (rendering) {
            outdated = true;
            return;
        }
        rendering = true;
        List<Step> wanted = peeked == null ? edit.steps() : edit.styled(peeked);
        Async.run(() -> {
            BufferedImage pixels = edit.render(wanted);
            return new Picture(pixels, SwingFXUtils.toFXImage(pixels, null), Develop.histogram(pixels));
        }, p -> {
            rendering = false;
            shown = p.pixels();
            style.histogram(p.histogram());
            resize.follow(shown.getWidth(), shown.getHeight());
            if (!comparing) stage.replace(p.image());
            if ("save".equals(studio.shown())) saveAs.measure();
            if (split.on()) showSplit();
            draw();
            if (outdated) {
                outdated = false;
                render();
            }
        }, t -> {
            rendering = false;
            outdated = false;
            app.workspace().toast("That didn't work: " + Texts.message(t), Tone.ERROR);
            if (!edit.canUndo()) return;
            edit.undo(); // etwa zu wenig Speicher fuer die neue Groesse
            changed();
        });
    }

    private void compare(boolean on) {
        comparing = on;
        if (on) stage.replace(originalImage);
        else render();
    }

    /** Links vom Schieber steht das Bild ohne Farben und ohne die KI, aber genauso zugeschnitten und beschriftet. */
    private void showSplit() {
        List<Step> plain = edit.unedited();
        Async.run(() -> SwingFXUtils.toFXImage(edit.renderAside(plain), null), image -> {
            if (split.on()) split.show(true, image);
        });
    }

    private void draw() {
        split.place();
        areas.draw();
        String size = shown.getWidth() + " × " + shown.getHeight() + "   ·   " + Math.round(stage.zoomProperty().get() * 100) + " %";
        info.setText(crop == null ? size : size + "   ·   crop " + crop.toBox().width() + " × " + crop.toBox().height());
        overlay.clear();
        if (comparing) return;
        if (selection != null) overlay.tint(selection.tint(), shown.getWidth(), shown.getHeight());
        else if (areas.active()) {
            javafx.scene.image.Image red = style.highlighted(shown.getWidth(), shown.getHeight());
            if (red != null) overlay.tint(red, shown.getWidth(), shown.getHeight());
        }
        if (crop != null) overlay.crop(crop, shown.getWidth(), shown.getHeight());
        if (selected != null) overlay.selection(ImageOps.bounds(selected.mark()));
        if (underMouse != null && underMouse != selected && edit.steps().contains(underMouse)) overlay.hover(ImageOps.bounds(underMouse.mark()));
        if (!path.isEmpty()) {
            if (tool.redaction != null) overlay.selection(corners());
            else if (tool == Tool.ERASE) overlay.mark(new Mark(Shape.PEN, path, taking ? 0xFFFFFFFF : ERASER, thickness.getValue() * BRUSH_SCALE, null));
            else overlay.mark(mark(path, null));
        }
        if (typing != null) placeText();
        if (tool == Tool.ERASE && mouse != null) overlay.brush(mouse.getX(), mouse.getY(), thickness.getValue() * BRUSH_SCALE / 2);
    }

    // ---------------------------------------------------------------- Maus

    private double reach() {
        return REACH / stage.zoomProperty().get();
    }

    private void hover(double x, double y) {
        if (areas.active()) {
            stage.setCursor(areas.cursor(x, y));
            return;
        }
        if (tool == Tool.ERASE) {
            mouse = stage.toImage(x, y);
            draw();
            return;
        }
        if (tool == Tool.MOVE) {
            Point2D p = stage.toImage(x, y);
            Step at = edit.markAt(p.getX(), p.getY(), reach());
            stage.setCursor(at == null ? Cursor.DEFAULT : Cursor.HAND);
            if (at != underMouse) {
                underMouse = at;
                draw();
            }
            return;
        }
        if (tool != Tool.CROP) return;
        Point2D p = stage.toImage(x, y);
        CropBox.Grip g = crop == null ? null : crop.gripAt(p.getX(), p.getY(), reach());
        stage.setCursor(g == null ? Cursor.CROSSHAIR : ImageOverlay.cursor(g));
    }

    private void pressed(MouseEvent e) {
        boolean wrote = typing != null;
        commitText();
        focus();
        from = null;
        if (comparing) return;
        if (areas.active() && areas.pressed(e.getX(), e.getY())) return;
        if (e.getButton() != MouseButton.PRIMARY) {
            stage.startPan(e);
            return;
        }
        from = stage.toImage(e.getX(), e.getY());
        path.clear();
        taking = e.isAltDown();
        switch (tool) {
            case MOVE -> {
                selected = edit.markAt(from.getX(), from.getY(), reach());
                if (selected == null) stage.startPan(e);
                if (selected == null && e.getClickCount() == 2) stage.fitToWindow();
            }
            case CROP -> {
                grip = crop == null ? null : crop.gripAt(from.getX(), from.getY(), reach());
                if (grip == null) crop = null;
            }
            case PICK -> pick(from);
            case TEXT -> {
                if (!wrote) startText(from); // der erste Klick daneben schliesst nur das vorige Feld
            }
            case STEP -> add(Step.mark(mark(List.of(point(from)), String.valueOf(edit.nextNumber()))));
            default -> path.add(point(from));
        }
        draw();
    }

    private static double[] point(Point2D p) {
        return new double[]{p.getX(), p.getY()};
    }

    private void dragged(MouseEvent e) {
        if (comparing) return;
        if (areas.holding()) {
            areas.dragged(e.getX(), e.getY());
            return;
        }
        if (from == null || tool == Tool.MOVE && selected == null) {
            stage.pan(e);
            return;
        }
        Point2D p = stage.toImage(e.getX(), e.getY());
        mouse = p;
        if (tool == Tool.MOVE) {
            overlay.clear();
            overlay.selection(ImageOps.bounds(moved(p)));
            return;
        }
        if (tool == Tool.CROP) dragCrop(p);
        else if (!path.isEmpty()) path.add(point(p));
        draw();
    }

    /** Die ausgewaehlte Markierung, von der gedrueckten Stelle nach p geschoben. */
    private Mark moved(Point2D p) {
        return ImageEdit.moved(selected.mark(), p.getX() - from.getX(), p.getY() - from.getY());
    }

    private void dragCrop(Point2D p) {
        double r = ratio.getValue().value();
        if (grip == null) {
            crop = CropBox.between(from.getX(), from.getY(), p.getX(), p.getY(), r, shown.getWidth(), shown.getHeight());
        } else {
            crop = crop.drag(grip, p.getX() - from.getX(), p.getY() - from.getY(), r, shown.getWidth(), shown.getHeight());
            from = p;
        }
    }

    private void released(MouseEvent e) {
        areas.released();
        if (from == null) return;
        Point2D p = stage.toImage(e.getX(), e.getY());
        if (tool == Tool.MOVE && selected != null && from.distance(p) > 1 / stage.zoomProperty().get()) {
            Step moved = Step.mark(moved(p));
            edit.replace(selected, moved);
            selected = moved;
            changed();
        } else if (path.size() > 1 || tool == Tool.ERASE && path.size() == 1) {
            // Mit dem Pinsel setzt schon ein Klick einen Tupfer
            finishShape();
        }
        from = null;
        path.clear();
        draw();
    }

    /** Links, oben, rechts, unten des gezogenen Bereichs. */
    private double[] corners() {
        double[] a = path.get(0);
        double[] b = path.get(path.size() - 1);
        return new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    private void finishShape() {
        if (tool == Tool.ERASE) {
            if (selection == null) selection = Selection.painted(shown.getWidth(), shown.getHeight());
            selection.paint(path, thickness.getValue() * BRUSH_SCALE, shown.getWidth(), shown.getHeight(), !taking);
            showSelection();
            return;
        }
        double[] c = corners();
        if (tool.redaction != null) {
            ImageOps.Box box = ImageOps.Box.of(c[0], c[1], c[2], c[3]);
            Redaction how = tool.redaction;
            add(Step.paint(img -> ImageOps.redact(img, box, how)));
        } else if (tool == Tool.PEN || Math.max(c[2] - c[0], c[3] - c[1]) >= 2) {
            add(Step.mark(mark(path, null)));
        }
    }

    private Mark mark(List<double[]> points, String text) {
        boolean letters = tool.shape == Shape.TEXT || tool.shape == Shape.STEP;
        List<double[]> used = tool.shape == Shape.PEN || points.size() < 2 ? points : List.of(points.get(0), points.get(points.size() - 1));
        return new Mark(tool.shape, used, awtColor().getRGB(), thickness.getValue() * (letters ? TEXT_SCALE : 1), text);
    }

    private java.awt.Color awtColor() {
        Color c = color.getValue();
        return new java.awt.Color((float) c.getRed(), (float) c.getGreen(), (float) c.getBlue(), (float) c.getOpacity());
    }

    private void pick(Point2D p) {
        if (p.getX() < 0 || p.getY() < 0 || p.getX() >= shown.getWidth() || p.getY() >= shown.getHeight()) return;
        String hex = ImageOps.hex(shown, (int) p.getX(), (int) p.getY());
        Ui.copy(hex);
        color.setValue(Color.web(hex));
        java.awt.Color c = java.awt.Color.decode(hex);
        app.workspace().toast("Copied " + hex + "   rgb(" + c.getRed() + ", " + c.getGreen() + ", " + c.getBlue() + ")", Tone.SUCCESS);
    }

    private void addBorder() {
        java.awt.Color background = awtColor();
        int padding = Math.max(16, Math.max(shown.getWidth(), shown.getHeight()) / 25);
        int w = shown.getWidth();
        int h = shown.getHeight();
        ImageOps.Box around = new ImageOps.Box(-padding, -padding, w + 2 * padding, h + 2 * padding);
        add(Step.reshape(img -> ImageOps.frame(img, padding, background, padding / 4, true), a -> a.cropped(around, w, h)));
    }

    // ---------------------------------------------------------------- Text

    private void startText(Point2D at) {
        typing = new TextField();
        typing.setPromptText("Type, Enter to place");
        typing.getStyleClass().add("media-text");
        typing.setUserData(at);
        typing.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) commitText();
            else if (e.getCode() == KeyCode.ESCAPE) dropText();
            else return;
            focus();
            e.consume();
        });
        stage.overlay(typing);
        placeText();
        typing.requestFocus();
    }

    private void placeText() {
        Point2D at = (Point2D) typing.getUserData();
        Point2D p = stage.toStage(at.getX(), at.getY());
        typing.resizeRelocate(p.getX(), p.getY(), 220, 30);
    }

    private void dropText() {
        stage.getChildren().remove(typing);
        typing = null;
    }

    private void commitText() {
        if (typing == null) return;
        String text = typing.getText().strip();
        Point2D at = (Point2D) typing.getUserData();
        dropText();
        if (!text.isEmpty()) add(Step.mark(mark(List.of(point(at)), text)));
    }

    // ---------------------------------------------------------------- Befehle

    @Override
    public void command(String command) {
        if (thinking != null) {
            if ("cancel".equals(command)) stopThinking();
            return;
        }
        switch (command) {
            case "undo", "redo" -> {
                commitText();
                if (selection != null) {
                    // Erst die Pinselstriche, dann die Auswahl selbst
                    if (!"undo".equals(command)) return;
                    if (selection.undo()) showSelection();
                    else dropSelection();
                    return;
                }
                if ("undo".equals(command)) edit.undo();
                else edit.redo();
                crop = null;
                changed();
            }
            case "apply" -> {
                if (selection != null) {
                    useSelection();
                    return;
                }
                if (crop == null) return;
                ImageOps.Box box = crop.toBox();
                int w = shown.getWidth();
                int h = shown.getHeight();
                add(Step.reshape(img -> ImageOps.crop(img, box), a -> a.cropped(box, w, h)));
                select(Tool.MOVE);
            }
            case "cancel" -> {
                if (selection != null) {
                    dropSelection();
                    return;
                }
                if (crop == null) select(Tool.MOVE);
                crop = null;
                draw();
            }
            case "delete" -> {
                if (selected == null) return;
                edit.remove(selected);
                changed();
            }
            case "save" -> save();
            case "saveAs" -> studio.toggle("save");
            case "adjust", StylePanel.LOOKS -> studio.toggle(StylePanel.LOOKS);
            case StylePanel.LIGHT, StylePanel.COLOR, StylePanel.EFFECTS, StylePanel.AREAS -> studio.toggle(command);
            case "enhance" -> studio.toggle("size");
            case "ai" -> studio.toggle("ai");
            case "compare" -> {
                splitButton.setSelected(!split.on());
                split.show(splitButton.isSelected(), null);
                if (split.on()) showSplit();
                focus();
            }
            default -> { } // Befehle fuer Video und Audio
        }
    }

    private void cancel() {
        commitText();
        if (modified.get() && !app.workspace().confirm("Discard changes", "Discard your changes to " + Texts.name(file) + "?", "Discard")) return;
        stopThinking(); // sonst rechnete die KI fuer einen Editor weiter, den es nicht mehr gibt
        leave.run();
    }

    // ---------------------------------------------------------------- Speichern

    private void save() {
        commitText();
        if (!modified.get()) return;
        Format format = ImageFiles.writable(file);
        if (format == null) {
            askFormat();
            return;
        }
        String kept = Trash.available() ? "The original goes to the recycle bin." : "There is no recycle bin here, the original will be gone.";
        if (app.workspace().confirm("Save image", "Overwrite " + Texts.name(file) + "? " + kept, "Overwrite")) write(file, format, ImageFiles.QUALITY);
    }

    private void chooseName(Format format, double quality) {
        commitText();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save image as");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.setInitialFileName(Texts.name(ImageFiles.copyName(file, format.extension())));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.toString(), "*." + format.extension()));
        File chosen = dev.gimbal.ui.Native.save(chooser, getScene().getWindow());
        if (chosen != null) saveAs(chosen.toPath(), format, quality);
    }

    /** Nach einer vorhandenen Datei hat das Auswahlfenster schon gefragt, nach den Dateien eines PNG-Satzes nicht. */
    public void saveAs(Path target, Format format, double quality) {
        List<Path> there = ImageFiles.existing(target, format);
        if (format == Format.PNG_SET && !there.isEmpty() && !app.workspace().confirm("Save image", "Overwrite "
                + Texts.count(there.size(), "existing file", "existing files") + ", such as " + Texts.name(there.get(0)) + "?", "Overwrite")) return;
        write(target, format, quality);
    }

    private void write(Path target, Format format, double quality) {
        List<Step> steps = edit.steps();
        Activity.Task task = app.activity.start("Saving " + Texts.name(target) + " …");
        Async.run(() -> {
            ImageFiles.write(edit.render(steps), target, format, quality);
            return null;
        }, x -> {
            task.done("Saved " + Texts.name(target));
            app.workspace().toast("Saved " + Texts.name(target), Tone.SUCCESS);
            // Symbole sind nur ein Abzug; das Bild selbst ist damit nicht gesichert
            if (format == Format.ICO || format == Format.PNG_SET) return;
            edit.saved(steps);
            modified.set(edit.modified());
            save.setDisable(!modified.get());
            if (modified.get()) return; // inzwischen weitergearbeitet
            leave.run();
            if (!target.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) app.workspace().openFile(target);
        }, t -> {
            task.failed("Couldn't save " + Texts.name(target));
            app.workspace().toast("Couldn't save " + Texts.name(target) + ": " + Texts.message(t), Tone.ERROR);
        });
    }

    @Override
    public boolean confirmClose() {
        commitText();
        boolean close = !modified.get() || switch (Dialogs.askSave(app.workspace().scene(), Texts.name(file))) {
            case SAVE -> saveNow();
            case DISCARD -> true;
            case CANCEL -> false;
        };
        // Erst wenn der Tab wirklich zugeht: Wer abbricht, will auch das Ergebnis der KI noch
        if (close) stopThinking();
        return close;
    }

    /** Speichert sofort, das Fenster wartet so lange: Danach ist der Tab zu, vielleicht auch Gimbal. */
    public boolean saveNow() {
        Format format = ImageFiles.writable(file);
        if (format == null) {
            askFormat();
            return false;
        }
        try {
            ImageFiles.write(edit.render(), file, format, ImageFiles.QUALITY);
            edit.saved(edit.steps());
            return true;
        } catch (IOException | RuntimeException e) {
            app.workspace().toast("Couldn't save " + Texts.name(file) + ": " + Texts.message(e), Tone.ERROR);
            return false;
        }
    }
}
