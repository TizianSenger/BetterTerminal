package dev.nox.ui;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.ObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Tab-Leiste mit gleitender Markierung, Sortieren per Ziehen und Schliessen per Mittelklick. */
final class TabStrip extends HBox {
    private final ObservableList<NoxTab> tabs;
    private final ObjectProperty<NoxTab> active;
    private final Consumer<NoxTab> onClose;
    private final HBox row = new HBox(4);
    private final Region indicator = new Region();
    private final Pane track = new Pane(row, indicator);
    private final ScrollPane scroll = new ScrollPane(track);
    private final Map<NoxTab, Header> headers = new LinkedHashMap<>();
    private Timeline glide;

    TabStrip(ObservableList<NoxTab> tabs, ObjectProperty<NoxTab> active, Consumer<NoxTab> onClose, Node... trailing) {
        this.tabs = tabs;
        this.active = active;
        this.onClose = onClose;
        getStyleClass().add("tab-strip");
        setAlignment(Pos.CENTER_LEFT);
        indicator.getStyleClass().add("tab-indicator");
        indicator.setManaged(false);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFitToHeight(true);
        scroll.setMinWidth(60);
        scroll.setOnScroll(e -> {
            double extra = track.getWidth() - scroll.getViewportBounds().getWidth();
            if (extra > 0) scroll.setHvalue(scroll.getHvalue() - (e.getDeltaY() + e.getDeltaX()) / extra);
        });
        getChildren().add(scroll);
        getChildren().addAll(trailing);
        row.layoutBoundsProperty().addListener((o, a, b) -> moveIndicator(false));

        tabs.addListener((ListChangeListener<NoxTab>) c -> sync());
        active.addListener((o, a, b) -> select(b));
        sync();
    }

    private void sync() {
        headers.keySet().removeIf(t -> !tabs.contains(t));
        for (NoxTab t : tabs) {
            if (headers.containsKey(t)) continue;
            Header h = new Header(t);
            headers.put(t, h);
            Ui.reveal(h, 8, 0);
        }
        row.getChildren().setAll(tabs.stream().map(headers::get).toList());
        select(active.get());
    }

    private void select(NoxTab tab) {
        headers.forEach((t, h) -> h.setActive(t == tab));
        moveIndicator(true);
        Header h = headers.get(tab);
        if (h != null) javafx.application.Platform.runLater(() -> scrollTo(h));
    }

    private void scrollTo(Header h) {
        double view = scroll.getViewportBounds().getWidth();
        double extra = track.getWidth() - view;
        if (extra <= 0) return;
        double left = scroll.getHvalue() * extra;
        double x = h.getLayoutX();
        if (x < left) scroll.setHvalue(x / extra);
        else if (x + h.getWidth() > left + view) scroll.setHvalue((x + h.getWidth() - view) / extra);
    }

    private void moveIndicator(boolean animate) {
        Header h = headers.get(active.get());
        indicator.setVisible(h != null);
        if (h == null) return;
        if (animate) {
            row.applyCss();
            row.layout();
        }
        double x = h.getLayoutX() + 10;
        double w = Math.max(0, h.getWidth() - 20);
        double y = row.getHeight() - 2;
        if (glide != null) glide.stop();
        if (!animate || !Ui.animations() || indicator.getWidth() == 0) {
            indicator.resizeRelocate(x, y, w, 2);
            return;
        }
        indicator.setLayoutY(y);
        javafx.beans.property.DoubleProperty width = new javafx.beans.property.SimpleDoubleProperty(indicator.getWidth());
        width.addListener((o, a, b) -> indicator.resize(b.doubleValue(), 2));
        Interpolator ease = Interpolator.SPLINE(0.16, 1, 0.3, 1);
        glide = new Timeline(new KeyFrame(Duration.millis(260),
                new KeyValue(indicator.layoutXProperty(), x, ease), new KeyValue(width, w, ease)));
        glide.setOnFinished(e -> moveIndicator(false));
        glide.play();
    }

    private final class Header extends HBox {
        private final NoxTab tab;

        Header(NoxTab tab) {
            super(8);
            this.tab = tab;
            getStyleClass().add("tab");
            setAlignment(Pos.CENTER_LEFT);
            setMinWidth(USE_PREF_SIZE);

            Label title = new Label();
            title.textProperty().bind(tab.titleProperty());
            title.setMaxWidth(190);

            ProgressIndicator spinner = new ProgressIndicator();
            spinner.getStyleClass().add("tab-spinner");
            StackPane symbol = new StackPane();
            symbol.setMinWidth(16);
            Runnable showSymbol = () -> symbol.getChildren().setAll(
                    tab.busyProperty().get() ? spinner : Ui.icon(tab.iconProperty().get()));
            tab.iconProperty().addListener((o, a, b) -> showSymbol.run());
            tab.busyProperty().addListener((o, a, b) -> showSymbol.run());
            showSymbol.run();

            Button close = Ui.iconButton("fth-x", "Schließen", () -> onClose.accept(tab));
            close.getStyleClass().add("tab-close");
            tab.modifiedProperty().addListener((o, a, modified) -> {
                getStyleClass().remove("modified");
                if (modified) getStyleClass().add("modified");
            });
            getChildren().addAll(symbol, title, close);

            layoutBoundsProperty().addListener((o, a, b) -> follow());
            layoutXProperty().addListener((o, a, b) -> follow());

            Tooltip tip = Ui.tooltip("");
            tip.textProperty().bind(tab.tooltipProperty());
            tab.tooltipProperty().addListener((o, a, b) -> installTip(tip));
            installTip(tip);

            setOnMousePressed(e -> {
                if (e.getButton() == MouseButton.PRIMARY) active.set(tab);
            });
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.MIDDLE) onClose.accept(tab);
            });
            setOnMouseDragged(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                reorder(row.sceneToLocal(e.getSceneX(), e.getSceneY()).getX());
            });
        }

        /** Titel oder Position hat sich geaendert: Die Markierung zieht mit. */
        private void follow() {
            if (active.get() == tab && (glide == null || glide.getStatus() != Animation.Status.RUNNING)) moveIndicator(false);
        }

        private void installTip(Tooltip tip) {
            if (tab.tooltipProperty().get().isEmpty()) Tooltip.uninstall(this, tip);
            else Tooltip.install(this, tip);
        }

        private void setActive(boolean on) {
            getStyleClass().remove("active");
            if (on) getStyleClass().add("active");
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
            java.util.List<NoxTab> order = new java.util.ArrayList<>(tabs);
            java.util.Collections.swap(order, from, to);
            tabs.setAll(order);
            row.layout();
        }
    }
}
