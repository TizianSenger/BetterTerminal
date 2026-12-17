package dev.gimbal.git;

import dev.gimbal.core.Texts;
import dev.gimbal.core.Async;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.GimbalTab;
import javafx.scene.Node;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.nio.file.Path;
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
    private final CodeArea area = new CodeArea();
    private final VirtualizedScrollPane<CodeArea> content = new VirtualizedScrollPane<>(area);

    public DiffTab(AppContext app, String title, String key, Path root, Callable<String> source) {
        super(title, "fth-git-commit");
        this.key = "diff:" + key;
        this.root = root;
        this.source = source;
        area.setEditable(false);
        area.getStyleClass().addAll("code-area", "diff-area");
        area.setStyle("-fx-font-size:" + app.prefs().editor.fontSize + "px;");
        content.getStyleClass().add("editor-scroll");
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
