package dev.gimbal.editor;

import java.util.Locale;
import dev.gimbal.core.Async;
import dev.gimbal.core.PathUtil;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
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
import org.commonmark.node.LinkReferenceDefinition;
import org.commonmark.node.ListBlock;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Formatierte Markdown-Ansicht aus normalen JavaFX-Elementen. Bewusst ohne eingebetteten Browser: So laeuft
 * nie Skript aus einer fremden Datei, und Bilder aus dem Netz werden nicht ungefragt geladen.
 */
public final class MarkdownView extends ScrollPane {
    private static final Parser PARSER = Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS).extensions(List.of(
            TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create())).build();
    private static final Pattern ADDRESS = Pattern.compile("https?://[^\\s<>\"]*[^\\s<>\".,;:!?)'\\]]");
    private static final Pattern IMG = Pattern.compile("(?is)<img\\b[^>]*?\\bsrc\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>");
    private static final Pattern ALERT = Pattern.compile("\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]");
    /** HTML im Text, das sich als Schrift zeigen laesst. */
    private static final Map<String, String> TAGS = Map.of("b", "md-bold", "strong", "md-bold", "i", "md-italic", "em", "md-italic",
            "s", "md-strike", "del", "md-strike", "code", MarkdownFlow.CODE, "kbd", MarkdownFlow.CODE);

    /**
     * Ein Block der obersten Ebene.
     *
     * @param key      sein Quelltext; ist er unveraendert, wird das Element weiterbenutzt
     * @param line     erste Zeile im Quelltext
     * @param headings Ueberschriften darin, Ziele fuer Links
     */
    private record Piece(String key, int line, Node node, Map<Node, String> headings) {}

    private final AppContext app;
    private final Path folder;
    private final VBox page = new VBox(12);
    private final Map<String, Node> anchors = new HashMap<>();
    private List<Piece> pieces = List.of();
    private Map<Node, String> headings = new LinkedHashMap<>();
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
        List<String> lines = markdown.lines().toList();
        int front = frontMatter(lines);
        // Leere Zeilen statt des Kopfs, damit die Zeilennummern stimmen
        String body = "\n".repeat(front) + String.join("\n", lines.subList(front, lines.size()));
        String meta = front == 0 ? "" : String.join("\n", lines.subList(1, front - 1));
        Async.run(() -> PARSER.parse(body), doc -> {
            if (n != run) return;
            double position = getVvalue() * hiddenHeight();
            pieces = pieces(doc, lines, meta);
            page.getChildren().setAll(pieces.stream().map(Piece::node).toList());
            anchors.clear();
            for (Piece p : pieces) p.headings.forEach((node, name) -> addAnchor(name, node));
            applyCss();
            layout();
            scrollTo(position);
        });
    }

    /** Zeilen des YAML-Kopfs zwischen zwei "---" am Anfang der Datei, 0 = keiner. */
    static int frontMatter(List<String> lines) {
        if (lines.size() < 3 || !"---".equals(lines.get(0).stripTrailing()) || !lines.get(1).matches("[\\w-]+:.*")) return 0;
        for (int i = 2; i < lines.size(); i++) {
            if ("---".equals(lines.get(i).stripTrailing())) return i + 1;
        }
        return 0;
    }

    /** Baut nur, was sich geaendert hat. Sonst flackerten beim Tippen alle Bilder, und lange Dateien wuerden zaeh. */
    private List<Piece> pieces(org.commonmark.node.Node doc, List<String> lines, String meta) {
        Map<String, Deque<Piece>> old = new HashMap<>();
        for (Piece p : pieces) old.computeIfAbsent(p.key, k -> new ArrayDeque<>()).add(p);
        StringBuilder definitions = new StringBuilder();
        for (var c : children(doc)) {
            if (c instanceof LinkReferenceDefinition d) definitions.append(d.getLabel()).append(' ').append(d.getDestination()).append('\n');
        }
        List<Piece> out = new ArrayList<>();
        if (!meta.isEmpty()) out.add(new Piece("", 0, code(meta, "yaml"), Map.of()));
        for (var c : children(doc)) {
            List<SourceSpan> spans = c.getSourceSpans();
            int first = spans.isEmpty() ? 0 : spans.get(0).getLineIndex();
            int last = spans.isEmpty() ? -1 : spans.get(spans.size() - 1).getLineIndex();
            String key = c.getClass().getSimpleName() + '\n' + definitions + String.join("\n", lines.subList(first, Math.min(lines.size(), last + 1)));
            Deque<Piece> same = old.get(key);
            if (same != null && !same.isEmpty()) {
                Piece p = same.removeFirst();
                out.add(new Piece(key, first, p.node, p.headings));
                continue;
            }
            headings = new LinkedHashMap<>();
            Node n = block(c);
            if (n != null) out.add(new Piece(key, first, n, headings));
        }
        return out;
    }

    /** Wie GitHub: Kommt eine Ueberschrift mehrmals vor, heissen die naechsten name-1, name-2 und so weiter. */
    private void addAnchor(String name, Node node) {
        String free = name;
        for (int i = 1; anchors.containsKey(free); i++) free = name + "-" + i;
        anchors.put(free, node);
    }

    private double hiddenHeight() {
        return Math.max(0, page.getHeight() - getViewportBounds().getHeight());
    }

    private void scrollTo(double y) {
        double hidden = hiddenHeight();
        setVvalue(hidden <= 0 ? 0 : Math.max(0, Math.min(1, y / hidden)));
    }

    /**
     * Folgt dem Quelltext daneben.
     *
     * @param line  Zeile, ab 0
     * @param share in welcher Hoehe des Fensters sie stehen soll, 0 = oben, 1 = unten
     */
    void follow(double line, double share) {
        if (pieces.isEmpty()) return;
        int i = 0;
        while (i + 1 < pieces.size() && pieces.get(i + 1).line <= line) i++;
        Piece here = pieces.get(i);
        boolean last = i + 1 == pieces.size();
        double from = here.node.getBoundsInParent().getMinY();
        double to = last ? page.getHeight() : pieces.get(i + 1).node.getBoundsInParent().getMinY();
        double lines = last ? 1 : Math.max(1, pieces.get(i + 1).line - here.line);
        double y = line < here.line ? 0 : from + (to - from) * Math.min(1, (line - here.line) / lines);
        scrollTo(y - share * getViewportBounds().getHeight());
    }

    // ---------------------------------------------------------------- Bloecke

    private static List<org.commonmark.node.Node> children(org.commonmark.node.Node parent) {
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
        if (n instanceof BlockQuote) return quote(n);
        if (n instanceof ThematicBreak) {
            Region line = new Region();
            line.getStyleClass().add("md-rule");
            return line;
        }
        if (n instanceof HtmlBlock h) return html(h.getLiteral());
        return null; // Link-Definitionen und Aehnliches sind unsichtbar
    }

    /** HTML wird nicht ausgefuehrt, nur sein Text und seine Bilder werden gezeigt. */
    private Node html(String literal) {
        MarkdownFlow f = new MarkdownFlow();
        Matcher m = IMG.matcher(literal);
        int at = 0;
        while (m.find()) {
            String before = plainHtml(literal.substring(at, m.start()));
            if (!before.isEmpty()) f.getChildren().add(text(before + " ", "md-text"));
            image(m.group(1), "", f);
            at = m.end();
        }
        String rest = plainHtml(literal.substring(at));
        if (!rest.isEmpty()) f.getChildren().add(text(rest, "md-text"));
        if (literal.matches("(?is).*\\balign\\s*=\\s*[\"']?center.*")) f.setTextAlignment(TextAlignment.CENTER);
        return f.getChildren().isEmpty() ? null : f;
    }

    /** Zitat, oder einer der farbigen Hinweise von GitHub: "> [!NOTE]". */
    private Node quote(org.commonmark.node.Node n) {
        VBox box = new VBox(8);
        box.getStyleClass().add("md-quote");
        String kind = n.getFirstChild() instanceof Paragraph p ? alert(p) : "";
        if (!kind.isEmpty()) {
            box.getStyleClass().addAll("md-alert", "md-" + kind);
            box.getChildren().add(Ui.label(Character.toUpperCase(kind.charAt(0)) + kind.substring(1), "md-alert-title"));
        }
        box.getChildren().addAll(blocks(n));
        return box;
    }

    /** Liest die Art des Hinweises aus der ersten Zeile und nimmt sie heraus. @return "" bei einem gewoehnlichen Zitat */
    private static String alert(Paragraph p) {
        StringBuilder first = new StringBuilder();
        List<org.commonmark.node.Node> line = new ArrayList<>();
        for (var c : children(p)) {
            line.add(c);
            if (c instanceof SoftLineBreak || c instanceof HardLineBreak) break;
            if (!(c instanceof org.commonmark.node.Text t)) return "";
            first.append(t.getLiteral());
        }
        Matcher m = ALERT.matcher(first.toString().strip());
        if (!m.matches()) return "";
        line.forEach(org.commonmark.node.Node::unlink);
        if (p.getFirstChild() == null) p.unlink();
        return m.group(1).toLowerCase(Locale.ROOT);
    }

    static String plainHtml(String html) {
        return html.replaceAll("(?s)<!--.*?(-->|$)", "").replaceAll("(?is)<(script|style)\\b.*?(</\\1>|$)", "")
                .replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&").strip();
    }

    private Node heading(Heading h) {
        String style = "md-h" + Math.min(h.getLevel(), 4);
        MarkdownFlow f = flow(h);
        f.getChildren().forEach(t -> t.getStyleClass().add(style + "-text"));
        VBox box = new VBox(f);
        box.getStyleClass().add(style);
        headings.put(box, anchor(plain(h)));
        return box;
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
        String name = info == null ? "" : info.strip().split("\\s+")[0];
        TextFlow text = CodeText.flow(app.languages.byName(name), code);
        text.setMinWidth(USE_PREF_SIZE);
        HBox tools = new HBox(4, Ui.label(name, "muted", "small"), Ui.iconButton("fth-copy", "Copy", () -> Ui.copy(code)));
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        tools.getStyleClass().add("md-code-tools");
        StackPane box = new StackPane(new WideBox(text, page), tools);
        StackPane.setAlignment(tools, Pos.TOP_RIGHT);
        box.getStyleClass().add("md-code");
        return box;
    }

    private Node list(org.commonmark.node.Node list, int start) {
        VBox box = new VBox(list instanceof ListBlock l && !l.isTight() ? 10 : 4);
        int number = start;
        int depth = 0;
        for (var p = list.getParent(); p != null; p = p.getParent()) if (p instanceof ListBlock) depth++;
        String dot = List.of("•", "◦", "▪").get(Math.min(depth, 2));
        int digits = String.valueOf(start + children(list).size()).length();
        for (var item : children(list)) {
            VBox content = new VBox(6);
            content.setMinWidth(0);
            HBox.setHgrow(content, Priority.ALWAYS);
            Region bullet = Ui.label(start > 0 ? number + "." : dot, "md-bullet");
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
            bullet.setMinWidth(bullet instanceof CheckBox ? USE_PREF_SIZE : start > 0 ? 8 + 9 * digits : 12);
            box.getChildren().add(new HBox(8, bullet, content));
        }
        box.getStyleClass().add("md-list");
        return box;
    }

    private Node table(TableBlock t) {
        MarkdownTable table = new MarkdownTable();
        for (var section : children(t)) {
            for (var line : children(section)) {
                List<MarkdownFlow> cells = new ArrayList<>();
                for (var c : children(line)) {
                    MarkdownFlow f = flow(c);
                    if (c instanceof TableCell tc && tc.getAlignment() != null) f.setTextAlignment(TextAlignment.valueOf(tc.getAlignment().name()));
                    cells.add(f);
                }
                table.addRow(cells, section instanceof TableHead);
            }
        }
        return new WideBox(table, page);
    }

    // ---------------------------------------------------------------- Text

    private static Text text(String s, String... styles) {
        Text t = new Text(s);
        t.getStyleClass().addAll(styles);
        return t;
    }

    private MarkdownFlow flow(org.commonmark.node.Node parent) {
        MarkdownFlow f = new MarkdownFlow();
        inline(parent, f, List.of("md-text"));
        return f.done();
    }

    private void inline(org.commonmark.node.Node parent, Pane out, List<String> outer) {
        List<String> styles = outer;
        for (var c : children(parent)) {
            if (c instanceof org.commonmark.node.Text t) words(t.getLiteral(), out, styles);
            else if (c instanceof Emphasis) inline(c, out, with(styles, "md-italic"));
            else if (c instanceof StrongEmphasis) inline(c, out, with(styles, "md-bold"));
            else if (c instanceof Strikethrough) inline(c, out, with(styles, "md-strike"));
            else if (c instanceof Code code) out.getChildren().add(text(code.getLiteral(), with(styles, MarkdownFlow.CODE).toArray(String[]::new)));
            else if (c instanceof SoftLineBreak) out.getChildren().add(text(" "));
            else if (c instanceof HardLineBreak) out.getChildren().add(text("\n"));
            else if (c instanceof Link link) link(link, out, styles);
            else if (c instanceof org.commonmark.node.Image image) image(image.getDestination(), plain(image), out);
            else if (c instanceof HtmlInline h) styles = tag(h.getLiteral(), out, styles);
            else inline(c, out, styles);
        }
    }

    /** @return die Schrift ab diesem Tag */
    private List<String> tag(String html, Pane out, List<String> styles) {
        Matcher img = IMG.matcher(html);
        if (img.matches()) image(img.group(1), "", out);
        String name = html.replaceAll("(?s)^</?|[\\s/>].*$", "").toLowerCase(Locale.ROOT);
        if ("br".equals(name)) out.getChildren().add(text("\n"));
        String style = TAGS.get(name);
        if (style == null) return styles;
        if (!html.startsWith("</")) return with(styles, style);
        List<String> less = new ArrayList<>(styles);
        less.remove(style);
        return less;
    }

    /** Text, in dem auch blanke Adressen anklickbar sind. */
    private void words(String s, Pane out, List<String> styles) {
        Matcher m = ADDRESS.matcher(s);
        int at = 0;
        while (!styles.contains("md-link") && m.find()) {
            if (m.start() > at) out.getChildren().add(text(s.substring(at, m.start()), styles.toArray(String[]::new)));
            Text address = text(m.group(), with(styles, "md-link").toArray(String[]::new));
            out.getChildren().add(address);
            clickable(address, m.group());
            at = m.end();
        }
        if (at < s.length()) out.getChildren().add(text(s.substring(at), styles.toArray(String[]::new)));
    }

    private void clickable(Node n, String target) {
        n.setCursor(Cursor.HAND);
        n.setOnMouseClicked(e -> open(target));
        javafx.scene.control.Tooltip.install(n, Ui.tooltip(target));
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
            clickable(n, link.getDestination());
        }
    }

    private void open(String target) {
        if (target.startsWith("#")) {
            Node n = anchors.get(decode(target.substring(1)).toLowerCase(Locale.ROOT));
            if (n != null) scrollTo(page.sceneToLocal(n.localToScene(0, 0)).getY());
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
            Path p = folder.resolve(decode(target.replaceFirst("[?#].*$", ""))).normalize();
            return PathUtil.otherComputer(p, folder) ? null : p;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private void image(String address, String alt, Pane out) {
        Path p = local(address);
        if (p == null || !Files.isRegularFile(p)) {
            Text t = text("[Image: " + (alt.isBlank() ? address : alt) + "]", "md-text", "md-link");
            clickable(t, address);
            out.getChildren().add(t);
            return;
        }
        ImageView view = new ImageView();
        view.setPreserveRatio(true);
        view.setAccessibleText(alt);
        out.getChildren().add(view);
        Async.run(() -> Images.read(p), (Image i) -> {
            view.setFitWidth(i.getWidth());
            view.setImage(i);
            out.requestLayout(); // der Absatz verkleinert es, wenn es nicht passt
        }, t -> out.getChildren().set(out.getChildren().indexOf(view), text("[" + Texts.name(p) + " can't be read]", "md-text")));
    }
}
