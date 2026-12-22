package dev.gimbal.ui;

import dev.gimbal.core.Texts;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Tab-Leiste. Wird es eng, schrumpfen erst die Tabs; erst wenn alle ihre Mindestbreite haben, laesst sich
 * die Leiste mit dem Mausrad schieben. Sortieren per Ziehen, Schliessen per Mittelklick.
 */
final class TabStrip extends HBox {
    private static final double MIN_TAB = 92;
    private static final double MAX_TAB = 230;
    private static final double INDICATOR = 2;
    private static final double SLIDE_MS = 240;

    private final ObservableList<GimbalTab> tabs;
    /** Alle Tabs; die Leiste zeigt nur die des aktiven Space, sortiert wird aber in der ganzen Liste. */
    private final ObservableList<GimbalTab> source;
    private final ObjectProperty<GimbalTab> active;
    private final Consumer<GimbalTab> onClose;
    private final Function<GimbalTab, ContextMenu> menu;
    private final DropTarget target;
    private GimbalTab beside;

    /** Wohin ein Tab gezogen wird, wenn er die Leiste nach unten verlaesst. Koordinaten in der Szene. */
    interface DropTarget {
        void over(GimbalTab tab, double sceneX, double sceneY);

        /** @param previous der Tab, der vor dem Anklicken aktiv war */
        void drop(GimbalTab tab, GimbalTab previous, double sceneX, double sceneY);

        void cancel();
    }
    private final HBox row = new HBox();
    /** Die Linie ueber dem aktiven Tab; sie gleitet beim Wechsel hinueber, statt zu springen. */
    private final javafx.scene.layout.Region indicator = new javafx.scene.layout.Region();
    private final StackPane track = new StackPane(row, indicator);
    private final ScrollPane scroll = new ScrollPane(track);
    private final javafx.beans.property.DoubleProperty indicatorX = new javafx.beans.property.SimpleDoubleProperty();
    private final javafx.beans.property.DoubleProperty indicatorWidth = new javafx.beans.property.SimpleDoubleProperty();
    /** Der Kopf, dem die Linie folgt, wenn er breiter wird oder wandert. */
    private Header marked;
    private boolean sliding;
    private Runnable stopSlide = () -> { };
    // ChangeListener, nicht InvalidationListener: Der meldet sich nur wieder, wenn der Wert dazwischen gelesen wurde
    private final javafx.beans.value.ChangeListener<Number> follow = (o, a, b) -> placeIndicator(sliding);
    private final HBox trailing;
    private final Map<GimbalTab, Header> headers = new LinkedHashMap<>();

    TabStrip(ObservableList<GimbalTab> tabs, ObservableList<GimbalTab> source, ObjectProperty<GimbalTab> active, Consumer<GimbalTab> onClose,
             Function<GimbalTab, ContextMenu> menu, DropTarget target, Node... trailing) {
        this.tabs = tabs;
        this.source = source;
        this.active = active;
        this.onClose = onClose;
        this.menu = menu;
        this.target = target;
        this.trailing = new HBox(trailing);
        this.trailing.setAlignment(Pos.CENTER);
        this.trailing.setMinWidth(USE_PREF_SIZE);
        this.trailing.getStyleClass().add("tab-tools");
        getStyleClass().add("tab-strip");
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(0);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFitToHeight(true);
        scroll.setMinWidth(0);
        scroll.setOnScroll(e -> {
            double extra = row.getWidth() - scroll.getViewportBounds().getWidth();
            if (extra > 0) scroll.setHvalue(scroll.getHvalue() - (e.getDeltaY() + e.getDeltaX()) / extra);
        });
        track.setAlignment(Pos.TOP_LEFT);
        indicator.getStyleClass().add("tab-indicator");
        indicator.setManaged(false);
        indicator.setMouseTransparent(true);
        indicator.setVisible(false);
        javafx.beans.InvalidationListener draw = o -> indicator.resizeRelocate(indicatorX.get(), 0, indicatorWidth.get(), INDICATOR);
        indicatorX.addListener(draw);
        indicatorWidth.addListener(draw);
        getChildren().addAll(scroll, this.trailing);
        widthProperty().addListener((o, a, b) -> fit());
        tabs.addListener((ListChangeListener<GimbalTab>) c -> sync());
        active.addListener((o, a, b) -> select(b));
        sync();
    }

