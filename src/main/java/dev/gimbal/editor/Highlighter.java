package dev.gimbal.editor;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Zerlegt Text in farbige Abschnitte. Zustandslos und damit von jedem Thread aus benutzbar. */
final class Highlighter {
    private final Pattern pattern;
    private final List<List<String>> styles;

    Highlighter(Language language) {
        pattern = language.rules().isEmpty() ? null : language.compile();
        styles = language.rules().stream().map(r -> List.of("syn-" + r.style())).toList();
    }

    StyleSpans<Collection<String>> highlight(String text) {
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        int last = 0;
        if (pattern != null) {
            try {
                Matcher m = pattern.matcher(text);
                while (m.find()) {
                    if (m.end() == m.start()) continue;
                    spans.add(List.of(), m.start() - last);
                    spans.add(styleOf(m), m.end() - m.start());
                    last = m.end();
                }
            } catch (StackOverflowError e) {
                // Extremer Text: Der Rest bleibt ungefaerbt, statt den Editor zu blockieren.
            }
        }
        spans.add(List.of(), text.length() - last);
        return spans.create();
    }

    private List<String> styleOf(Matcher m) {
        for (int i = 0; i < styles.size(); i++) if (m.start("r" + i) >= 0) return styles.get(i);
        return List.of();
    }
}
