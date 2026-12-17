package dev.gimbal.home;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.HomeWidget;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import dev.gimbal.settings.SettingsTab;
import dev.gimbal.weather.WeatherData;
import dev.gimbal.weather.WeatherIcon;
import dev.gimbal.weather.WeatherKind;
import dev.gimbal.weather.WeatherService;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Startseite: ein {@link Dashboard} mit Bearbeitungsmodus. */
public final class HomeTab extends GimbalTab {
    private final AppContext app;
    private final ScrollPane scroll = new ScrollPane();
    private final VBox column = new VBox(10);
    private final Button edit;
    private final Button widgets;
    private final Label hint = Ui.label("Drag to move, use the bottom-right corner to resize.", "muted");
    private Dashboard dashboard;
    private boolean editing;

    public HomeTab(AppContext app) {
        super("Start", "fth-home");
        this.app = app;
        edit = Ui.button("Customize", null, this::toggleEditing, "flat");
        widgets = Ui.button("Widgets", null, this::showWidgets, "flat");
        hint.setMinWidth(0);
        edit.setMinWidth(Button.USE_PREF_SIZE);
        widgets.setMinWidth(Button.USE_PREF_SIZE);
        Label date = Ui.label("", "home-date");
        date.setMinWidth(Label.USE_PREF_SIZE);
        Button weather = Ui.button("", null, () -> openWeather(), "flat", "home-weather");
        weather.setMinWidth(0);
        HBox head = new HBox(6, date, Ui.spacer(), weather);
        head.setAlignment(Pos.CENTER_LEFT);
        column.getStyleClass().add("home");
        HBox tools = new HBox(6, hint, Ui.spacer(), widgets, edit);
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.getStyleClass().add("home-tools");
        column.getChildren().addAll(head, new Overview(app), tools);
        ChangeListener<Object> refresh = (o, a, b) -> showHead(date, weather);
        Timeline minute = new Timeline(new KeyFrame(Duration.seconds(20), e -> showHead(date, weather)));
        minute.setCycleCount(Animation.INDEFINITE);
        head.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) {
                app.weather.dataProperty().removeListener(refresh);
                minute.stop();
            } else {
                app.weather.dataProperty().addListener(refresh);
                app.weather.refresh(app.prefs().weather);
                minute.play();
                showHead(date, weather);
            }
        });
        scroll.setContent(column);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        build();
        updateHead();
    }

    private void showHead(Label date, Button weather) {
        date.setText(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH).format(LocalDate.now()));
        WeatherData d = app.weather.dataProperty().get();
        boolean place = !app.prefs().weather.city.isBlank();
        weather.setGraphic(place && d != null ? new WeatherIcon(d.current().kind(), d.current().day(), 24, false) : null);
        weather.setText(!place ? "Set your weather location" : d == null ? "" : WeatherService.format(d.current().temperature(),
                app.prefs().weather.fahrenheit) + "  " + WeatherKind.describe(d.current().code()) + "  ·  " + d.city());
    }

    private void openWeather() {
        SettingsTab tab = new SettingsTab(app);
        app.workspace().openTab(tab);
        if (app.workspace().activeTabProperty().get() instanceof SettingsTab open) open.select("Weather");
    }

    private void build() {
        if (dashboard != null) column.getChildren().remove(dashboard);
        dashboard = new Dashboard(app, () -> { });
        dashboard.setEditing(editing);
        column.getChildren().add(dashboard);
    }

    private void toggleEditing() {
        editing = !editing;
        dashboard.setEditing(editing);
        updateHead();
    }

    private void updateHead() {
        edit.setText(editing ? "Done" : "Customize");
        widgets.setVisible(editing);
        widgets.setManaged(editing);
        hint.setVisible(editing);
    }

    private void showWidgets() {
        ContextMenu menu = new ContextMenu();
        for (HomeWidget w : app.homeWidgets) {
            CheckMenuItem i = new CheckMenuItem(w.title() + "   –   " + w.description());
            i.setMnemonicParsing(false);
            i.setSelected(dashboard.contains(w.id()));
            i.setOnAction(e -> {
                if (i.isSelected()) dashboard.add(w);
                else dashboard.remove(w.id());
            });
            menu.getItems().add(i);
        }
        MenuItem reset = new MenuItem("Restore default");
        reset.setOnAction(e -> {
            dashboard.reset();
            build();
        });
        menu.getItems().addAll(new SeparatorMenuItem(), reset);
        menu.show(widgets, Side.BOTTOM, 0, 4);
    }

    /** Fuer Tests und Befehle. */
    public void setEditing(boolean on) {
        if (editing != on) toggleEditing();
    }

    @Override
    public Node content() { return scroll; }

    @Override
    public String key() { return "home"; }
}
