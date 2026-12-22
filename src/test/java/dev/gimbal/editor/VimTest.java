package dev.gimbal.editor;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Tastenfolgen und was Vim daraus macht. Der senkrechte Strich ist der Cursor. */
class VimTest {
    /** Ein Editor aus einem String. */
    static final class FakeHost implements Vim.Host {
        String text;
        int anchor;
        int caret;
        String clipboard = "";
        final List<String> ran = new ArrayList<>();
        final Deque<String> undo = new ArrayDeque<>();
        final Deque<String> redo = new ArrayDeque<>();

        FakeHost(String marked) {
            caret = marked.indexOf('|');
            anchor = caret;
            text = marked.replace("|", "");
        }

        @Override public String text() { return text; }
        @Override public int caret() { return caret; }
        @Override public int selectionStart() { return Math.min(anchor, caret); }
        @Override public int selectionEnd() { return Math.max(anchor, caret); }

        @Override
        public void move(int to) {
            assertTrue(to >= 0 && to <= text.length(), "Cursor ausserhalb: " + to);
            caret = to;
            anchor = to;
        }

        @Override
        public void select(int from, int to) {
            move(to);
            assertTrue(from >= 0 && from <= text.length());
            anchor = from;
        }

        @Override
        public void replace(int start, int end, String s) {
            if (text.substring(start, end).equals(s)) return;
            undo.push(text);
            redo.clear();
            text = text.substring(0, start) + s + text.substring(end);
            caret = start + s.length();
            anchor = caret;
        }

        @Override
        public void type(String key) {
            if ("<BS>".equals(key)) replace(Math.max(0, caret - 1), caret, "");
            else if ("<CR>".equals(key)) replace(caret, caret, "\n" + VimText.indent(text, caret));
            else if (key.length() == 1) replace(caret, caret, key);
        }

        private boolean step(Deque<String> from, Deque<String> to) {
            if (from.isEmpty()) return false;
            to.push(text);
            text = from.pop();
            caret = Math.min(caret, text.length());
            anchor = caret;
            return true;
        }

        @Override public boolean undo() { return step(undo, redo); }
        @Override public boolean redo() { return step(redo, undo); }
        @Override public int[] visibleLines() { return new int[]{0, 10}; }
        @Override public void scroll(String where) { ran.add("scroll " + where); }
        @Override public String clipboard() { return clipboard; }
        @Override public void clipboard(String s) { clipboard = s; }
        @Override public String indentUnit() { return "  "; }
        @Override public int tabSize() { return 2; }
        @Override public void comment(int start, int end) { ran.add("comment " + start + "-" + end); }
        @Override public void run(String command) { ran.add(command); }
        @Override public void close(boolean discard) { ran.add("close " + discard); }
        @Override public void open(String path) { ran.add("open " + path); }
        @Override public void changed() { }

        @Override
        public boolean save() {
            ran.add("save");
            return true;
        }

        String marked() {
            return text.substring(0, caret) + "|" + text.substring(caret);
        }
    }

    private static final Pattern KEY = Pattern.compile("<(?:Esc|CR|BS|Up|Down|Left|Right|Del|Home|End|C-.)>|(?s:.)");

    private static void press(Vim vim, FakeHost host, String keys) {
        Matcher m = KEY.matcher(keys);
        while (m.find()) {
            // Im Einfuegemodus tippt der Editor, Vim hoert nur mit
            if (vim.typing() && !m.group().matches("<Esc>|<C-.>")) host.type(m.group());
            vim.key(m.group());
        }
    }

    private static String after(String marked, String keys) {
        FakeHost host = new FakeHost(marked);
        press(new Vim(host), host, keys);
        return host.marked();
    }