    private void sync() {
        // Auch Koepfe aus anderen Spaces behalten: Neue bei jedem Wechsel blieben ueber ihre Beobachter im Speicher
        headers.keySet().removeIf(t -> !source.contains(t));
        boolean first = headers.isEmpty();
        for (GimbalTab t : tabs) {
            if (headers.containsKey(t)) continue;
            Header h = new Header(t);
            headers.put(t, h);
            // Ein neuer Tab blendet ein und gleitet von oben an seinen Platz; beim Start nicht, da kommen alle auf einmal
            if (!first && Ui.animations()) Motion.fadeIn(h, -6, 180);
        }
        row.getChildren().setAll(tabs.stream().map(headers::get).toList());
        nameTabs();
        select(active.get());
        fit();
        Platform.runLater(this::fit);
    }

    private void nameTabs() {
        List<String> names = distinct(tabs.stream().map(t -> t.titleProperty().get()).toList(),
                tabs.stream().map(t -> (t instanceof FileTab f ? f.directory() : t.directory().map(Path::getParent))
                        .map(p -> Texts.name(p).replaceAll("[\\\\/]+$", "")).orElse("")).toList()); // "N:\\" wird "N:"
        for (int i = 0; i < tabs.size(); i++) {
            Header h = headers.get(tabs.get(i));
            if (h != null) h.title.setText(names.get(i));
        }
    }

