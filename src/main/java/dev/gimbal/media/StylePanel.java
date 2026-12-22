package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.media.Grade.Group;
import dev.gimbal.media.Grade.Hue;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.Grade.Wheel;
import dev.gimbal.media.Style.Look;
import dev.gimbal.ui.Ui;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleFunction;

/**
 * Die Seiten Looks, Light, Color, Effects und Areas, fuer Bilder und Videos dieselben. Sie halten selbst keinen Stand:
 * Sie zeigen den des Bildes und melden, was der Nutzer aendern will.
 */
final class StylePanel implements AreaHandles.Subject {
    /** Das Bild oder Video, um das es geht. */
    interface Subject {
        Style style();

        /** @param amend gehoert noch zur vorigen Aenderung: Einmal ziehen ist einmal rueckgaengig */
        void change(Style next, boolean amend);

        /** Zeigt ein Aussehen nur zum Ausprobieren; null = wieder das echte. */
        void peek(Style style);
    }

    static final String LOOKS = "looks";
    static final String LIGHT = "light";
    static final String COLOR = "color";
    static final String EFFECTS = "effects";
    static final String AREAS = "areas";

    private static final int THUMB = 170;
    /** Breite durch Hoehe der Karten. */
    private static final double SHAPE = 1.5;
    /** So nah an der Mitte rastet ein Regler auf 0 ein. */
    private static final double SNAP = 0.02;
    private static final long TOGETHER_NANOS = 900_000_000L;
    private static final String ALL = "All";
    /** Laengere Seite der roten Vorschau von Kreisen und Verlaeufen. */
    private static final int TINT = 480;

    private final AppContext app;
    private final Subject subject;
    private final Looks looks;
    private final Map<Param, Slider> sliders = new EnumMap<>(Param.class);
    private final Slider strength = new Slider(0, 1.5, 1);
    private final Node strengthRow = MediaUi.slider("Strength", strength, 1, v -> Math.round(v * 100) + " %");
    private final FlowPane moods = new FlowPane(5, 5);
    private final FlowPane cards = new FlowPane(8, 8);
    private final Map<Look, Button> cardOf = new LinkedHashMap<>();
    private String mood = ALL;

    private final HistogramView histogram;
    private final CurveView curve;
    private final List<ColorWheel> wheels = new ArrayList<>();
    private Hue mixed = Hue.RED;
    private final Slider mixedHue = new Slider(-1, 1, 0);
    private final Slider mixedSaturation = new Slider(-1, 1, 0);
    private final Slider mixedLightness = new Slider(-1, 1, 0);

    private final VBox areaList = new VBox(4);
    private final VBox areaFields = new VBox(12);
    private final Map<Param, Slider> areaSliders = new EnumMap<>(Param.class);
    private final CheckBox inverted = new CheckBox("Everywhere else instead");
    private final CheckBox overlay = new CheckBox("Show the area in red");
    /** Der Bereich, ueber dessen Zeile die Maus steht; -1 = keiner. */
    private int hovered = -1;
    /** Der Editor zeigt Bereiche rot; beim Video nicht. */
    private boolean red;
    /** Die rote Vorschau des zuletzt gezeigten Bereichs, er ist unveraenderlich. */
    private Area tinted;
    private javafx.scene.image.Image tint;
    private final FlowPane ideas = new FlowPane(6, 6);
    private int area = -1;
    /** Zieht die Griffe auf dem Bild nach. */
    private Runnable areasMoved = () -> { };

    /** Verkleinert und unbearbeitet; Grundlage der kleinen Vorschauen und von "Auto". */
    private BufferedImage picture;
    /** Die Regler werden nachgezogen, nicht vom Nutzer bewegt. */
    private boolean showing;
    /** Der Regler, an dem gerade gezogen wird und der schon etwas geaendert hat. */
    private Slider dragging;
    /** Der Regler, der zuletzt mit einer Taste bewegt wurde; schnelle Schritte hintereinander sind einer. */
    private Slider pressed;
    private long pressedAt;
    /** Die Aenderung kommt gerade von einem Regler hier. */
    private boolean own;
    private long asked;

