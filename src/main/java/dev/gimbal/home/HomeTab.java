package dev.gimbal.home;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.HomeWidget;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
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
        HBox head = new HBox(6, hint, Ui.spacer(), widgets, edit);
        head.setAlignment(Pos.CENTER_RIGHT);
        head.setMinHeight(30);
        column.getStyleClass().add("home");
        column.getChildren().add(head);
        scroll.setContent(column);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        build();
        updateHead();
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