    /**
     * Macht gleiche Titel unterscheidbar: mit dem Ordner darueber, und wenn auch der gleich ist, mit einer Nummer.
     *
     * @param folders Ordner zu jedem Titel, leer = keiner
     */
    static List<String> distinct(List<String> titles, List<String> folders) {
        List<String> result = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < titles.size(); i++) {
            String title = titles.get(i);
            String folder = folders.get(i);
            boolean helps = false;
            for (int j = 0; j < titles.size(); j++) {
                if (j != i && titles.get(j).equals(title) && !folders.get(j).equals(folder)) helps = true;
            }
            String name = helps && !folder.isEmpty() ? folder + "/" + title : title;
            int n = seen.merge(name, 1, Integer::sum);
            result.add(n == 1 ? name : name + " " + n);
        }
        return result;
    }

    /** Markiert den Tab, der in der anderen Haelfte der geteilten Ansicht zu sehen ist; null = keiner. */
    void setBeside(GimbalTab tab) {
        beside = tab;
        headers.forEach((t, h) -> h.setBeside(t == tab));
    }

    private void select(GimbalTab tab) {
        headers.forEach((t, h) -> {
            h.setActive(t == tab);
            h.setBeside(t == beside);
        });
        Header h = headers.get(tab);
        if (h != null) Platform.runLater(() -> {
            scrollTo(h);
            placeIndicator(true);
        });
        else placeIndicator(false);
    }

    /** Setzt die Linie ueber den aktiven Tab. @param slide gleitet vom alten hinueber, sonst steht sie gleich dort */
    private void placeIndicator(boolean slide) {
        Header h = headers.get(active.get());
        if (h == null || h.getParent() != row) {
            indicator.setVisible(false);
            return;
        }
        if (h != marked) {
            if (marked != null) {
                marked.layoutXProperty().removeListener(follow);
                marked.widthProperty().removeListener(follow);
            }
            marked = h;
            h.layoutXProperty().addListener(follow);
            h.widthProperty().addListener(follow);
        }
        if (h.getWidth() <= 0) return; // noch nicht ausgelegt; follow meldet sich dann
        boolean shown = indicator.isVisible() && indicatorWidth.get() > 0;
        indicator.setVisible(true);
        stopSlide.run();
        if (slide && shown && Ui.animations()) {
            sliding = true;
            Runnable x = Ui.animate(indicatorX, h.getLayoutX(), SLIDE_MS, () -> sliding = false);
            Runnable w = Ui.animate(indicatorWidth, h.getWidth(), SLIDE_MS, null);
            stopSlide = () -> {
                x.run();
                w.run();
            };
        } else {
            sliding = false;
            indicatorX.set(h.getLayoutX());
            indicatorWidth.set(h.getWidth());
            stopSlide = () -> { };
        }
    }

    /** Platz verteilen: Wer weniger braucht, bekommt genau das, der Rest teilt sich, was uebrig ist. */
    private void fit() {
        if (getWidth() <= 0 || tabs.isEmpty()) return;
        row.applyCss(); // ohne geladene Schrift waeren die Titel zu schmal gemessen
        double available = getWidth() - trailing.prefWidth(-1) - 8;
        List<Header> open = new ArrayList<>(tabs.stream().map(headers::get).filter(Objects::nonNull).toList());
        double limit = MAX_TAB;
        double rest = available;
        open.sort(java.util.Comparator.comparingDouble(Header::natural));
        for (int i = 0; i < open.size(); i++) {
            double share = rest / (open.size() - i);
            double wish = open.get(i).natural();
            if (wish > share) {
                limit = Math.max(MIN_TAB, share);
                break;
            }
            rest -= wish;
        }
        for (Header h : open) {
            h.setPrefWidth(Math.floor(Math.min(h.natural(), limit)));
            h.showClose();
        }
    }

    private void scrollTo(Header h) {
        double view = scroll.getViewportBounds().getWidth();
        double extra = row.getWidth() - view;
        if (extra <= 0) return;
        double left = scroll.getHvalue() * extra;
        double x = h.getLayoutX();
        if (x < left) scroll.setHvalue(x / extra);
        else if (x + h.getWidth() > left + view) scroll.setHvalue((x + h.getWidth() - view) / extra);
    }

    private final class Header extends HBox {
        private final GimbalTab tab;
        private final Label title = new Label();
        private final Button close;
        private final javafx.beans.value.ChangeListener<String> titleListener;
        private boolean current;
        private GimbalTab previous;
        private boolean outside;

        Header(GimbalTab tab) {
            super(7);
            this.tab = tab;
            getStyleClass().add("tab");
            setAlignment(Pos.CENTER_LEFT);
            setMinWidth(MIN_TAB);
            setMaxHeight(Double.MAX_VALUE);

            title.setText(tab.titleProperty().get());
            titleListener = (o, a, b) -> nameTabs();
            tab.titleProperty().addListener(new javafx.beans.value.WeakChangeListener<>(titleListener));
            title.setMinWidth(0);
            title.setMaxWidth(Double.MAX_VALUE);
            setHgrow(title, Priority.ALWAYS);
            title.textProperty().addListener((o, a, b) -> Platform.runLater(TabStrip.this::fit));

            ProgressIndicator spinner = new ProgressIndicator();
            spinner.getStyleClass().add("tab-spinner");
            StackPane symbol = new StackPane();
            symbol.setMinWidth(15);
            Runnable showSymbol = () -> symbol.getChildren().setAll(
                    tab.busyProperty().get() ? spinner : Ui.icon(tab.iconProperty().get()));
            tab.iconProperty().addListener((o, a, b) -> showSymbol.run());
            tab.busyProperty().addListener((o, a, b) -> showSymbol.run());
            showSymbol.run();

            close = Ui.iconButton("fth-x", "Close", () -> onClose.accept(tab));
            close.getStyleClass().add("tab-close");
            close.setMinWidth(USE_PREF_SIZE);
            // Ungespeichert: ein gefuellter Punkt statt des Kreuzes, unter der Maus wieder das Kreuz
            javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(4);
            dot.getStyleClass().add("tab-dot");
            dot.setMouseTransparent(true);
            close.setGraphic(new StackPane(close.getGraphic(), dot));
            tab.modifiedProperty().addListener((o, a, modified) -> {
                getStyleClass().remove("modified");
                if (modified) getStyleClass().add("modified");
                close.getTooltip().setText(modified ? "Unsaved changes. Close" : "Close");
                close.setAccessibleText(close.getTooltip().getText());
                showClose();
            });
            getChildren().addAll(symbol, title, close);

            Tooltip tip = Ui.tooltip("");
            tip.textProperty().bind(tab.tooltipProperty());
            tab.tooltipProperty().addListener((o, a, b) -> installTip(tip));
            installTip(tip);

            setOnMousePressed(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                previous = active.get();
                outside = false;
                active.set(tab);
            });
            setOnMouseReleased(e -> {
                if (!outside) return;
                outside = false;
                target.drop(tab, previous, e.getSceneX(), e.getSceneY());
            });
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.MIDDLE) onClose.accept(tab);
            });
            setOnContextMenuRequested(e -> {
                ContextMenu m = menu.apply(tab);
                if (m != null) m.show(this, e.getScreenX(), e.getScreenY());
                e.consume();
            });
            setOnMouseDragged(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                // Unterhalb der Leiste: in eine Haelfte der Ansicht ziehen, sonst innerhalb der Leiste sortieren
                if (e.getSceneY() > TabStrip.this.localToScene(TabStrip.this.getLayoutBounds()).getMaxY() + 6) {
                    outside = true;
                    target.over(tab, e.getSceneX(), e.getSceneY());
                } else {
                    if (outside) target.cancel();
                    outside = false;
                    reorder(row.sceneToLocal(e.getSceneX(), e.getSceneY()).getX());
                }
            });
        }

        /** Breite, die der Titel braucht, samt Symbol, Kreuz und Raendern. */
        double natural() {
            return Math.max(MIN_TAB, Math.min(MAX_TAB, Math.ceil(title.prefWidth(-1)) + 15 + 24 + 14 + 22));
        }

        private void installTip(Tooltip tip) {
            if (tab.tooltipProperty().get().isEmpty()) Tooltip.uninstall(this, tip);
            else Tooltip.install(this, tip);
        }

        private void setActive(boolean on) {
            getStyleClass().remove("active");
            if (on) getStyleClass().add("active");
            current = on;
            showClose();
        }

        private void setBeside(boolean on) {
            getStyleClass().remove("beside");
            if (on) getStyleClass().add("beside");
            showClose();
        }

        /** In schmalen Tabs bekommt der Titel den Platz; schliessen geht dann im aktiven Tab, im Tab der anderen Haelfte oder per Mittelklick. */
        private void showClose() {
            boolean show = current || getStyleClass().contains("beside") || getPrefWidth() < 0 || getPrefWidth() >= 120 || tab.modifiedProperty().get();
            close.setVisible(show);
            close.setManaged(show);
        }

        /** Tauscht mit dem Nachbarn, sobald die Maus dessen Mitte ueberschritten hat. */
        private void reorder(double x) {
            int i = tabs.indexOf(tab);
            if (i > 0) {
                Header left = headers.get(tabs.get(i - 1));
                if (x < left.getLayoutX() + left.getWidth() / 2) swap(i, i - 1);
            }
            if (i >= 0 && i < tabs.size() - 1) {
                Header right = headers.get(tabs.get(i + 1));
                if (x > right.getLayoutX() + right.getWidth() / 2) swap(i, i + 1);
            }
        }

        private void swap(int from, int to) {
            List<GimbalTab> order = new ArrayList<>(source);
            Collections.swap(order, source.indexOf(tabs.get(from)), source.indexOf(tabs.get(to)));
            source.setAll(order);
            row.layout();
        }
    }
}