    @TestFactory
    Stream<DynamicTest> behavesLikeVim() {
        String[][] cases = {
            // Bewegen
            {"|eins zwei.drei", "w", "eins |zwei.drei"}, {"|eins zwei.drei", "2w", "eins zwei|.drei"}, {"|eins zwei.drei x", "2W", "eins zwei.drei |x"},
            {"eins zwei|.drei", "b", "eins |zwei.drei"}, {"|eins zwei", "e", "ein|s zwei"}, {"|eins zwei", "ee", "eins zwe|i"}, {"eins zw|ei", "ge", "ein|s zwei"},
            {"|a\n\nb", "w", "a\n|\nb"}, {"|a\n\nb", "ww", "a\n\n|b"}, {"a\n\n|b", "b", "a\n|\nb"},
            {"|abc", "$", "ab|c"}, {"  ab|c", "0", "|  abc"}, {"  ab|c", "^", "  |abc"}, {"|abc", "lllll", "ab|c"}, {"ab|c", "hhhhh", "|abc"},
            {"lang|es\nab\nlanges", "jj", "lang|es\nab\nlanges".replace("lang|es\nab\nlanges", "langes\nab\nlang|es")}, {"|abc\nab\nabcd", "$jj", "abc\nab\nabc|d"},
            {"a\nb\n|c", "gg", "|a\nb\nc"}, {"|a\nb\nc", "G", "a\nb\n|c"}, {"|a\nb\nc", "2G", "a\n|b\nc"}, {"|a\n  b", "j", "a\n|  b"}, {"|a\n  b", "+", "a\n  |b"},
            {"|f(a, b)", "f,", "f(a|, b)"}, {"|a.b.c", "f.;", "a.b|.c"}, {"|a.b.c", "2f.,", "a|.b.c"}, {"|f(a, b)", "t,", "f(|a, b)"}, {"f(a, |b)", "Fa", "f(|a, b)"},
            {"|if (a(b)) {}", "%", "if (a(b)|) {}"}, {"if (a(b)|) {}", "%", "if |(a(b)) {}"}, {"|a\nb\n\nc", "}", "a\nb\n|\nc"}, {"a\n\nb\n|c", "{", "a\n|\nb\nc"},
            {"|rot gelb rot", "/rot<CR>", "rot gelb |rot"}, {"|rot gelb rot", "/rot<CR>n", "|rot gelb rot"}, {"rot gelb |rot", "?rot<CR>", "|rot gelb rot"},
            {"|rot rote rot", "*", "rot rote |rot"}, {"|aB ab", "/aB<CR>", "|aB ab"}, {"|x foobar fobar", "/fo\\+b<CR>", "x |foobar fobar"}, {"|x a(b", "/a(b<CR>", "x |a(b"},
            {"|a\nb\nc", "maG`a", "|a\nb\nc"}, {"|a\nb\nc", "G<C-o>", "|a\nb\nc"}, {"|a\nb\nc", "G<C-o><C-i>", "a\nb\n|c"},
            // Loeschen, aendern
            {"|eins zwei drei", "dw", "|zwei drei"}, {"|eins zwei drei", "d2w", "|drei"}, {"|eins zwei drei", "2dw", "|drei"}, {"eins |zwei\ndrei", "dw", "eins| \ndrei"},
            {"eins |zwei drei", "de", "eins | drei"}, {"eins zw|ei", "db", "eins |ei"}, {"eins |zwei", "D", "eins| "}, {"|abc", "x", "|bc"}, {"|abc", "2x", "|c"}, {"ab|c", "x", "a|b"}, {"ab|c", "X", "a|c"},
            {"a\n|b\nc", "dd", "a\n|c"}, {"a\nb\n|c", "dd", "a\n|b"}, {"|a\nb\nc", "2dd", "|c"}, {"|a", "dd", "|"}, {"a\n|b\nc\nd", "dj", "a\n|d"}, {"a\n|b\nc", "dG", "|a"}, {"a\nb\n|c", "dgg", "|"},
            {"|eins zwei", "cwneu<Esc>", "ne|u zwei"}, {"|eins zwei", "cWneu<Esc>", "ne|u zwei"}, {"  |a\nb", "ccneu<Esc>", "  ne|u\nb"}, {"eins |zwei", "Cneu<Esc>", "eins ne|u"}, {"|abc", "sXY<Esc>", "X|Ybc"},
            {"f(a, |b)", "dt)", "f(a, |)"}, {"|a b c", "dfb", "| c"}, {"|if (a) b", "d%", "| b"}, {"|a\nb\n\nc", "d}", "|\nc"}, {"|a b a", "d/a<CR>", "|a"},
            // Textobjekte
            {"eins zw|ei drei", "diw", "eins | drei"}, {"eins zw|ei drei", "daw", "eins |drei"}, {"eins zw|ei", "daw", "ein|s"}, {"f(a, \"x| y\")", "ci\"z<Esc>", "f(a, \"|z\")"},
            {"f(a|, b)", "di(", "f(|)"}, {"f(a, g(|b))", "da(", "f(a, |g)".replace("|g", "g|")}, {"f(a, g(|b))", "2di(", "f(|)"}, {"if {\n  a|\n  b\n}", "di{", "if {\n|}"}, {"if {\n  a|\n  b\n}", "ci{x<Esc>", "if {\n  |x\n}"},
            {"<b><i>a|b</i></b>", "dit", "<b><i>|</i></b>"}, {"<b><i>a|b</i></b>", "dat", "<b>|</b>"}, {"a\nb|\n\nc", "dap", "|c"}, {"x[|1]", "yi[P", "x[|11]"},
            // Einfuegen
            {"|abc", "ix<Esc>", "|xabc"}, {"|abc", "ax<Esc>", "a|xbc"}, {"a|bc", "Ix<Esc>", "|xabc"}, {"|abc", "Ax<Esc>", "abc|x"}, {"|a\nb", "ox<Esc>", "a\n|x\nb"}, {"a\n|b", "Ox<Esc>", "a\n|x\nb"},
            {"  |a", "ob<Esc>", "  a\n  |b"}, {"  |a", "o<Esc>", "  a\n|"}, {"|x", "3iab<Esc>", "ababa|bx"}, {"|", "ihallo<Esc>", "hall|o"}, {"|abc", "Rxy<Esc>", "x|yc"},
            // Kopieren
            {"|a\nb", "yyp", "a\n|a\nb"}, {"|a\nb", "yyP", "|a\na\nb"}, {"|a\nb", "yyjp", "a\nb\n|a"}, {"|a\nb", "yy2p", "a\n|a\na\nb"}, {"|eins zwei", "yw$p", "eins zweieins| "}, {"|ab", "xp", "b|a"},
            {"|a\nb", "ddp", "b\n|a"}, {"|eins zwei", "yiwwviwp", "eins ein|s"}, {"|a b", "\"ayiww\"byiw\"aP", "a |ab"}, {"|a b c", "yiwwdiw\"0P", "a |a c"}, {"|a b", "\"_dwP", "|b"},
            // Auswahl
            {"|eins zwei", "vwd", "|wei"}, {"|eins zwei", "ved", "| zwei"}, {"|a\nb\nc", "Vjd", "|c"}, {"eins |zwei", "vbd", "|wei"}, {"|abc def", "vwoy$p", "abc defabc |d"}, {"a|bc", "v$d", "|a"},
            {"|a\nb\nc", "VjJ", "a| b\nc"}, {"|abc", "vlU", "|ABc"}, {"|abc", "vlrx", "|xxc"}, {"f(a, |b)", "vi(d", "f(|)"}, {"|a\nb", "Vj>", "  |a\n  b".replace("  |a", "  |a")},
            // Sonstiges
            {"|a\nb", "J", "a| b"}, {"|f(\n  a)", "J", "f(| a)"}, {"|a\nb", "gJ", "a|b"}, {"|aBc", "~~~", "Ab|C"}, {"|eins zwei", "gUiw", "|EINS zwei"}, {"|Ab", "guu", "|ab"}, {"|abc", "rx", "|xbc"}, {"|abc", "3rx", "xx|x"},
            {"|a\nb", ">>", "  |a\nb"}, {"|a\nb", ">j", "  |a\n  b"}, {"    |a", "<<", "  |a"}, {"|x = 9;", "<C-a>", "x = 1|0;"}, {"|x = 1;", "3<C-x>", "x = -|2;"},
            // Punkt
            {"|a b c d", "dw.", "|c d"}, {"|eins zwei drei", "cwx<Esc>w.", "x |x drei"}, {"|a\nb", "Ax<Esc>j.", "ax\nb|x"}, {"|a\nb\nc\nd", "ddj.", "b\n|d"}, {"|abcdef", "vld.", "|ef"}, {"|a\nb\nc\nd", "Vjd.", "|"},
            {"|a\nb", "ox<Esc>.", "a\nx\n|x\nb"}, {"|a b c", "x3.", "|c"}, {"|abcabc", "fbx;.", "aca|c"},
            // Rueckgaengig
            {"|eins zwei", "cwabc<Esc>u", "|eins zwei"}, {"|eins", "ddu", "|eins"}, {"|eins", "cwabc<Esc>u<C-r>", "|abc"}, {"|a", "Ax<Esc>Ay<Esc>u", "a|x"}, {"|a b c", "dwdwuu", "|a b c"}, {"|a", "oxyz<Esc>.u", "a\nxy|z"},
            // Makros
            {"|a\nb\nc", "qqAx<Esc>jq2@q", "ax\nbx\nc|x"}, {"|1\n\n", "qayyp<C-a>q3@a", "1\n2\n3\n4\n|5\n\n"}, {"|a b", "qqdwq@q", "|"}, {"|a\nb\nc\nd", "qqqqqAx<Esc>j@qqu@q", "ax\nbx\ncx\nd|x"},
            // Doppelpunkt
            {"|rot rot\nrot", ":s/rot/blau/<CR>", "|blau rot\nrot"}, {"|rot rot\nrot", ":%s/rot/blau/g<CR>", "blau blau\n|blau"}, {"|a-b", ":s/\\(a\\)-\\(b\\)/\\2\\1&/<CR>", "|baa-b"}, {"|a b", ":s/ /\\r/<CR>", "a\n|b"},
            {"|a\nb\nc", ":3<CR>", "a\nb\n|c"}, {"|a\nb\nc", ":2,3d<CR>", "|a"}, {"|a\nb\nc", ":$<CR>", "a\nb\n|c"}, {"|x\nx\nx", "Vj:s/x/y/<CR>", "y\n|y\nx"}, {"|a/b", ":s#/#-#<CR>", "|a-b"},
        };
        return Stream.of(cases).map(c -> DynamicTest.dynamicTest(c[0].replace("\n", "⏎") + "  " + c[1],
                () -> assertEquals(c[2].replace("\n", "⏎"), after(c[0], c[1]).replace("\n", "⏎"))));
    }

