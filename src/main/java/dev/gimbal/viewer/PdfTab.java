package dev.gimbal.viewer;

import dev.gimbal.core.Async;
import dev.gimbal.core.FileStamp;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.Ui;
import dev.gimbal.viewer.PdfDocument.Hit;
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
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** PDF-Betrachter: alle Seiten untereinander, gezeichnet wird nur, was gerade zu sehen ist. */
public final class PdfTab extends FileTab {
    private static final double GAP = 14;

    private final AppContext app;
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
    /** Offene Frage nach dem Passwort; null = keine. */
    private Runnable askPassword;
    /** Mit diesem Passwort ist das PDF offen; null = keines. */
    private String password;
    private FileStamp stamp;
    private boolean checking;

    public PdfTab(AppContext app, Path file) {
        super(file, "fth-book-open");
        this.app = app;
        column.setAlignment(Pos.TOP_CENTER);
        column.getStyleClass().add("pdf-pages");
        scroll.getStyleClass().add("pdf-scroll");
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        root.getStyleClass().add("viewer");
        root.setCenter(message("Opening PDF …"));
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
        page.setAccessibleText("Page");
        page.setOnAction(e -> {
            try {
                goTo(Integer.parseInt(page.getText().trim()) - 1);
            } catch (NumberFormatException ignored) {
                updatePageNumber();
            }
        });
        search.setPromptText("Find in document");
        search.setPrefColumnCount(18);
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) find(e.isShiftDown() ? -1 : 1);
        });
        HBox bar = new HBox(6, page, pageCount, Ui.spacer(), search, searchInfo, Ui.spacer(),
                Ui.iconButton("fth-zoom-out", "Zoom out (Ctrl+−)", () -> zoomTo(zoom / 1.2, false)), zoomLabel,
                Ui.iconButton("fth-zoom-in", "Zoom in (Ctrl++)", () -> zoomTo(zoom * 1.2, false)),
                Ui.button("Fit width", null, () -> {
                    fitWidth = true;
                    fit();
                }, "flat"),
                Ui.iconButton("fth-external-link", "Open with another program", () -> app.workspace().openUrl(file().toUri().toString())));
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
            // Nur die Huelle von CompletableFuture abnehmen: PasswordRequired traegt selbst eine Ursache, und mit der
            // kam statt der Frage nach dem Passwort "Can't read the PDF"
            else failed.accept(t instanceof java.util.concurrent.CompletionException && t.getCause() != null ? t.getCause() : t);
        }));
    }

    private void open(String pw) {
        open(pw, null);
    }

    /** @param reload null beim ersten Oeffnen, sonst der neue Stand der geaenderten Datei */
    private void open(String pw, FileStamp reload) {
        boolean again = reload != null;
        double position = scroll.getVvalue();
        if (!again) {
            Path f = file();
            Async.run(() -> FileStamp.of(f), s -> stamp = s, t -> stamp = null);
        }
        onFx(pdf.open(file(), pw), sizes -> {
            password = pw;
            pages.clear();
            for (PdfDocument.Size s : sizes) pages.add(new PageView(pages.size(), s));
            column.getChildren().setAll(pages);
            pageCount.setText("of " + sizes.size());
            root.setCenter(scroll);
            if (again) {
                // Neu geladen: Zoom, Stelle und Suche bleiben, als waere nichts gewesen
                stamp = reload;
                zoomTo(zoom, fitWidth);
                if (fitWidth) fit();
                scroll.layout();
                scroll.setVvalue(position);
                String q = searched;
                searched = "";
                if (!q.isEmpty()) find(1);
                app.activity.note("Reloaded " + Texts.name(file()) + ", it changed on disk");
            } else {
                fit();
                scroll.requestFocus();
            }
            updatePageNumber();
            settle.playFromStart();
        }, t -> {
            if (again) {
                // Halb geschrieben oder kaputt: Die alte Fassung bleibt stehen, beim naechsten Speichern geht es weiter
                stamp = reload;
                app.activity.start("Reloading " + Texts.name(file())).failed("Couldn't reload " + Texts.name(file()) + ": " + Texts.message(t));
                return;
            }
            if (!(t instanceof PdfDocument.PasswordRequired)) {
                root.setCenter(message("Can't read the PDF: " + Texts.message(t)));
                return;
            }
            root.setCenter(message("The PDF is password protected."));
            // Wiederhergestellte Tabs fragen erst, wenn man sie ansieht, nicht schon beim Start der App
            askPassword = () -> app.workspace().promptSecret("Password", pw == null ? Texts.name(file()) + " is protected." : "Wrong password.")
                    .ifPresent(this::open);
            if (root.getScene() != null) ask();
        });
    }

    /** Hat sich das PDF draussen geaendert, neu laden. Erzeugte Berichte erscheinen so von selbst in neuer Fassung. */
    @Override
    public void reloadIfChanged() {
        FileStamp known = stamp;
        if (known == null || checking || pages.isEmpty()) return;
        checking = true;
        Path f = file();
        Async.run(() -> FileStamp.changed(f, known), now -> {
            checking = false;
            if (now != null && stamp == known) open(password, now);
        }, t -> checking = false);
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
        searchInfo.setText("searching …");
        onFx(pdf.search(q), found -> {
            searched = q;
            hits = found;
            currentHit = -1;
            if (found.isEmpty()) showHits();
            else select(0);
        }, t -> app.workspace().toast("Search failed: " + Texts.message(t), Tone.ERROR));
    }

    private void select(int i) {
        currentHit = i;
        Hit h = hits.get(i);
        showHits();
        double y = pages.get(h.page()).getLayoutY() + h.boxes().get(0).y() * zoom;
        scrollTo(y - scroll.getViewportBounds().getHeight() / 3);
    }

    private void showHits() {
        searchInfo.setText(searched.isEmpty() ? "" : hits.isEmpty() ? "No matches" : currentHit + 1 + " of " + hits.size());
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
            setAccessibleText("Page " + (index + 1));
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
            if (Double.compare(renderedScale, scale) == 0) return;
            renderedScale = scale;
            onFx(pdf.render(index, scale), (Image i) -> {
                if (Double.compare(renderedScale, scale) == 0) image.setImage(i);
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
        return pages.size() + " pages, " + pages.stream().filter(p -> p.image.getImage() != null).count() + " rendered, search: " + searchInfo.getText();
    }

    public void search(String text) {
        search.setText(text);
        find(1);
    }

    @Override
    public Node content() { return root; }



    @Override
    public void onShown() {
        scroll.requestFocus();
        Platform.runLater(this::ask);
    }

    private void ask() {
        Runnable question = askPassword;
        askPassword = null;
        if (question != null) question.run();
    }

    @Override
    public void dispose() { pdf.close(); }
}
