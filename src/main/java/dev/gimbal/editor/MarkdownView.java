package dev.gimbal.editor;

import java.util.Locale;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Images;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Formatierte Markdown-Ansicht aus normalen JavaFX-Elementen. Bewusst ohne eingebetteten Browser: So laeuft
 * nie Skript aus einer fremden Datei, und Bilder aus dem Netz werden nicht ungefragt geladen.
 */
public final class MarkdownView extends ScrollPane {
    private static final Parser PARSER = Parser.builder().extensions(List.of(TablesExtension.create(),
            StrikethroughExtension.create(), TaskListItemsExtension.create())).build();

    private final AppContext app;
    private final Path folder;
    private final VBox page = new VBox(12);
    private final Map<String, Node> anchors = new HashMap<>();
    private long run;

    /** @param folder Bezugsordner fuer relative Links und Bilder */
    public MarkdownView(AppContext app, Path folder) {
        this.app = app;
        this.folder = folder;
        page.getStyleClass().add("markdown");
        page.setMaxWidth(820);
        StackPane center = new StackPane(page);
        center.setAlignment(Pos.TOP_CENTER);
        setContent(center);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setMinWidth(0);
    }

    /** Zeigt den Text; die Leseposition bleibt erhalten. */
    public void show(String markdown) {
        long n = ++run;
        Async.run(() -> PARSER.parse(markdown), doc -> {
            if (n != run) return;
            double position = getVvalue();
            anchors.clear();
            page.getChildren().setAll(blocks(doc));
            layout();
            setVvalue(position);
        });
    }

    // ---------------------------------------------------------------- Bloecke

    private static Iterable<org.commonmark.node.Node> children(org.commonmark.node.Node parent) {
        List<org.commonmark.node.Node> list = new ArrayList<>();
        for (var c = parent.getFirstChild(); c != null; c = c.getNext()) list.add(c);
        return list;
    }

    private List<Node> blocks(org.commonmark.node.Node parent) {
        List<Node> out = new ArrayList<>();
        for (var c : children(parent)) {
            Node n = block(c);
            if (n != null) out.add(n);
        }
        return out;
    }

    private Node block(org.commonmark.node.Node n) {
        if (n instanceof Heading h) return heading(h);
        if (n instanceof Paragraph) return flow(n);
        if (n instanceof FencedCodeBlock c) return code(c.getLiteral(), c.getInfo());
        if (n instanceof IndentedCodeBlock c) return code(c.getLiteral(), "");
        if (n instanceof BulletList l) return list(l, 0);
        if (n instanceof OrderedList l) return list(l, l.getMarkerStartNumber() == null ? 1 : l.getMarkerStartNumber());
        if (n instanceof TableBlock t) return table(t);
        if (n instanceof BlockQuote) {
            VBox box = new VBox(8);
            box.getChildren().setAll(blocks(n));
            box.getStyleClass().add("md-quote");
            return box;
        }
        if (n instanceof ThematicBreak) {
            Region line = new Region();
            line.getStyleClass().add("md-rule");
            return line;
        }
        if (n instanceof HtmlBlock h) {
            // HTML wird nicht ausgefuehrt, nur sein Text gezeigt.
            String text = plainHtml(h.getLiteral());
            return text.isBlank() ? null : new TextFlow(text(text, "md-text"));
        }
        return null; // Link-Definitionen und Aehnliches sind unsichtbar
    }

    static String plainHtml(String html) {
        return html.replaceAll("(?s)<!--.*?(-->|$)", "").replaceAll("(?is)<(script|style)\\b.*?(</\\1>|$)", "")
                .replaceAll("<[^>]*>", "").strip();
    }

    private Node heading(Heading h) {
        TextFlow f = flow(h);
        f.getStyleClass().add("md-h" + Math.min(h.getLevel(), 4));
        f.getChildren().forEach(t -> t.getStyleClass().add("md-h" + Math.min(h.getLevel(), 4) + "-text"));
        anchors.putIfAbsent(anchor(plain(h)), f);
        return f;
    }