    @TestFactory
    Stream<DynamicTest> blockSelectionWorksColumnByColumn() {
        String[][] cases = {
            {"|abc\ndef\nghi", "<C-v>jld", "|c\nf\nghi"},
            {"|abc\ndef\nghi", "<C-q>jld", "|c\nf\nghi"},
            {"|abc\ndef\nghi", "<C-v>jjIx<Esc>", "|xabc\nxdef\nxghi"},
            {"ab|c\nd\nabc", "<C-v>jjI#<Esc>", "ab|#c\nd\nab#c"},
            {"|abc\na", "<C-v>jlAz<Esc>", "ab|zc\na z"},
            {"|ab\nabcd\na", "<C-v>jj$Az<Esc>", "ab|z\nabcdz\naz"},
            {"|abc\nabc", "<C-v>jlcX<Esc>", "|Xc\nXc"},
            {"|abc\ndef", "<C-v>jlrx", "|xxc\nxxf"},
            {"|abc\ndef", "<C-v>j~", "|Abc\nDef"},
            {"|abc\ndef", "<C-v>jlU", "|ABc\nDEf"},
            {"|abc\ndef", "<C-v>jly$p", "abc|ab\ndefde"},
            {"|abc\ndef", "<C-v>jlyjjP", "abc\n|abdef\nde"},
            {"|abc\ndef", "<C-v>j$d", "|\n"},
            {"|abc\ndef", "<C-v>jlD", "|\n"},
            {"|abc\ndef", "<C-v>jl<Esc>", "abc\nd|ef"},
            {"|abc\ndef", "v<C-v>jld", "|c\nf"},
            {"|abc\ndef", "<C-v>jldu", "|abc\ndef"},
        };
        return Stream.of(cases).map(c -> DynamicTest.dynamicTest(c[0].replace("\n", "⏎") + "  " + c[1],
                () -> assertEquals(c[2], after(c[0], c[1]))));
    }

