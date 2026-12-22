package dev.gimbal.editor;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.GimbalTab;
import javafx.application.Platform;
import javafx.scene.Node;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Nur lesbarer Quelltext einer Bibliotheksklasse, z. B. java.util.List. */
final class SourceTab extends GimbalTab {
    private final CodeArea area = new dev.gimbal.ui.PlainCodeArea();
    private final VirtualizedScrollPane<CodeArea> content = new VirtualizedScrollPane<>(area);
    private final String uri;

    SourceTab(AppContext app, String uri, CompletableFuture<String> source, int line) {
        super(name(uri), "fth-book");
        this.uri = uri;
        tooltipProperty().set(name(uri) + " (read-only)");
        area.getStyleClass().add("code-area");
        area.setEditable(false);
        area.setParagraphGraphicFactory(LineNumberFactory.get(area));
        area.setStyle("-fx-font-family:\"" + app.prefs().terminal.fontFamily.replace("\"", "") + "\";-fx-font-size:"
                + app.prefs().editor.fontSize + "px;");
        content.getStyleClass().add("editor-scroll");
        Highlighter highlighter = new Highlighter(app.languages.of(Path.of("A.java")));
        source.whenComplete((text, t) -> Platform.runLater(() -> {
            String s = t != null || text == null ? "The source is not available." : text.replace("\r\n", "\n");
            area.replaceText(s);
            if (!s.isEmpty()) area.setStyleSpans(0, highlighter.highlight(s));
            int p = Math.max(0, Math.min(line - 1, area.getParagraphs().size() - 1));
            area.moveTo(p, 0);
            area.showParagraphAtCenter(p);
        }));
    }

    /** {@code jdt://contents/java.base/java.util/List.class?...} wird zu {@code List.class}. */
    static String name(String uri) {
        String path = uri.replaceFirst("[?#].*$", "");
        return URLDecoder.decode(path.substring(path.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
    }

    @Override
    public Node content() { return content; }

    @Override
    public String key() { return uri.replaceFirst("#.*$", ""); }

    @Override
    public void onShown() { area.requestFocus(); }
}