    /** Wie GitHub: klein, Leerzeichen zu Bindestrichen, Satzzeichen weg. */
    static String anchor(String heading) {
        return heading.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} _-]", "").strip().replace(' ', '-');
    }

    private static String plain(org.commonmark.node.Node n) {
        StringBuilder s = new StringBuilder();
        n.accept(new AbstractVisitor() {
            @Override
            public void visit(org.commonmark.node.Text t) { s.append(t.getLiteral()); }

            @Override
            public void visit(Code c) { s.append(c.getLiteral()); }
        });
        return s.toString();
    }

    private Node code(String literal, String info) {
        String code = literal.stripTrailing();
        TextFlow text = CodeText.flow(app.languages.byName(info == null ? "" : info.strip().split("\\s+")[0]), code);
        ScrollPane scroll = new ScrollPane(text);
        scroll.setVbarPolicy(ScrollBarPolicy.NEVER);
        // Das Mausrad soll die Seite bewegen, nicht am Codeblock haengen bleiben.
        scroll.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, e -> {
            if (Math.abs(e.getDeltaY()) <= Math.abs(e.getDeltaX())) return;
            e.consume();
            page.fireEvent(e.copyFor(page, page));
        });
        var copy = Ui.iconButton("fth-copy", "Copy", () -> Ui.copy(code));
        StackPane box = new StackPane(scroll, copy);
        StackPane.setAlignment(copy, Pos.TOP_RIGHT);
        box.getStyleClass().add("md-code");
        return box;
    }

    private Node list(org.commonmark.node.Node list, int start) {
        VBox box = new VBox(4);
        int number = start;
        for (var item : children(list)) {
            VBox content = new VBox(6);
            content.setMinWidth(0);
            HBox.setHgrow(content, Priority.ALWAYS);
            Region bullet = Ui.label(start > 0 ? number + "." : "•", "md-bullet");
            number++;
            for (var c : children(item)) {
                if (c instanceof TaskListItemMarker m) {
                    CheckBox check = new CheckBox();
                    check.setSelected(m.isChecked());
                    check.setMouseTransparent(true);
                    check.setFocusTraversable(false);
                    bullet = check;
                } else {
                    Node b = block(c);
                    if (b != null) content.getChildren().add(b);
                }
            }
            bullet.setMinWidth(USE_PREF_SIZE);
            box.getChildren().add(new HBox(8, bullet, content));
        }
        box.getStyleClass().add("md-list");
        return box;
    }

    private Node table(TableBlock t) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("md-table");
        int row = 0;
        for (var section : children(t)) {
            for (var line : children(section)) {
                int column = 0;
                for (var c : children(line)) {
                    TextFlow f = flow(c);
                    StackPane cell = new StackPane(f);
                    cell.getStyleClass().add("md-cell");
                    if (c instanceof TableCell tc) {
                        if (tc.isHeader()) cell.getStyleClass().add("md-head");
                        if (tc.getAlignment() == TableCell.Alignment.RIGHT) f.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
                        if (tc.getAlignment() == TableCell.Alignment.CENTER) f.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
                    }
                    GridPane.setHgrow(cell, Priority.ALWAYS);
                    grid.add(cell, column++, row);
                }
                row++;
            }
        }
        return grid;
    }

    // ---------------------------------------------------------------- Text

    private static Text text(String s, String... styles) {
        Text t = new Text(s);
        t.getStyleClass().addAll(styles);
        return t;
    }

    private TextFlow flow(org.commonmark.node.Node parent) {
        TextFlow f = new TextFlow();
        f.setMinWidth(0);
        inline(parent, f, List.of("md-text"));
        return f;
    }

    private void inline(org.commonmark.node.Node parent, Pane out, List<String> styles) {
        for (var c : children(parent)) {
            if (c instanceof org.commonmark.node.Text t) out.getChildren().add(text(t.getLiteral(), styles.toArray(String[]::new)));
            else if (c instanceof Emphasis) inline(c, out, with(styles, "md-italic"));
            else if (c instanceof StrongEmphasis) inline(c, out, with(styles, "md-bold"));
            else if (c instanceof Strikethrough) inline(c, out, with(styles, "md-strike"));
            else if (c instanceof Code code) out.getChildren().add(text(code.getLiteral(), with(styles, "md-inline-code").toArray(String[]::new)));
            else if (c instanceof SoftLineBreak) out.getChildren().add(text(" "));
            else if (c instanceof HardLineBreak) out.getChildren().add(text("\n"));
            else if (c instanceof Link link) link(link, out, styles);
            else if (c instanceof org.commonmark.node.Image image) image(image, out);
            else if (c instanceof HtmlInline h && h.getLiteral().matches("(?i)<br\\s*/?>")) out.getChildren().add(text("\n"));
            else if (!(c instanceof HtmlInline)) inline(c, out, styles);
        }
    }

    private static List<String> with(List<String> styles, String more) {
        List<String> all = new ArrayList<>(styles);
        all.add(more);
        return all;
    }

    private void link(Link link, Pane out, List<String> styles) {
        int from = out.getChildren().size();
        inline(link, out, with(styles, "md-link"));
        for (Node n : out.getChildren().subList(from, out.getChildren().size())) {
            n.setCursor(Cursor.HAND);
            n.setOnMouseClicked(e -> open(link.getDestination()));
            javafx.scene.control.Tooltip.install(n, Ui.tooltip(link.getDestination()));
        }
    }

    private void open(String target) {
        if (target.startsWith("#")) {
            Node n = anchors.get(decode(target.substring(1)).toLowerCase(Locale.ROOT));
            if (n == null) return;
            double extra = page.getHeight() - getViewportBounds().getHeight();
            if (extra > 0) setVvalue(Math.min(1, n.getBoundsInParent().getMinY() / extra));
        } else if (target.matches("(?i)(https?|mailto):.*")) {
            app.workspace().openUrl(target);
        } else {
            Path p = local(target);
            if (p != null) app.workspace().openFile(p);
        }
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    /** Datei zu einem relativen Link, null bei anderen Adressen. */
    private Path local(String target) {
        if (target.matches("(?i)[a-z][a-z0-9+.-]+:.*") || target.startsWith("//")) return null;
        try {
            return folder.resolve(decode(target.replaceFirst("[?#].*$", ""))).normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private void image(org.commonmark.node.Image image, Pane out) {
        Path p = local(image.getDestination());
        String alt = plain(image);
        if (p == null || !Files.isRegularFile(p)) {
            Text t = text("[Image: " + (alt.isBlank() ? image.getDestination() : alt) + "]", "md-text", "md-link");
            t.setCursor(Cursor.HAND);
            t.setOnMouseClicked(e -> open(image.getDestination()));
            out.getChildren().add(t);
            return;
        }
        ImageView view = new ImageView();
        view.setPreserveRatio(true);
        view.setAccessibleText(alt);
        out.getChildren().add(view);
        Async.run(() -> Images.read(p), (Image i) -> {
            view.setImage(i);
            page.widthProperty().addListener((o, a, w) -> fit(view, i));
            fit(view, i);
        }, t -> out.getChildren().set(out.getChildren().indexOf(view), text("[" + Texts.name(p) + " can't be read]", "md-text")));
    }

    private void fit(ImageView view, Image i) {
        view.setFitWidth(Math.max(40, Math.min(i.getWidth(), page.getWidth() - 48)));
    }
}