    /** Jeder Befehl nach dem Doppelpunkt, den Gimbal kennt, einmal. */
    @Test
    void everyColonCommand() {
        FakeHost host = new FakeHost("|eins\nzwei eins\ndrei");
        Vim vim = new Vim(host);
        press(vim, host, ":x<CR>:wa<CR>:bn<CR>:bp<CR>:sp<CR>:only<CR>:term<CR>:noh<CR>:e<CR>");
        assertEquals(List.of("save", "close false", "file.saveAll", "tab.next", "tab.previous", "view.split", "view.split", "tab.new", "file.find"), host.ran);
        press(vim, host, ":w other.txt<CR>");
        assertEquals("Saving under another name is not supported", vim.commandLine());
        press(vim, host, ":y<CR>");
        press(vim, host, ":s/eins/EINS/<CR>j&");
        assertTrue(host.text.contains("EINS"), host.text);
        press(vim, host, ":d<CR>:u<CR>:red<CR>");
        assertFalse(host.text.isEmpty());
    }

    @Test
    void blockModeShowsItself() {
        FakeHost host = new FakeHost("|abc\ndef");
        Vim vim = new Vim(host);
        press(vim, host, "<C-v>jl");
        assertEquals(Vim.Mode.VISUAL_BLOCK, vim.mode());
        press(vim, host, "<Esc>");
        assertEquals(Vim.Mode.NORMAL, vim.mode());
    }