    StylePanel(AppContext app, Subject subject) {
        this.app = app;
        this.subject = subject;
        looks = new Looks(app.dirs.root().resolve("looks.json"));
        for (Param p : Param.values()) {
            if (p.group != Group.LIGHT && p.group != Group.COLOR && p.group != Group.EFFECTS && p.group != Group.DETAIL) continue;
            Slider s = slider(p);
            sliders.put(p, s);
            listen(s, v -> subject.style().with(p, v));
        }
        for (Param p : Area.PARAMS) {
            Slider s = slider(p);
            areaSliders.put(p, s);
            listen(s, v -> {
                Area a = areas().get(area);
                return withArea(area, a.with(a.grade().with(p, v)));
            });
        }
        listen(strength, v -> subject.style().strong(v));
        listen(mixedHue, v -> subject.style().with(mixed.shift(), v));
        listen(mixedSaturation, v -> subject.style().with(mixed.saturation(), v));
        listen(mixedLightness, v -> subject.style().with(mixed.lightness(), v));
        CurveView.Change own = (next, amend) -> subject.change(subject.style().with(next), amend);
        curve = new CurveView(() -> subject.style().own(), own);
        for (Wheel w : Wheel.values()) wheels.add(new ColorWheel(w, () -> subject.style().own(), own));
        histogram = new HistogramView(new HistogramView.Pull() {
            @Override
            public double value(Param p) {
                return subject.style().own().get(p);
            }

            @Override
            public void change(Param p, double value, boolean amend) {
                subject.change(subject.style().with(p, value), amend);
            }
        });
        inverted.setOnAction(e -> {
            if (!showing && area >= 0) change(area, areas().get(area).invert(), false);
        });
    }

    private static Slider slider(Param p) {
        Slider s = new Slider(p.min, 1, 0);
        switch (p) {
            case TEMPERATURE -> MediaUi.track(s, "#4a7dff", "#8f98a8", "#ffb347");
            case TINT -> MediaUi.track(s, "#3ecf6e", "#8f98a8", "#e05adf");
            case SATURATION, VIBRANCE -> MediaUi.track(s, "#7a808c", "#8f98a8", "#d9704f", "#e0457b");
            default -> { }
        }
        return s;
    }

