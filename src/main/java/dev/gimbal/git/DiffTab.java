package dev.gimbal.git;

import dev.gimbal.core.Texts;
import dev.gimbal.core.Async;
import dev.gimbal.ext.AppContext;
import dev.gimbal.git.DiffRows.Row;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

/** Zeigt einen Diff oder Commit farbig an. */
public final class DiffTab extends GimbalTab {
    private static final int MAX_CHARS = 2_000_000;

    private final String key;
    private final Path root;
    private final Callable<String> source;
    private final CodeArea area = new dev.gimbal.ui.PlainCodeArea();
    private final VirtualizedScrollPane<CodeArea> unified = new VirtualizedScrollPane<>(area);
    private final CodeArea left = new dev.gimbal.ui.PlainCodeArea();
    private final CodeArea right = new dev.gimbal.ui.PlainCodeArea();
    private final SplitPane sides = new SplitPane(new VirtualizedScrollPane<>(left), new VirtualizedScrollPane<>(right));
    private final ToggleButton together = new ToggleButton("Unified");
    private final ToggleButton beside = new ToggleButton("Side by side");
    private final BorderPane content = new BorderPane();
    private List<Row> rows = List.of();

    public DiffTab(AppContext app, String title, String key, Path root, Callable<String> source) {
        super(title, "fth-git-commit");
        this.key = "diff:" + key;
        this.root = root;
        this.source = source;
        for (CodeArea a : List.of(area, left, right)) {
            a.setEditable(false);
            a.getStyleClass().addAll("code-area", "diff-area");
            a.setStyle("-fx-font-size:" + app.prefs().editor.fontSize + "px;");
        }
        left.setParagraphGraphicFactory(i -> number(i, true));
        right.setParagraphGraphicFactory(i -> number(i, false));
        left.estimatedScrollYProperty().addListener((o, a, y) -> follow(right, y));
        right.estimatedScrollYProperty().addListener((o, a, y) -> follow(left, y));
        unified.getStyleClass().add("editor-scroll");
        sides.getItems().forEach(n -> n.getStyleClass().add("editor-scroll"));

        ToggleGroup group = new ToggleGroup();
        for (ToggleButton b : List.of(together, beside)) {
            b.getStyleClass().add("mode-button");
            b.setFocusTraversable(false);
            b.setToggleGroup(group);
        }
        Ui.keepOneSelected(group);
        (app.prefs().git.sideBySide ? beside : together).setSelected(true);
        beside.selectedProperty().addListener((o, a, on) -> {
            app.settings.updateQuietly(s -> s.git.sideBySide = on);
            arrange();
        });
        HBox bar = new HBox(2, together, beside);
        bar.setAlignment(Pos.CENTER_RIGHT);
        bar.getStyleClass().add("mode-bar");
        content.setTop(bar);
        arrange();
    }

    private void arrange() {
        content.setCenter(beside.isSelected() ? sides : unified);
    }

    /** Beide Seiten haben gleich viele Zeilen, also reicht dieselbe Hoehe. */
    private static void follow(CodeArea other, Double y) {
        if (y != null && Math.abs(other.getEstimatedScrollY() - y) > 0.5) other.scrollYToPixel(y);
    }

    private Node number(int line, boolean old) {
        int n = line >= rows.size() ? 0 : old ? rows.get(line).leftNumber() : rows.get(line).rightNumber();
        return Ui.label(n == 0 ? "" : String.valueOf(n), "diff-number");
    }

    @Override
    public void onShown() {
        Async.run(source, this::show, t -> show(Texts.message(t)));
    }

    private void show(String diff) {
        String text = diff.isBlank() ? "No differences." : diff.replace("\r\n", "\n").replace('\r', ' ');
        if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + "\n[truncated]";
        if (text.equals(area.getText())) return;
        area.replaceText(text);
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        for (String line : text.split("\n", -1)) {
            spans.add(List.of(styleOf(line)), line.length() + 1);
        }
        area.setStyleSpans(0, spans.create());
        area.moveTo(0);
        area.requestFollowCaret();
        rows = DiffRows.parse(text);
        fill(left, true);
        fill(right, false);
    }

    private void fill(CodeArea side, boolean old) {
        List<String> lines = new ArrayList<>();
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        for (Row r : rows) {
            String line = old ? r.left() : r.right();
            String shown = line == null ? "" : line;
            String style = r.kind() == DiffRows.Kind.HEAD ? styleOf(shown) : r.kind() == DiffRows.Kind.SAME ? "diff-context" : old ? "diff-del" : "diff-add";
            lines.add(shown);
            spans.add(List.of(style), shown.length() + 1);
        }
        side.replaceText(String.join("\n", lines));
        if (!rows.isEmpty()) side.setStyleSpans(0, spans.create());
        side.moveTo(0);
        side.requestFollowCaret();
    }

    private static String styleOf(String line) {
        if (line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") || line.startsWith("index ")) {
            return "diff-meta";
        }
        if (line.startsWith("@@")) return "diff-hunk";
        if (line.startsWith("+")) return "diff-add";
        if (line.startsWith("-")) return "diff-del";
        return "diff-context";
    }

    @Override
    public Node content() { return content; }

    @Override
    public String key() { return key; }

    @Override
    public Optional<Path> directory() { return Optional.of(root); }
}