    @Test
    void talksToTheApp() {
        FakeHost host = new FakeHost("|a\nb");
        Vim vim = new Vim(host);
        press(vim, host, ":w<CR>:q!<CR>:e src/A.java<CR>gtgT<C-w>wgdZZgcc");
        assertEquals(List.of("save", "close true", "open src/A.java", "tab.next", "tab.previous", "view.focusOther", "code.definition",
                "save", "close false", "comment 0-1"), host.ran);
        press(vim, host, ":quark<CR>");
        assertEquals("Not supported: quark", vim.commandLine());
        press(vim, host, "l");
        assertEquals("", vim.commandLine());
    }

    @Test
    void showsModeAndPendingKeys() {
        FakeHost host = new FakeHost("|a b");
        Vim vim = new Vim(host);
        press(vim, host, "2d");
        assertEquals("2d", vim.pendingKeys());
        press(vim, host, "<Esc>v");
        assertEquals(Vim.Mode.VISUAL, vim.mode());
        press(vim, host, "<Esc>qa");
        assertEquals("rec @a ", vim.pendingKeys());
        press(vim, host, "q/x");
        assertEquals("/x", vim.commandLine());
        press(vim, host, "<Esc>i");
        assertTrue(vim.typing());
    }

    @Test
    void takesOverMouseSelectionAndForeignClipboard() {
        FakeHost host = new FakeHost("eins zwei|");
        Vim vim = new Vim(host);
        host.select(0, 4);
        press(vim, host, "y");
        assertEquals("eins", host.clipboard);
        host.clipboard = "aus dem Browser";
        press(vim, host, "0P");
        assertTrue(host.text.startsWith("aus dem Browsereins"), host.text);
    }

    @Test
    void deletedLineBeatsOldClipboard() {
        // In der Zwischenablage liegt schon etwas von vorher; ddp tauscht trotzdem die Zeilen
        FakeHost host = new FakeHost("|eins\nzwei\n");
        host.clipboard = "https://example.invalid";
        Vim vim = new Vim(host);
        press(vim, host, "ddp");
        assertEquals("zwei\n|eins\n", host.marked());
        assertEquals("https://example.invalid", host.clipboard, "Geloeschtes verdraengt die Zwischenablage nicht");
        // Wird danach woanders kopiert, gilt das neue
        host.clipboard = "neu\n";
        press(vim, host, "p");
        assertEquals("zwei\neins\n|neu\n", host.marked());
    }

    /** Zufaellige Tasten: Nichts darf abstuerzen, der Cursor bleibt im Text, und Esc fuehrt immer zurueck. */
    @Test
    void survivesRandomKeys() {
        String[] keys = ("a b c d e f g h i j k l m n o p r s t u v w x y z A B C D E F G H I J K L M N O P R S T U V W X Y 0 1 2 3 $ ^ _ % { } ( ) [ ] < > "
                + "' \" ` ~ . , ; / ? : * # & | + - = <Esc> <Esc> <Esc> <CR> <BS> <Del> <Up> <Down> <Left> <Right> <Home> <End> <C-d> <C-u> <C-r> <C-a> <C-x> <C-o> <C-i> <C-w> <C-v> <C-v> <C-q>").split(" ");
        String[] texts = {"|", "|a", "\n|\n", "|eins zwei\n\n  drei(vier, \"fuenf\") {\n    sechs[7];\n  }\n\nacht\n", "a\n|", "<p><b>|x</b>\n</p>\tende"};
        java.util.Random random = new java.util.Random(2026);
        for (int run = 0; run < 5000; run++) {
            FakeHost host = new FakeHost(texts[run % texts.length]);
            Vim vim = new Vim(host);
            StringBuilder pressed = new StringBuilder();
            try {
                for (int i = 0; i < 80; i++) {
                    String k = keys[random.nextInt(keys.length)];
                    pressed.append(k);
                    press(vim, host, k);
                    if (host.text.length() > 5000) break; // 99p wird sonst riesig
                }
                press(vim, host, "<Esc><Esc><Esc>");
                assertEquals(Vim.Mode.NORMAL, vim.mode());
                assertEquals(host.caret, VimText.clamp(host.text, host.caret), "Cursor auf einem Zeichen");
            } catch (RuntimeException | AssertionError e) {
                throw new AssertionError("Text " + texts[run % texts.length].replace("\n", "⏎") + " Tasten " + pressed, e);
            }
        }
    }

    @Test
    void endlessMacroStops() {
        FakeHost host = new FakeHost("|a");
        Vim vim = new Vim(host);
        press(vim, host, "qqq");
        press(vim, host, "qqix<Esc>@qq");
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> press(vim, host, "@q"));
    }
}
