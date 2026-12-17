package dev.gimbal.editor;

import dev.gimbal.Fx;
import dev.gimbal.core.Settings;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** In den Texten steht {@code |} fuer den Cursor. */
class TypingAssistTest {
    private final LanguageRegistry languages = new LanguageRegistry(null);
    private final Settings.Editor prefs = new Settings.Editor();

    private String after(String file, String before, Consumer<TypingAssist> action) throws Exception {
        return Fx.get(() -> {
            CodeArea area = new CodeArea(before.replace("|", ""));
            area.moveTo(before.indexOf('|'));
            action.accept(new TypingAssist(area, languages.of(Path.of(file)), () -> prefs));
            return new StringBuilder(area.getText()).insert(area.getCaretPosition(), '|').toString();
        });
    }

    @Test
    void pairsBracketsAndQuotes() throws Exception {
        assertEquals("foo(|)", after("A.java", "foo|", t -> t.typePair('(')));
        assertEquals("foo()|", after("A.java", "foo(|)", t -> t.typePair(')')));
        assertEquals("foo|", after("A.java", "foo(|)", TypingAssist::deletePair));
        assertEquals("don|", after("a.md", "don|", t -> t.typePair('\'')), "Apostroph im Wort bleibt einzeln");
        assertEquals("|abc", after("A.java", "|abc", t -> t.typePair('(')), "vor einem Wort keine Klammer schliessen");
        prefs.autoCloseBrackets = false;
        assertEquals("foo|", after("A.java", "foo|", t -> t.typePair('(')));
    }

    @Test
    void indentsNewLines() throws Exception {
        assertEquals("    a;\n    |", after("A.java", "    a;|", TypingAssist::newLine));
        assertEquals("if {\n    |\n}", after("A.java", "if {|}", TypingAssist::newLine));
        assertEquals("def f():\n    |", after("a.py", "def f():|", TypingAssist::newLine));
        assertEquals("a:\n|", after("a.java", "a:|", TypingAssist::newLine));
    }

    @Test
    void togglesComments() throws Exception {
        assertEquals("  // a|", after("A.java", "  a|", TypingAssist::toggleComment));
        assertEquals("  a|", after("A.java", "  // a|", TypingAssist::toggleComment));
        assertEquals("# a|", after("a.py", "a|", TypingAssist::toggleComment));
        assertEquals("{}|", after("a.json", "{}|", TypingAssist::toggleComment), "JSON kennt keine Kommentare");
    }

    @Test
    void movesAndDuplicatesLines() throws Exception {
        assertEquals("b\na|\nc", after("a.txt", "a|\nb\nc", t -> t.moveLines(1)));
        assertEquals("a|\nb", after("a.txt", "a|\nb", t -> t.moveLines(-1)));
        assertEquals("a\na|\nb", after("a.txt", "a|\nb", TypingAssist::duplicateLine));
        assertEquals("c\nd\na\nb|\n", after("a.txt", "|a\nb\nc\nd\n", t -> {
            t.selectFirstLines(2);
            t.moveLines(1);
            t.moveLines(1);
        }), "beide Zeilen bleiben ausgewaehlt und wandern zusammen");
        assertEquals("a|", after("a.txt", "    a|", t -> t.indent(true)));
    }
}