    private void listen(Slider s, DoubleFunction<Style> next) {
        s.valueProperty().addListener((o, a, value) -> {
            if (showing) return;
            // Nur beim Ziehen: Mit den Pfeiltasten kaeme man sonst nie von der 0 weg
            double v = s.isValueChanging() && Math.abs(value.doubleValue()) < SNAP ? 0 : value.doubleValue();
            long now = System.nanoTime();
            boolean amend = dragging == s || pressed == s && now - pressedAt < TOGETHER_NANOS;
            dragging = s.isValueChanging() ? s : null;
            // Nicht isFocused: Das gilt nur, solange das ganze Fenster vorn liegt
            boolean typing = s.getScene() != null && s.getScene().getFocusOwner() == s;
            pressed = typing && dragging == null ? s : null;
            pressedAt = now;
            own = true;
            subject.change(next.apply(v), amend);
            own = false;
        });
        s.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) dragging = null;
        });
    }

    // ---------------------------------------------------------------- Aufbau

    /** Haengt die fuenf Seiten ein. @param more weitere Regler unten auf der Seite Effects */
    void addTo(Studio studio, Node... more) {
        studio.page(LOOKS, "fth-image", "Looks", "Ready-made looks for the whole picture (1)", looksPage());
        studio.page(LIGHT, "fth-sun", "Light", "Exposure, contrast and the curve (2)", lightPage());
        studio.page(COLOR, "fth-droplet", "Color", "Temperature, color wheels, single colors (3)", colorPage());
        studio.page(EFFECTS, "fth-star", "Effects", "Glow, vignette, grain, sharpness (4)", effectsPage(more));
        studio.page(AREAS, "fth-target", "Areas", "Change only a part of the picture (5)", areasPage());
        studio.header(new VBox(histogram), LIGHT, COLOR);
        loadLooks();
        studio.shownProperty().addListener((o, a, id) -> subject.peek(null));
    }

    private Node looksPage() {
        cards.setPrefWrapLength(100); // so breit wie die Seite, nicht so breit wie alle Karten zusammen
        HBox buttons = new HBox(6, MediaUi.button("Save as look …", "fth-plus", "Keep the current settings as your own look", this::saveLook),
                Ui.spacer(), reset());
        return Studio.sheet("Looks", moods, strengthRow, cards, buttons);
    }

    private Button reset() {
        return MediaUi.button("Reset all", "fth-rotate-ccw", "Remove the look and set everything to 0", () -> subject.change(Style.NONE, false));
    }

    private Node lightPage() {
        Button auto = Ui.button("Auto", "fth-zap", this::auto);
        auto.setTooltip(Ui.tooltip("Improve light and colors automatically"));
        auto.setFocusTraversable(false);
        HBox head = new HBox(6, auto, Ui.spacer(), reset());
        return Studio.sheet("Light", rows(head, rows(Group.LIGHT), MediaUi.line(), curve));
    }

    private Node colorPage() {
        HBox dots = new HBox(4);
        dots.setAlignment(Pos.CENTER);
        ToggleGroup group = new ToggleGroup();
        for (Hue h : Hue.values()) {
            ToggleButton dot = new ToggleButton();
            double[] c = Grade.fromHsl(h.degrees, 0.75, 0.55);
            dot.setStyle(String.format(Locale.ROOT, "-gimbal-dot: rgb(%d,%d,%d);", Math.round(c[0] * 255), Math.round(c[1] * 255), Math.round(c[2] * 255)));
            dot.getStyleClass().add("color-dot");
            dot.setAccessibleText(h.title);
            dot.setTooltip(Ui.tooltip(h.title));
            dot.setFocusTraversable(false);
            dot.setToggleGroup(group);
            dot.setSelected(h == mixed);
            dot.setOnAction(e -> {
                mixed = h;
                colorMixer();
                follow();
            });
            dots.getChildren().add(dot);
        }
        Ui.keepOneSelected(group);
        colorMixer();
        HBox grading = new HBox(10);
        for (ColorWheel w : wheels) {
            HBox.setHgrow(w, Priority.ALWAYS);
            grading.getChildren().add(w);
        }
        return Studio.sheet("Color", rows(null, rows(Group.COLOR), MediaUi.line(), Ui.label("Color grading", "section-title"), grading,
                MediaUi.line(), Ui.label("Single colors", "section-title"), dots,
                percent("Hue", mixedHue), percent("Saturation", mixedSaturation), percent("Lightness", mixedLightness)));
    }

    /** Die drei Regler zeigen, wohin sie die gewaehlte Farbe schieben. */
    private void colorMixer() {
        double d = mixed.degrees;
        MediaUi.track(mixedHue, web(d - 30, 0.75, 0.55), web(d, 0.75, 0.55), web(d + 30, 0.75, 0.55));
        MediaUi.track(mixedSaturation, web(d, 0, 0.5), web(d, 0.45, 0.52), web(d, 0.95, 0.55));
        MediaUi.track(mixedLightness, web(d, 0.6, 0.18), web(d, 0.65, 0.5), web(d, 0.7, 0.85));
    }

    private static String web(double hue, double saturation, double lightness) {
        double[] c = Grade.fromHsl(hue, saturation, lightness);
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(c[0] * 255), Math.round(c[1] * 255), Math.round(c[2] * 255));
    }

    private Node effectsPage(Node... more) {
        List<Node> last = new ArrayList<>(List.of(MediaUi.line(), Ui.label("Detail", "section-title")));
        last.addAll(rows(Group.DETAIL));
        if (more.length > 0) last.add(MediaUi.line());
        last.addAll(List.of(more));
        return Studio.sheet("Effects", rows(null, rows(Group.EFFECTS), last.toArray(Node[]::new)));
    }

    private Node areasPage() {
        for (Area.Idea idea : Area.IDEAS) {
            Button b = Ui.button(idea.name(), idea.icon(), () -> addArea(idea.area()));
            b.setTooltip(Ui.tooltip(idea.help()));
            b.setFocusTraversable(false);
            ideas.getChildren().add(b);
        }
        areaFields.getChildren().addAll(MediaUi.line(), Ui.label("In this area", "section-title"));
        areaSliders.forEach((p, s) -> areaFields.getChildren().add(row(p, s)));
        overlay.setSelected(true);
        overlay.setFocusTraversable(false);
        overlay.setTooltip(Ui.tooltip("Red shows where the area works; hidden while you drag a slider"));
        overlay.selectedProperty().addListener((o, a, on) -> areasMoved.run());
        // Beim Ziehen will man die Wirkung sehen, nicht das Rot
        areaSliders.values().forEach(s -> s.valueChangingProperty().addListener((o, a, on) -> areasMoved.run()));
        areaFields.getChildren().addAll(inverted, overlay);
        areaFields.managedProperty().bind(areaFields.visibleProperty());
        return Studio.sheet("Areas", Ui.label("Changes only a part of the picture. Add an area, then drag its dots into place.", "muted", "wrap"),
                ideas, areaList, areaFields);
    }

    private static Node[] rows(Node first, List<Node> middle, Node... last) {
        List<Node> out = new ArrayList<>();
        if (first != null) out.add(first);
        out.addAll(middle);
        out.addAll(List.of(last));
        return out.toArray(Node[]::new);
    }

    private List<Node> rows(Group group) {
        List<Node> out = new ArrayList<>();
        sliders.forEach((p, s) -> {
            if (p.group == group) out.add(row(p, s));
        });
        return out;
    }

    private static Node row(Param p, Slider s) {
        return p == Param.EXPOSURE ? MediaUi.slider(p.title, s, 0, v -> String.format(Locale.ROOT, "%+.1f EV", v * 2)) : percent(p.title, s);
    }

    private static Node percent(String name, Slider slider) {
        return MediaUi.slider(name, slider, 0, v -> String.valueOf(Math.round(v * 100)));
    }

    // ---------------------------------------------------------------- Nachziehen

    /** Zeigt den jetzigen Stand, etwa nach Rueckgaengig. */
    void follow() {
        // Rueckgaengig oder etwas anderes: Der naechste Tastendruck beginnt einen neuen Schritt, sonst aenderte er den alten Stand
        if (!own) pressed = null;
        Style style = subject.style();
        showing = true;
        sliders.forEach((p, s) -> show(s, style.own().get(p)));
        show(strength, style.strength());
        show(mixedHue, style.own().get(mixed.shift()));
        show(mixedSaturation, style.own().get(mixed.saturation()));
        show(mixedLightness, style.own().get(mixed.lightness()));
        strengthRow.setDisable(style.look().equals(Look.ORIGINAL));
        curve.draw();
        wheels.forEach(ColorWheel::draw);
        followAreas();
        showing = false;
        markChosen();
    }

    /** Der Regler unter der Maus bleibt, wo er ist; sonst zuckte er beim Einrasten. */
    private void show(Slider s, double v) {
        if (dragging != s && !s.isValueChanging()) s.setValue(v);
    }

    private void markChosen() {
        Look chosen = subject.style().look();
        cardOf.forEach((look, card) -> {
            card.getStyleClass().remove("active");
            if (look.name().equals(chosen.name())) card.getStyleClass().add("active");
        });
    }

    /** Das unbearbeitete Bild fuer die kleinen Vorschauen. */
    void picture(BufferedImage image) {
        double factor = Math.min(1, 400.0 / Math.max(image.getWidth(), image.getHeight()));
        Async.run(() -> ImageOps.resize(image, (int) Math.round(image.getWidth() * factor), (int) Math.round(image.getHeight() * factor)), small -> {
            picture = small;
            drawCards();
        });
    }

    void histogram(int[][] counts) {
        histogram.show(counts);
    }

    // ---------------------------------------------------------------- Bereiche

    void onAreasMoved(Runnable r) {
        areasMoved = r;
    }

    /**
     * Bietet an, das Motiv oder den Hintergrund von der KI finden zu lassen, wie "Select Subject" in Lightroom.
     *
     * @param find bekommt true fuer den Hintergrund
     */
    void canFind(java.util.function.Consumer<Boolean> find) {
        Button subjectButton = Ui.button("Subject", "fth-user", () -> find.accept(false), "ai-button");
        subjectButton.setTooltip(Ui.tooltip("The AI finds the main person or thing"));
        Button backgroundButton = Ui.button("Background", "fth-image", () -> find.accept(true), "ai-button");
        backgroundButton.setTooltip(Ui.tooltip("The AI finds everything behind the subject"));
        for (Button b : new Button[]{subjectButton, backgroundButton}) {
            b.setFocusTraversable(false);
            b.setDisable(!dev.gimbal.ai.Vision.available());
        }
        ideas.getChildren().addAll(0, List.of(subjectButton, backgroundButton));
        red = true;
    }

    /**
     * Rot, wo der Bereich wirkt, ueber den die Maus faehrt, sonst der ausgewaehlte. Waehrend ein Regler gezogen wird,
     * keiner.
     *
     * @param width Breite und height Hoehe des Bildes, damit Kreise rund bleiben
     * @return null = nichts zu zeigen
     */
    javafx.scene.image.Image highlighted(int width, int height) {
        List<Area> all = areas();
        int i = hovered >= 0 ? hovered : overlay.isSelected() && areaSliders.values().stream().noneMatch(Slider::isValueChanging) ? area : -1;
        if (i < 0 || i >= all.size()) return null;
        Area a = all.get(i);
        if (a.kind() == Area.Kind.MASK && a.mask() != null) return a.mask().tint(a.inverted());
        if (!a.equals(tinted)) {
            // Klein gerechnet: Kreise und Verlaeufe sind weich, das reicht fuer die Vorschau
            double s = Math.min(1, (double) TINT / Math.max(width, height));
            int w = Math.max(1, (int) Math.round(width * s));
            int h = Math.max(1, (int) Math.round(height * s));
            int[] px = a.mask(w, h).getRGB(0, 0, w, h, null, 0, w);
            byte[] levels = new byte[px.length];
            for (int p = 0; p < px.length; p++) levels[p] = (byte) px[p];
            tint = Selection.tint(levels, w, h, false);
            tinted = a;
        }
        return tint;
    }

    private void hover(int index) {
        hovered = index;
        areasMoved.run();
    }

    @Override
    public List<Area> areas() {
        return subject.style().areas();
    }

    @Override
    public int selected() {
        return area;
    }

    @Override
    public void select(int index) {
        area = index;
        follow();
        areasMoved.run();
    }

    private Style withArea(int index, Area next) {
        List<Area> all = new ArrayList<>(areas());
        if (next == null) all.remove(index);
        else if (index == all.size()) all.add(next);
        else all.set(index, next);
        return subject.style().with(all);
    }

    @Override
    public void change(int index, Area next, boolean amend) {
        subject.change(withArea(index, next), amend);
    }

    private static String title(Area a) {
        return switch (a.kind()) {
            case LINEAR -> "Gradient";
            case RADIAL -> a.inverted() ? "Around a circle" : "Circle";
            case MASK -> a.inverted() ? "Background" : "Subject";
        };
    }

    /** Fuegt fertige Bereiche als einen Schritt hinzu und waehlt den letzten aus. */
    void addAreas(List<Area> more) {
        List<Area> all = new ArrayList<>(areas());
        all.addAll(more);
        area = all.size() - 1;
        subject.change(subject.style().with(all), false);
    }

    private void addArea(Area a) {
        area = areas().size();
        change(area, a, false);
    }

    private void deleteArea(int gone) {
        hovered = -1;
        // Ausgewaehlt bleibt derselbe Bereich, sonst der davor
        if (areas().size() == 1) area = -1;
        else if (area >= gone) area = Math.max(0, area - 1);
        change(gone, null, false);
    }

    private void followAreas() {
        List<Area> all = areas();
        if (area >= all.size()) area = all.size() - 1;
        areaList.getChildren().clear();
        for (int i = 0; i < all.size(); i++) {
            int index = i;
            Area a = all.get(i);
            Button b = MediaUi.button((i + 1) + "   " + title(a),
                    a.kind() == Area.Kind.LINEAR ? "fth-sunset" : a.kind() == Area.Kind.MASK ? "fth-user" : "fth-circle", "Select this area", () -> select(index));
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            Button delete = Ui.iconButton("fth-trash-2", "Delete area " + (i + 1), () -> deleteArea(index));
            HBox row = new HBox(2, b, delete);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("area-row");
            if (i == area) row.getStyleClass().add("active");
            row.setOnMouseEntered(e -> hover(index));
            row.setOnMouseExited(e -> hover(-1));
            areaList.getChildren().add(row);
        }
        areaFields.setVisible(area >= 0);
        if (area >= 0) {
            areaSliders.forEach((p, s) -> show(s, all.get(area).grade().get(p)));
            inverted.setSelected(all.get(area).inverted());
        }
        overlay.setVisible(red && area >= 0);
        areasMoved.run();
    }

    // ---------------------------------------------------------------- Looks

    private void loadLooks() {
        Async.run(looks::all, all -> {
            cardOf.clear();
            for (Look look : all) cardOf.put(look, card(look));
            showMoods();
            markChosen();
            drawCards();
        }, t -> app.workspace().toast("Couldn't read your looks: " + Texts.message(t), Tone.WARNING));
    }

    private void showMoods() {
        List<String> names = new ArrayList<>(List.of(ALL));
        cardOf.keySet().stream().map(Look::mood).filter(m -> !m.isEmpty()).distinct().forEach(names::add);
        if (!names.contains(mood)) mood = ALL;
        moods.getChildren().clear();
        for (String name : names) {
            Button b = new Button(name);
            b.setFocusTraversable(false);
            b.getStyleClass().add("chip");
            if (name.equals(mood)) b.getStyleClass().add("active");
            b.setOnAction(e -> {
                mood = name;
                showMoods();
            });
            moods.getChildren().add(b);
        }
        cards.getChildren().clear();
        cardOf.forEach((look, card) -> {
            if (ALL.equals(mood) || look.mood().isEmpty() || look.mood().equals(mood)) cards.getChildren().add(card);
        });
    }

    private Button card(Look look) {
        Button card = new Button(look.name());
        card.setMnemonicParsing(false);
        card.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        card.getStyleClass().add("look-card");
        card.setFocusTraversable(false);
        Label name = Ui.label(look.name(), "look-name");
        name.setMaxWidth(Double.MAX_VALUE);
        ImageView view = new ImageView();
        // Immer zwei nebeneinander, so breit die Seite auch ist
        card.prefWidthProperty().bind(cards.widthProperty().subtract(10).divide(2));
        view.fitWidthProperty().bind(card.prefWidthProperty().subtract(4));
        view.fitHeightProperty().bind(view.fitWidthProperty().divide(SHAPE));
        StackPane box = new StackPane(view, name);
        StackPane.setAlignment(name, Pos.BOTTOM_LEFT);
        card.setGraphic(box);
        card.setUserData(view);
        card.setOnMouseEntered(e -> subject.peek(subject.style().with(look)));
        card.setOnMouseExited(e -> subject.peek(null));
        card.setOnAction(e -> subject.change(subject.style().with(look), false));
        if (look.custom()) {
            card.setContextMenu(new ContextMenu(Ui.menuItem("Delete this look", "fth-trash-2", () -> Async.run(() -> {
                looks.delete(look.name());
                return null;
            }, x -> loadLooks(), t -> app.workspace().toast("Couldn't delete the look: " + Texts.message(t), Tone.ERROR)))));
        }
        return card;
    }

    /** Jede Karte zeigt das eigene Bild in ihrem Look. */
    private void drawCards() {
        if (picture == null || cardOf.isEmpty()) return;
        long run = ++asked;
        // Alle Karten im selben Format, gleich ob hochkant oder quer
        double w = picture.getWidth();
        double h = picture.getHeight();
        double cut = Math.min(w, h * SHAPE);
        ImageOps.Box middle = new ImageOps.Box((int) ((w - cut) / 2), (int) ((h - cut / SHAPE) / 2), Math.max(1, (int) cut), Math.max(1, (int) (cut / SHAPE)));
        BufferedImage small = ImageOps.resize(ImageOps.crop(picture, middle), THUMB, (int) (THUMB / SHAPE));
        for (Map.Entry<Look, Button> e : cardOf.entrySet()) {
            Async.run(() -> (Image) SwingFXUtils.toFXImage(Develop.apply(small, e.getKey().grade()), null), image -> {
                if (run != asked) return;
                ImageView view = (ImageView) e.getValue().getUserData();
                view.setImage(image);
                view.setViewport(new Rectangle2D(0, 0, image.getWidth(), image.getHeight()));
            });
        }
    }

    private void saveLook() {
        Grade grade = subject.style().grade();
        if (grade.none()) {
            app.workspace().toast("Change something first, then save it as a look.", Tone.INFO);
            return;
        }
        app.workspace().prompt("Save look", "Name", "").ifPresent(name -> saveLook(name, grade));
    }

    private void saveLook(String name, Grade grade) {
        if (Looks.taken(name)) {
            app.workspace().toast("“" + name + "” comes with Gimbal, please choose another name.", Tone.WARNING);
            return;
        }
        Async.run(() -> looks.save(name, grade), look -> {
            app.workspace().toast("Saved the look “" + name + "”", Tone.SUCCESS);
            loadLooks();
        }, t -> app.workspace().toast("Couldn't save the look: " + Texts.message(t), Tone.ERROR));
    }

    private void auto() {
        if (picture == null) return;
        BufferedImage now = picture;
        Async.run(() -> Develop.auto(now), grade -> {
            if (grade.none()) app.workspace().toast("There is nothing to improve here.", Tone.INFO);
            else subject.change(subject.style().with(grade), false);
        });
    }
}
