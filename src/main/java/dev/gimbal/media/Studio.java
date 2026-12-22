package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Der Rahmen aller drei Bearbeitungen: oben eine schmale Leiste mit dem, was immer gilt, rechts am Rand die Themen und
 * daneben genau eine Seite. So steht nie alles auf einmal da. Die Seite wird auf grossen Bildschirmen breiter.
 */
final class Studio {
    private static final double NARROWEST = 300;
    private static final double WIDEST = 420;
    /** Anteil der Breite, den eine Seite bekommt. */
    private static final double SHARE = 0.23;

    private record Page(ToggleButton tab, Node content) {}

    private final BorderPane root;
    private final VBox rail = new VBox(2);
    private final VBox side = new VBox();
    private final Map<String, Page> pages = new LinkedHashMap<>();
    private final ReadOnlyStringWrapper current = new ReadOnlyStringWrapper("");
    private Node header;
    private Set<String> headerPages = Set.of();

    Studio(BorderPane root) {
        this.root = root;
        rail.getStyleClass().add("studio-rail");
        dev.gimbal.ui.Motion.glide(rail);
        side.getStyleClass().add("studio-side");
        side.prefWidthProperty().bind(Bindings.createDoubleBinding(() -> Math.max(NARROWEST, Math.min(WIDEST, root.getWidth() * SHARE)), root.widthProperty()));
        side.minWidthProperty().bind(side.prefWidthProperty());
        side.managedProperty().bind(side.visibleProperty());
        side.setVisible(false);
        root.setRight(new HBox(side, rail));
    }

    /** Die Leiste oben: links, was man bearbeitet, in der Mitte zurueck und vor, rechts speichern. */
    void top(Node left, Node middle, Node... right) {
        HBox end = new HBox(6, right);
        end.setAlignment(Pos.CENTER_RIGHT);
        HBox start = new HBox(8, left);
        start.setAlignment(Pos.CENTER_LEFT);
        start.setMinWidth(0);
        for (HBox b : new HBox[]{start, end}) {
            HBox.setHgrow(b, Priority.ALWAYS);
            b.setPrefWidth(1); // beide Seiten gleich breit, dann sitzt die Mitte in der Mitte
        }
        end.setMinWidth(HBox.USE_PREF_SIZE);
        end.setPrefWidth(HBox.USE_COMPUTED_SIZE);
        HBox bar = new HBox(8, start, middle, end);
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().add("studio-top");
        root.setTop(bar);
    }

    /** @param help steht als Hinweis am Symbol, samt Kuerzel */
    void page(String id, String icon, String title, String help, Node content) {
        ToggleButton tab = new ToggleButton(title, Ui.icon(icon));
        tab.setContentDisplay(ContentDisplay.TOP);
        tab.getStyleClass().add("studio-tab");
        tab.setMaxWidth(Double.MAX_VALUE);
        tab.setFocusTraversable(false);
        tab.setTooltip(Ui.tooltip(help));
        tab.setOnAction(e -> toggle(id));
        VBox.setVgrow(content, Priority.ALWAYS);
        pages.put(id, new Page(tab, content));
        rail.getChildren().add(tab);
    }

    /** Ein Abstand in der Leiste; danach kommen Themen anderer Art. */
    void gap() {
        rail.getChildren().add(MediaUi.line());
    }

    /** Etwas, das ueber mehreren Seiten stehen bleibt, etwa das Histogramm. */
    void header(Node node, String... ids) {
        header = node;
        headerPages = Set.of(ids);
    }

    /** Oeffnet eine Seite; ein zweiter Klick schliesst sie wieder. */
    void toggle(String id) {
        show(current.get().equals(id) ? "" : id);
    }

    /** @param id leer = keine Seite */
    void show(String id) {
        boolean first = current.get().isEmpty();
        pages.forEach((key, page) -> page.tab().setSelected(key.equals(id)));
        side.getChildren().clear();
        side.setVisible(!id.isEmpty());
        if (!id.isEmpty()) {
            if (header != null && headerPages.contains(id)) side.getChildren().add(header);
            Node content = pages.get(id).content();
            side.getChildren().add(content);
            if (!first && !id.equals(current.get())) Ui.reveal(content, 0, 0);
        }
        current.set(id);
    }

    String shown() {
        return current.get();
    }

    ReadOnlyStringProperty shownProperty() {
        return current.getReadOnlyProperty();
    }

    /** Die Leiste zum Abspielen fuer Ton und Video: in der Mitte der grosse Knopf, links Schneiden, rechts der Rest. */
    static Node transport(HBox left, Button play, Label time, Consumer<String> command, HBox right) {
        play.getStyleClass().add("studio-play");
        HBox middle = new HBox(8, Ui.iconButton("fth-rewind", "Back 5 seconds (J)", () -> command.accept("back")), play,
                Ui.iconButton("fth-fast-forward", "Forward 5 seconds (L)", () -> command.accept("forward")), time);
        for (HBox b : new HBox[]{left, middle, right}) b.setAlignment(Pos.CENTER_LEFT);
        FlowPane bar = new FlowPane(18, 4, left, middle, right);
        bar.setAlignment(Pos.CENTER);
        bar.getStyleClass().addAll("viewer-bar", "media-bar");
        return bar;
    }

    /** Der Inhalt einer Seite: eine Ueberschrift, darunter so viel, wie gerade passt; der Rest scrollt. */
    static ScrollPane sheet(String title, Node... content) {
        return MediaUi.panel(title, content);
    }
}
