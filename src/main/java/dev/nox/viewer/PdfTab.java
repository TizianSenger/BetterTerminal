package dev.nox.viewer;

import dev.nox.core.Texts;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import dev.nox.viewer.PdfDocument.Hit;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** PDF-Betrachter: alle Seiten untereinander, gezeichnet wird nur, was gerade zu sehen ist. */
public final class PdfTab extends NoxTab {
    private static final double GAP = 14;

    private final AppContext app;
    private final Path file;
    private final PdfDocument pdf = new PdfDocument();
    private final BorderPane root = new BorderPane();
    private final VBox column = new VBox(GAP);
    private final ScrollPane scroll = new ScrollPane(new StackPane(column));
    private final TextField page = new TextField();
    private final Label pageCount = Ui.label("", "muted");
    private final Label zoomLabel = Ui.label("", "muted");
    private final TextField search = new TextField();
    private final Label searchInfo = Ui.label("", "muted");
    private final PauseTransition settle = new PauseTransition(Duration.millis(80));
    private final List<PageView> pages = new ArrayList<>();
    private List<Hit> hits = List.of();
    private int currentHit = -1;
    private String searched = "";
    private double zoom = 1;
    private boolean fitWidth = true;

    public PdfTab(AppContext app, Path file) {
        super(Texts.name(file), "fth-book-open");
        this.app = app;
        this.file = file;
        tooltipProperty().set(file.toString());
        column.setAlignment(Pos.TOP_CENTER);
        column.getStyleClass().add("pdf-pages");
        scroll.getStyleClass().add("pdf-scroll");
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        root.getStyleClass().add("viewer");
        root.setCenter(message("PDF wird geöffnet …"));
        root.setBottom(toolbar());

        settle.setOnFinished(e -> renderVisible());
        scroll.vvalueProperty().addListener((o, a, b) -> {
            updatePageNumber();
            settle.playFromStart();
        });
        scroll.viewportBoundsProperty().addListener((o, a, b) -> {
            if (fitWidth && a.getWidth() != b.getWidth()) fit();
            settle.playFromStart();
        });
        scroll.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (!e.isControlDown() || e.getDeltaY() == 0) return;
            e.consume();
            zoomTo(zoom * (e.getDeltaY() > 0 ? 1.1 : 1 / 1.1), false);
        });
        root.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        open(null);
    }

    private static Node message(String text) {
        Label l = Ui.label(text, "muted", "wrap");
        l.setMaxWidth(460);
        return new StackPane(l);
    }

    private Node toolbar() {
        page.setPrefColumnCount(3);
        page.setAlignment(Pos.CENTER_RIGHT);
        page.setAccessibleText("Seite");
        page.setOnAction(e -> {
            try {
                goTo(Integer.parseInt(page.getText().trim()) - 1);
            } catch (NumberFormatException ignored) {
                updatePageNumber();
            }
        });
        search.setPromptText("Im Dokument suchen");
        search.setPrefColumnCount(18);
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) find(e.isShiftDown() ? -1 : 1);
        });
        HBox bar = new HBox(6, page, pageCount, Ui.spacer(), search, searchInfo, Ui.spacer(),
                Ui.iconButton("fth-zoom-out", "Verkleinern (Strg+−)", () -> zoomTo(zoom / 1.2, false)), zoomLabel,
                Ui.iconButton("fth-zoom-in", "Vergrößern (Strg++)", () -> zoomTo(zoom * 1.2, false)),
                Ui.button("Seitenbreite", null, () -> {
                    fitWidth = true;
                    fit();
                }, "flat"),
                Ui.iconButton("fth-external-link", "Mit anderem Programm öffnen", () -> app.workspace().openUrl(file.toUri().toString())));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("viewer-bar");
        for (Label l : new Label[]{pageCount, zoomLabel, searchInfo}) l.setMinWidth(Region.USE_PREF_SIZE);
        return bar;
    }

    private void onKey(KeyEvent e) {
        boolean typing = e.getTarget() instanceof TextField;
        if (e.isControlDown() && !e.isShiftDown() && e.getCode() == KeyCode.F) search.requestFocus();
        else if (e.isControlDown() && (e.getCode() == KeyCode.PLUS || e.getCode() == KeyCode.ADD)) zoomTo(zoom * 1.2, false);
        else if (e.isControlDown() && (e.getCode() == KeyCode.MINUS || e.getCode() == KeyCode.SUBTRACT)) zoomTo(zoom / 1.2, false);
        else if (typing) return;
        else if (e.getCode() == KeyCode.PAGE_DOWN || e.getCode() == KeyCode.RIGHT) goTo(currentPage() + 1);
        else if (e.getCode() == KeyCode.PAGE_UP || e.getCode() == KeyCode.LEFT) goTo(currentPage() - 1);
        else if (e.getCode() == KeyCode.HOME) goTo(0);
        else if (e.getCode() == KeyCode.END) goTo(pages.size() - 1);
        else return;
        e.consume();
    }

    // ---------------------------------------------------------------- Laden

    private <T> void onFx(CompletableFuture<T> f, Consumer<T> ok, Consumer<Throwable> failed) {
        f.whenComplete((r, t) -> Platform.runLater(() -> {
            if (t == null) ok.accept(r);
            else failed.accept(t.getCause() != null ? t.getCause() : t);
        }));
    }

    private void open(String password) {
        onFx(pdf.open(file, password), sizes -> {
            for (PdfDocument.Size s : sizes) pages.add(new PageView(pages.size(), s));
            column.getChildren().setAll(pages);
            pageCount.setText("von " + sizes.size());
            root.setCenter(scroll);
            fit();
            updatePageNumber();
            scroll.requestFocus();
            settle.playFromStart();
        }, t -> {
            if (!(t instanceof PdfDocument.PasswordRequired)) {
                root.setCenter(message("Das PDF kann nicht gelesen werden: " + Texts.message(t)));
                return;
            }
            root.setCenter(message("Das PDF ist mit einem Passwort geschützt."));
            app.workspace().prompt("Passwort", password == null ? Texts.name(file) + " ist geschützt." : "Das Passwort stimmt nicht.", "")
                    .ifPresent(this::open);
        });
    }

    // ---------------------------------------------------------------- Ansicht

    private void fit() {
        if (pages.isEmpty() || scroll.getViewportBounds().getWidth() <= 0) return;
        double widest = pages.stream().mapToDouble(p -> p.size.width()).max().orElse(600);
        zoomTo(Math.min(2.2, (scroll.getViewportBounds().getWidth() - 40) / widest), true);
    }

    private void zoomTo(double z, boolean fitted) {
        double position = scroll.getVvalue();
        fitWidth = fitted;
        zoom = Math.max(0.2, Math.min(5, z));
        zoomLabel.setText(Math.round(zoom * 100) + " %");
        pages.forEach(PageView::resizeToZoom);
        scroll.layout();
        scroll.setVvalue(position);
        settle.playFromStart();
    }

    private double top() {
        return scroll.getVvalue() * Math.max(0, column.getHeight() - scroll.getViewportBounds().getHeight());
    }

    private int currentPage() {
        double middle = top() + scroll.getViewportBounds().getHeight() / 3;
        for (PageView p : pages) if (p.getBoundsInParent().getMaxY() + GAP > middle) return p.index;
        return Math.max(0, pages.size() - 1);
    }

    private void updatePageNumber() {
        if (!page.isFocused()) page.setText(pages.isEmpty() ? "" : String.valueOf(currentPage() + 1));
    }

    private void goTo(int index) {
        if (pages.isEmpty()) return;
        scrollTo(pages.get(Math.max(0, Math.min(index, pages.size() - 1))).getLayoutY() - GAP);
        scroll.requestFocus();
    }

    private void scrollTo(double y) {
        double extra = column.getHeight() - scroll.getViewportBounds().getHeight();
        if (extra > 0) scroll.setVvalue(Math.max(0, Math.min(1, y / extra)));
    }

    /** Sichtbare Seiten samt Nachbarn zeichnen, alle anderen Bilder freigeben. */
    private void renderVisible() {
        double height = scroll.getViewportBounds().getHeight();
        double from = top() - height;
        double to = top() + 2 * height;
        for (PageView p : pages) {
            if (p.getLayoutY() + p.getHeight() >= from && p.getLayoutY() <= to) p.render();
            else p.release();
        }
    }

    // ---------------------------------------------------------------- Suche

    private void find(int step) {
        String q = search.getText().trim();
        if (q.isEmpty()) {
            hits = List.of();
            searched = "";
            showHits();
            return;
        }
        if (q.equals(searched)) {
            if (!hits.isEmpty()) select(Math.floorMod(currentHit + step, hits.size()));
            return;
        }
        searchInfo.setText("sucht …");
        onFx(pdf.search(q), found -> {
            searched = q;
            hits = found;
            currentHit = -1;
            if (found.isEmpty()) showHits();
            else select(0);
        }, t -> app.workspace().toast("Suche fehlgeschlagen: " + Texts.message(t), Tone.ERROR));
    }

    private void select(int i) {
        currentHit = i;
        Hit h = hits.get(i);
        showHits();
        double y = pages.get(h.page()).getLayoutY() + h.boxes().get(0).y() * zoom;
        scrollTo(y - scroll.getViewportBounds().getHeight() / 3);
    }

    private void showHits() {
        searchInfo.setText(searched.isEmpty() ? "" : hits.isEmpty() ? "Keine Treffer" : currentHit + 1 + " von " + hits.size());
        pages.forEach(PageView::markHits);
    }

    /** Eine Seite: weisses Blatt in richtiger Groesse, Bild und Suchtreffer kommen dazu, wenn sie gebraucht werden. */
    private final class PageView extends Pane {
        private final int index;
        private final PdfDocument.Size size;
        private final ImageView image = new ImageView();
        private final Pane marks = new Pane();
        private double renderedScale;

        PageView(int index, PdfDocument.Size size) {
            this.index = index;
            this.size = size;
            getStyleClass().add("pdf-page");
            setAccessibleText("Seite " + (index + 1));
            marks.setMouseTransparent(true);
            getChildren().addAll(image, marks);
            resizeToZoom();
        }

        void resizeToZoom() {
            double w = size.width() * zoom;
            double h = size.height() * zoom;
            setMinSize(w, h);
            setPrefSize(w, h);
            setMaxSize(w, h);
            image.setFitWidth(w);
            image.setFitHeight(h);
            markHits();
        }

        void render() {
            double screen = getScene() == null || getScene().getWindow() == null ? 1 : getScene().getWindow().getOutputScaleX();
            double scale = zoom * screen;
            if (renderedScale == scale) return;
            renderedScale = scale;
            onFx(pdf.render(index, scale), (Image i) -> {
                if (renderedScale == scale) image.setImage(i);
            }, t -> renderedScale = 0);
        }

        void release() {
            renderedScale = 0;
            image.setImage(null);
        }

        void markHits() {
            marks.getChildren().clear();
            for (int i = 0; i < hits.size(); i++) {
                if (hits.get(i).page() != index) continue;
                for (PdfDocument.Box b : hits.get(i).boxes()) {
                    Rectangle r = new Rectangle(b.x() * zoom, b.y() * zoom, b.width() * zoom, b.height() * zoom);
                    r.setFill(Color.web(i == currentHit ? "#ff9500" : "#ffd60a", i == currentHit ? 0.5 : 0.4));
                    marks.getChildren().add(r);
                }
            }
        }
    }

    // ---------------------------------------------------------------- Tab

    /** Fuer den Oberflaechentest. */
    public String status() {
        return pages.size() + " Seiten, " + pages.stream().filter(p -> p.image.getImage() != null).count() + " gezeichnet, Suche: " + searchInfo.getText();
    }

    public void search(String text) {
        search.setText(text);
        find(1);
    }

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "file:" + file; }

    @Override
    public Optional<Path> directory() { return Optional.ofNullable(file.getParent()); }

    @Override
    public void onShown() { scroll.requestFocus(); }

    @Override
    public void dispose() { pdf.close(); }
}
