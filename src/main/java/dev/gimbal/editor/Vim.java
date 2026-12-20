package dev.gimbal.editor;

import dev.gimbal.editor.VimText.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vim-Tasten fuer den Editor, ohne JavaFX. Tasten kommen einzeln: ein Zeichen oder {@code <Esc>}, {@code <CR>},
 * {@code <BS>}, {@code <C-r>} und so weiter. Im Einfuegemodus tippt der Editor selbst; hier kommt dann nur an, was
 * fuer Makros und das Beenden wichtig ist.
 */
final class Vim {
    enum Mode { NORMAL, INSERT, REPLACE, VISUAL, VISUAL_LINE, VISUAL_BLOCK, COMMAND }

    /** Was Vim vom Editor braucht. */
    interface Host {
        String text();

        int caret();

        int selectionStart();

        int selectionEnd();

        void move(int caret);

        void select(int from, int to);

        void replace(int start, int end, String text);

        /** Ein Zeichen oder {@code <CR>}, {@code <BS>} wie im Einfuegemodus getippt; fuer Makros. */
        void type(String key);

        boolean undo();

        boolean redo();

        /** Erste und letzte sichtbare Zeile, ab 0. */
        int[] visibleLines();

        /** @param where "top", "center", "bottom", "up" oder "down" */
        void scroll(String where);

        String clipboard();

        void clipboard(String text);

        String indentUnit();

        int tabSize();

        void comment(int start, int end);

        /** Befehl der App, z. B. tab.next. */
        void run(String command);

        boolean save();

        void close(boolean discard);

        void open(String path);

        /** Modus, Eingabezeile oder Hinweis haben sich geaendert. */
        void changed();

        /** Blockauswahl anzeigen: je Zeile ein Bereich {von, bis}; leer = keine. */
        default void showBlock(List<int[]> parts) {}
    }

    /** @param block Spalten aus einer Blockauswahl, je Zeile ein Stueck; "p" fuegt sie wieder spaltenweise ein */
    private record Register(String text, boolean linewise, boolean block) {
        Register(String text, boolean linewise) {
            this(text, linewise, false);
        }
    }


    private enum Kind { EXCLUSIVE, INCLUSIVE, LINE }

    private record Move(int to, Kind kind) {}

    private static final int MAX_STEPS = 100_000;
    private static final long MACRO_NANOS = 5_000_000_000L;
    private static final String MOTIONS_THAT_CAN_FAIL = "jk;,fFtTnN%*#'`+-";
    private static final int MAX_COUNT = 9_999;
    private static final Move NONE = null;

    private final Host host;
    private final VimCommands commands;
    private Mode mode = Mode.NORMAL;
    private final List<String> pending = new ArrayList<>();
    private boolean incomplete;
    private int read;

    private int anchor;
    private int head;
    /** Blockauswahl bis zum Zeilenende, nach "$". */
    private boolean toEol;
    /** Nach "I", "A" oder "c" in einer Blockauswahl: Was in der ersten Zeile getippt wird, kommt beim Verlassen in alle. */
    private BlockInsert blockInsert;
    private int wantedColumn = -1;
    private int lastCaret = -1;

    private final Map<Character, Register> registers = new HashMap<>();
    private String seenClipboard = "";
    private final Map<Character, int[]> marks = new HashMap<>();
    private final List<int[]> jumps = new ArrayList<>();
    private int jump;

    private char findCommand;
    private char findChar;
    private Pattern search;
    private boolean searchForward = true;

    private String prompt = "";
    private StringBuilder line = new StringBuilder();
    private Mode before = Mode.NORMAL;
    private String message = "";
    private final List<String> history = new ArrayList<>();
    private int historyAt;

    /** Letzte Aenderung fuer den Punkt: Tasten, danach eingefuegter Text und Groesse der Auswahl. */
    private List<String> change = List.of();
    private String changeText;
    private int[] changeVisual;
    private List<String> running = List.of();
    private int[] runningVisual;
    private boolean repeating;

    private String insertBefore = "";
    private int insertAt;
    private int insertCount = 1;
    private int undoMark;
    /** Zusammengehoerige Aenderungen: Stand davor und danach, damit "u" sie auf einmal zuruecknimmt. */
    private final Map<Integer, Integer> undoTo = new HashMap<>();
    private final Map<Integer, Integer> redoTo = new HashMap<>();

    private char recording;
    private final List<String> recorded = new ArrayList<>();
    private final Map<Character, List<String>> macros = new HashMap<>();
    private char lastMacro;
    /** Tasten laufender Makros, vorn die naechste. */
    private final Deque<String> feed = new ArrayDeque<>();
    private boolean playing;
    /** Eine Bewegung ging ins Leere; das beendet Makros. */
    private boolean failed;
    /** Wartet auf das Ziel einer Suche, z. B. nach "d/". */
    private IntConsumer onFound;

    Vim(Host host) {
        this.host = host;
        commands = new VimCommands(host);
    }

    Mode mode() {
        return mode;
    }

    boolean typing() {
        return mode == Mode.INSERT;
    }

    /** Angefangener Befehl, Makroaufnahme; leer = nichts. */
    String pendingKeys() {
        return (recording == 0 ? "" : "rec @" + recording + " ") + String.join("", pending);
    }

    /** Zeile unter dem Editor: Eingabe nach ":" und "/" oder ein Hinweis. */
    String commandLine() {
        return mode == Mode.COMMAND ? prompt + line : message;
    }

    /** Beim Ein- und Ausschalten. */
    void reset() {
        mode = Mode.NORMAL;
        pending.clear();
        message = "";
        recording = 0;
        host.changed();
    }

    // ---------------------------------------------------------------- Tasten

    void key(String k) {
        if (recording != 0) recorded.add(k);
        handle(k);
        long end = System.nanoTime() + MACRO_NANOS;
        playing = true;
        while (!feed.isEmpty()) {
            if (failed || System.nanoTime() > end) feed.clear();
            else handle(feed.poll());
        }
        playing = false;
        host.changed();
    }

    private void handle(String k) {
        message = "";
        failed = false;
        switch (mode) {
            case COMMAND -> commandKey(k);
            case INSERT, REPLACE -> insertKey(k);
            default -> normalKey(k);
        }
    }

    private void normalKey(String k) {
        syncSelection();
        if ("<Esc>".equals(k)) {
            boolean idle = pending.isEmpty();
            pending.clear();
            if (idle && visual()) leaveVisual();
            return;
        }
        pending.add(k);
        read = 0;
        incomplete = false;
        running = List.copyOf(pending);
        runningVisual = visual() ? selectionSize() : null;
        if (mode == Mode.VISUAL_BLOCK) blockCommand();
        else if (visual()) visualCommand();
        else normalCommand();
        if (!incomplete) pending.clear();
        if (mode == Mode.NORMAL && !incomplete) {
            host.move(VimText.clamp(text(), host.caret()));
            lastCaret = host.caret();
        }
    }

    /** Mit der Maus markiert oder geklickt: Vim uebernimmt, was der Editor zeigt. */
    private void syncSelection() {
        boolean selected = host.selectionEnd() > host.selectionStart();
        if (mode == Mode.NORMAL && selected) {
            mode = Mode.VISUAL;
            boolean back = host.caret() == host.selectionStart();
            anchor = back ? host.selectionEnd() - 1 : host.selectionStart();
            head = back ? host.selectionStart() : host.selectionEnd() - 1;
        } else if (visual() && mode != Mode.VISUAL_BLOCK && !selected && !text().isEmpty() && !onEmptySelection()) {
            mode = Mode.NORMAL;
        }
        if (host.caret() != lastCaret && !visual()) wantedColumn = -1;
    }

    private boolean onEmptySelection() {
        return host.caret() == head && VimText.lineEnd(text(), head) == head;
    }

    private String next() {
        if (read < pending.size()) return pending.get(read++);
        incomplete = true;
        return "";
    }

    private int count() {
        int n = 0;
        while (read < pending.size()) {
            String k = pending.get(read);
            if (k.length() != 1 || k.charAt(0) < '0' || k.charAt(0) > '9' || n == 0 && k.charAt(0) == '0') break;
            n = Math.min(MAX_COUNT, n * 10 + k.charAt(0) - '0');
            read++;
        }
        return n;
    }

    private String text() {
        return host.text();
    }

    private boolean visual() {
        return mode == Mode.VISUAL || mode == Mode.VISUAL_LINE || mode == Mode.VISUAL_BLOCK;
    }

    private void normalCommand() {
        int count = count();
        char register = 0;
        String k = next();
        if ("\"".equals(k)) {
            String r = next();
            if (incomplete) return;
            register = r.charAt(0);
            count = Math.max(count, count());
            k = next();
        }
        if (incomplete) return;
        int n = Math.max(1, count);
        int p = host.caret();
        String operator = operator(k);
        if (incomplete) return;
        if (operator != null) {
            operatorCommand(operator, count, register, p);
            return;
        }
        Move move = motion(k, n, count > 0, p, false);
        if (incomplete) return;
        if (move != NONE) {
            go(move.to);
            return;
        }
        if (k.length() == 1 && MOTIONS_THAT_CAN_FAIL.contains(k)) {
            failed = true;
            return;
        }
        simpleCommand(k, n, count, register, p);
    }

    /** Operator zur Taste; zweiteilige wie {@code gu} lesen weiter. Null = keiner. */
    private String operator(String k) {
        if (List.of("d", "c", "y", ">", "<", "=").contains(k)) return k;
        if (!"g".equals(k)) return null;
        String second = next();
        if (List.of("u", "U", "~", "c").contains(second)) return "g" + second;
        if (!incomplete) read--;
        return null;
    }

    private void operatorCommand(String op, int firstCount, char register, int p) {
        int second = count();
        int n = Math.max(1, firstCount) * Math.max(1, second);
        boolean counted = firstCount > 0 || second > 0;
        String k = next();
        if (incomplete) return;
        String t = text();
        if (k.equals(op.substring(op.length() - 1)) || "g".equals(k) && op.length() == 2 && k.equals(peekSame(op))) {
            int last = VimText.line(t, p, Math.min(n, MAX_COUNT) - 1);
            apply(op, new Range(p, last < 0 ? t.length() : last, true), register, 1);
            return;
        }
        if (incomplete) return;
        if ("i".equals(k) || "a".equals(k)) {
            String which = next();
            if (incomplete) return;
            Range r = VimText.object(t, p, "a".equals(k), which.charAt(0), n);
            if (r != null) apply(op, r, register, 1);
            return;
        }
        // "cw" laesst den Leerraum hinter dem Wort stehen
        boolean onWord = p < t.length() && !Character.isWhitespace(t.charAt(p));
        if ("c".equals(op) && onWord && "w".equalsIgnoreCase(k)) {
            boolean big = "W".equals(k);
            int end = p;
            for (int i = 0; i < n; i++) end = i == 0 ? endOfWord(t, p, big) : VimText.wordEnd(t, end, big);
            apply(op, new Range(p, end + 1, false), register, 1);
            return;
        }
        if ("/".equals(k) || "?".equals(k)) {
            openLine(k, "");
            onFound = to -> apply(op, range(text(), p, exclusive(to), k), register, 1);
            return;
        }
        Move m = motion(k, n, counted, p, true);
        if (incomplete) return;
        if (m == NONE) {
            failed = true;
            return;
        }
        apply(op, range(t, p, m, k), register, 1);
    }

    /** {@code gugu} und {@code g~g~} meinen die ganze Zeile wie {@code guu}. */
    private String peekSame(String op) {
        String last = next();
        if (last.equals(op.substring(1))) return "g";
        if (!incomplete) read--;
        return "";
    }

    private static int endOfWord(String t, int p, boolean big) {
        int next = VimText.wordEnd(t, p - 1, big);
        return Math.max(p, next);
    }

    private static Range range(String t, int p, Move m, String key) {
        int start = Math.min(p, m.to);
        int end = Math.max(p, m.to);
        if (m.kind == Kind.LINE) return new Range(start, end, true);
        if (m.kind == Kind.INCLUSIVE) return new Range(start, Math.min(t.length(), end + 1), false);
        int lineEnd = VimText.lineEnd(t, start);
        if (end > lineEnd && "w".equalsIgnoreCase(key)) {
            // Das letzte Wort einer Zeile reicht nur bis zum Zeilenende
            int trimmed = end;
            while (trimmed > start && Character.isWhitespace(t.charAt(trimmed - 1))) trimmed--;
            return new Range(start, Math.max(trimmed, Math.min(lineEnd, end)), false);
        }
        if (end > lineEnd && end == VimText.lineStart(t, end)) {
            end--;
            if (t.substring(VimText.lineStart(t, start), start).isBlank()) return new Range(start, end, true);
        }
        return new Range(start, end, false);
    }

    // ---------------------------------------------------------------- Bewegungen

    private void go(int to) {
        if (visual()) {
            head = Math.max(0, Math.min(to, text().length()));
            showSelection();
        } else {
            host.move(VimText.clamp(text(), to));
        }
    }

    private void remember(int p) {
        while (jumps.size() > jump) jumps.remove(jumps.size() - 1);
        jumps.add(position(p));
        if (jumps.size() > 100) jumps.remove(0);
        jump = jumps.size();
        marks.put('\'', position(p));
    }

    /** Zeile und Spalte: ueberstehen Aenderungen an anderen Stellen besser als eine Zeichenposition. */
    private int[] position(int p) {
        String t = text();
        int start = VimText.lineStart(t, p);
        return new int[]{(int) t.substring(0, start).chars().filter(c -> c == '\n').count() + 1, p - start};
    }

    private int offset(int[] position) {
        int start = VimText.lineNumber(text(), position[0]);
        return Math.min(start + position[1], VimText.lineEnd(text(), start));
    }

    private Move motion(String k, int n, boolean counted, int p, boolean operating) {
        String t = text();
        if (!List.of("j", "k", "<Down>", "<Up>", "$").contains(k)) wantedColumn = -1;
        int lineStart = VimText.lineStart(t, p);
        int lineEnd = VimText.lineEnd(t, p);
        return switch (k) {
            case "h", "<Left>", "<BS>" -> p == lineStart && operating ? NONE : exclusive(Math.max(lineStart, p - n));
            case "l", "<Right>", " " -> exclusive(Math.min(operating || visual() ? lineEnd : Math.max(lineStart, lineEnd - 1), p + n));
            case "j", "<Down>", "k", "<Up>" -> vertical(t, p, "j".equals(k) || "<Down>".equals(k) ? n : -n, operating);
            case "+", "<CR>", "-" -> lineMove(t, VimText.line(t, p, "-".equals(k) ? -n : n));
            case "_" -> lineMove(t, VimText.line(t, p, n - 1));
            case "0", "<Home>" -> exclusive(lineStart);
            case "^" -> exclusive(VimText.firstNonBlank(t, p));
            case "$", "<End>" -> {
                wantedColumn = Integer.MAX_VALUE;
                int line = VimText.line(t, p, n - 1);
                int start = line < 0 ? lineStart : line;
                yield new Move(Math.max(start, VimText.lineEnd(t, start) - 1), Kind.INCLUSIVE);
            }
            case "|" -> exclusive(Math.min(lineEnd, lineStart + n - 1));
            case "w", "W" -> repeat(p, n, q -> VimText.wordForward(t, q, "W".equals(k)), Kind.EXCLUSIVE);
            case "b", "B" -> repeat(p, n, q -> VimText.wordBack(t, q, "B".equals(k)), Kind.EXCLUSIVE);
            case "e", "E" -> repeat(p, n, q -> VimText.wordEnd(t, q, "E".equals(k)), Kind.INCLUSIVE);
            case "f", "F", "t", "T" -> {
                String c = next();
                if (incomplete) yield NONE;
                findCommand = k.charAt(0);
                findChar = c.charAt(0);
                yield find(t, p, findCommand, n);
            }
            case ";" -> findCommand == 0 ? NONE : find(t, p, findCommand, n);
            case "," -> findCommand == 0 ? NONE : find(t, p, swapCase(findCommand), n);
            case "}" -> repeat(p, n, q -> VimText.paragraph(t, q, true), Kind.EXCLUSIVE);
            case "{" -> repeat(p, n, q -> VimText.paragraph(t, q, false), Kind.EXCLUSIVE);
            case "%" -> {
                int to = VimText.matching(t, p);
                if (to < 0) yield NONE;
                remember(p);
                yield new Move(to, Kind.INCLUSIVE);
            }
            case "G" -> {
                remember(p);
                yield lineMove(t, VimText.lineNumber(t, counted ? n : Integer.MAX_VALUE));
            }
            case "g" -> afterG(t, p, n, counted);
            case "H", "M", "L" -> {
                int[] seen = host.visibleLines();
                int line = "H".equals(k) ? seen[0] + n - 1 : "L".equals(k) ? seen[1] - n + 1 : (seen[0] + seen[1]) / 2;
                yield lineMove(t, VimText.lineNumber(t, Math.max(seen[0], Math.min(seen[1], line)) + 1));
            }
            case "n", "N" -> {
                if (search == null) {
                    message = "Nothing searched yet";
                    yield NONE;
                }
                yield searchMove(p, "n".equals(k) == searchForward, n);
            }
            case "*", "#" -> {
                Range word = wordUnder(t, p);
                if (word == null) yield NONE;
                searchForward = "*".equals(k);
                search = Pattern.compile("\\b" + Pattern.quote(t.substring(word.start(), word.end())) + "\\b");
                yield searchMove(searchForward ? p : word.start(), searchForward, n);
            }
            case "'", "`" -> {
                String m = next();
                if (incomplete) yield NONE;
                int[] mark = marks.get("`".equals(m) ? '\'' : m.charAt(0));
                if (mark == null) {
                    message = "Mark " + m + " is not set";
                    yield NONE;
                }
                int to = offset(mark);
                remember(p);
                yield "`".equals(k) ? exclusive(to) : lineMove(t, to);
            }
            default -> NONE;
        };
    }

    private static Move exclusive(int to) {
        return new Move(to, Kind.EXCLUSIVE);
    }

    private static Move lineMove(String t, int line) {
        return line < 0 ? NONE : new Move(VimText.firstNonBlank(t, line), Kind.LINE);
    }

    private static char swapCase(char c) {
        return Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c);
    }

    private static Move repeat(int p, int n, java.util.function.IntUnaryOperator step, Kind kind) {
        int q = p;
        for (int i = 0; i < n; i++) {
            int next = step.applyAsInt(q);
            if (next == q) break;
            q = next;
        }
        return new Move(q, kind);
    }

    private Move vertical(String t, int p, int by, boolean operating) {
        int start = VimText.lineStart(t, p);
        if (wantedColumn < 0) wantedColumn = p - start;
        int line = VimText.line(t, p, by);
        if (line < 0) {
            if (operating || Math.abs(by) == 1) return NONE;
            line = VimText.lineNumber(t, by > 0 ? Integer.MAX_VALUE : 1); // "10j" kurz vor dem Ende
        }
        int end = VimText.lineEnd(t, line);
        int to = wantedColumn > end - line ? end : line + wantedColumn;
        return new Move(visual() && to == end && end > line ? end - 1 : to, Kind.LINE);
    }

    private Move find(String t, int p, char command, int n) {
        int to = VimText.findChar(t, p, command, findChar, n);
        if (to < 0) return NONE;
        return new Move(to, command == 'f' || command == 't' ? Kind.INCLUSIVE : Kind.EXCLUSIVE);
    }

    private Move afterG(String t, int p, int n, boolean counted) {
        String k = next();
        if (incomplete) return NONE;
        switch (k) {
            case "g" -> {
                remember(p);
                return lineMove(t, VimText.lineNumber(t, counted ? n : 1));
            }
            case "e", "E" -> {
                return repeat(p, n, q -> VimText.wordEndBack(t, q, "E".equals(k)), Kind.INCLUSIVE);
            }
            case "_" -> {
                int end = VimText.lineEnd(t, p);
                while (end > VimText.lineStart(t, p) + 1 && VimText.isBlank(t.charAt(end - 1))) end--;
                return new Move(Math.max(VimText.lineStart(t, p), end - 1), Kind.INCLUSIVE);
            }
            case "j", "k" -> {
                return vertical(t, p, "j".equals(k) ? n : -n, false);
            }
            default -> {
                read--;
                return NONE;
            }
        }
    }

    private static Range wordUnder(String t, int p) {
        int q = p;
        int end = VimText.lineEnd(t, p);
        while (q < end && !Character.isLetterOrDigit(t.charAt(q)) && t.charAt(q) != '_') q++;
        return q == end ? null : VimText.object(t, q, false, 'w', 1);
    }

    private Move searchMove(int p, boolean forward, int n) {
        String t = text();
        int to = p;
        for (int i = 0; i < n; i++) {
            int found = forward ? searchNext(t, to) : searchBefore(t, to);
            if (found < 0) {
                message = "Not found: " + search.pattern();
                return NONE;
            }
            to = found;
        }
        remember(p);
        return exclusive(to);
    }

    private int searchNext(String t, int p) {
        Matcher m = search.matcher(t);
        if (p + 1 <= t.length() && m.find(p + 1)) return m.start();
        if (!m.find(0)) return -1;
        message = "Continued at the top";
        return m.start();
    }

    private int searchBefore(String t, int p) {
        Matcher m = search.matcher(t);
        int last = -1;
        int any = -1;
        while (m.find()) {
            if (m.start() < p) last = m.start();
            any = m.start();
        }
        if (last < 0 && any >= 0) message = "Continued at the bottom";
        return last < 0 ? any : last;
    }

    // ---------------------------------------------------------------- Operatoren

    private void apply(String op, Range r, char register, int times) {
        String t = text();
        int start = r.from(t);
        int end = r.to(t);
        if (!"y".equals(op)) noteChange();
        switch (op) {
            case "y" -> {
                yank(t, start, end, r.linewise(), register, true);
                int p = host.caret();
                boolean sameLine = VimText.lineStart(t, p) == start;
                if (!r.linewise() || !sameLine) host.move(start);
            }
            case "d" -> {
                yank(t, start, end, r.linewise(), register, false);
                if (r.linewise()) {
                    deleteLines(t, start, end);
                } else {
                    host.replace(start, end, "");
                    host.move(start);
                }
            }
            case "c" -> {
                yank(t, start, end, r.linewise(), register, false);
                int from = r.linewise() ? Math.min(end, start + VimText.indent(t, start).length()) : start;
                undoMark = t.hashCode();
                host.replace(from, end, "");
                host.move(from);
                insert(1, true);
            }
            case ">", "<" -> {
                int from = VimText.lineStart(t, start);
                int to = VimText.lineEnd(t, lastOf(t, start, end));
                host.replace(from, to, shift(t.substring(from, to), ">".equals(op), times));
                host.move(VimText.firstNonBlank(text(), start));
            }
            case "=" -> host.run("code.format");
            case "gc" -> {
                host.comment(start, lastOf(t, start, end));
                host.move(VimText.firstNonBlank(text(), Math.min(start, text().length())));
            }
            default -> {
                String s = t.substring(start, end);
                host.replace(start, end, "gu".equals(op) ? s.toLowerCase(java.util.Locale.ROOT) : "gU".equals(op)
                        ? s.toUpperCase(java.util.Locale.ROOT) : toggleCase(s));
                host.move(start);
            }
        }
    }

    /** Bei einem Bereich bis zum Zeilenanfang gehoert diese Zeile nicht mehr dazu. */
    private static int lastOf(String t, int start, int end) {
        return end > start && VimText.lineStart(t, end) == end && end <= t.length() && t.charAt(end - 1) == '\n' ? end - 1 : end;
    }

    private void deleteLines(String t, int start, int end) {
        if (end < t.length()) {
            host.replace(start, end + 1, "");
            host.move(VimText.firstNonBlank(text(), start));
        } else {
            host.replace(Math.max(0, start - 1), end, "");
            host.move(VimText.firstNonBlank(text(), Math.max(0, start - 1)));
        }
    }

    static String toggleCase(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) out.append(swapCase(c));
        return out.toString();
    }

    private String shift(String lines, boolean right, int times) {
        return java.util.Arrays.stream(lines.split("\n", -1)).map(l -> !right ? unindent(l, times) : l.isBlank() ? l : host.indentUnit().repeat(times) + l)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private String unindent(String l, int times) {
        String s = l;
        for (int i = 0; i < times; i++) {
            if (s.startsWith("\t")) {
                s = s.substring(1);
                continue;
            }
            int n = 0;
            while (n < host.tabSize() && n < s.length() && s.charAt(n) == ' ') n++;
            s = s.substring(n);
        }
        return s;
    }

    private void yank(String t, int start, int end, boolean linewise, char register, boolean copied) {
        if (register == '_') return;
        String s = t.substring(Math.min(start, end), end) + (linewise ? "\n" : "");
        boolean append = Character.isUpperCase(register);
        char name = Character.toLowerCase(register);
        Register r = new Register(append && registers.containsKey(name) ? registers.get(name).text + s : s, linewise);
        if (register != 0 && register != '"') registers.put(name, r);
        if (copied && register == 0) registers.put('0', r);
        registers.put('"', r);
        // Kopiertes soll auch in anderen Programmen ankommen, Geloeschtes die Zwischenablage nicht verdraengen
        if (copied && register == 0 || register == '+' || register == '*') host.clipboard(r.text);
        // Auch nach dem Loeschen: Was jetzt in der Zwischenablage liegt, ist alt; nur spaeter Kopiertes zaehlt mehr als das Register
        seenClipboard = host.clipboard();
    }

    private Register register(char name) {
        if (name == '+' || name == '*') return clipboardRegister();
        if (name == 0 || name == '"') {
            // Wurde inzwischen woanders kopiert, gilt das
            if (!host.clipboard().isEmpty() && !host.clipboard().equals(seenClipboard)) {
                seenClipboard = host.clipboard();
                registers.put('"', clipboardRegister());
            }
            return registers.get('"');
        }
        return registers.get(Character.toLowerCase(name));
    }

    private Register clipboardRegister() {
        String s = host.clipboard().replace("\r\n", "\n");
        return s.isEmpty() ? null : new Register(s, s.endsWith("\n"));
    }

    private void paste(char name, boolean after, int n, boolean cursorBehind) {
        Register r = register(name);
        if (r == null) return;
        if (r.block()) {
            pasteBlock(r, after);
            return;
        }
        String t = text();
        int p = host.caret();
        noteChange();
        if (r.linewise) {
            String lines = r.text.endsWith("\n") ? r.text : r.text + "\n";
            String all = lines.repeat(n);
            if (after) {
                int end = VimText.lineEnd(t, p);
                host.replace(end, end, "\n" + all.substring(0, all.length() - 1));
                host.move(cursorBehind ? Math.min(text().length(), end + 1 + all.length()) : VimText.firstNonBlank(text(), end + 1));
            } else {
                int start = VimText.lineStart(t, p);
                host.replace(start, start, all);
                host.move(cursorBehind ? start + all.length() : VimText.firstNonBlank(text(), start));
            }
            return;
        }
        String all = r.text.repeat(n);
        int at = after && p < VimText.lineEnd(t, p) ? p + 1 : p;
        host.replace(at, at, all);
        host.move(cursorBehind ? at + all.length() : all.contains("\n") ? at : Math.max(at, at + all.length() - 1));
    }

    // ---------------------------------------------------------------- Einzelne Befehle

    private void simpleCommand(String k, int n, int count, char register, int p) {
        String t = text();
        int lineStart = VimText.lineStart(t, p);
        int lineEnd = VimText.lineEnd(t, p);
        switch (k) {
            case "i", "<Insert>" -> startInsert(p, n);
            case "a" -> startInsert(Math.min(lineEnd, p + 1), n);
            case "I" -> startInsert(Math.min(lineEnd, lineStart + VimText.indent(t, p).length()), n);
            case "A" -> startInsert(lineEnd, n);
            case "o", "O" -> openLine("o".equals(k), n);
            case "x", "<Del>" -> {
                if (p < lineEnd) apply("d", new Range(p, Math.min(lineEnd, p + n), false), register, 1);
            }
            case "X" -> {
                if (p > lineStart) apply("d", new Range(Math.max(lineStart, p - n), p, false), register, 1);
            }
            case "s" -> apply("c", new Range(p, Math.min(lineEnd, p + n), false), register, 1);
            case "S" -> apply("c", new Range(p, lastLine(t, p, n), true), register, 1);
            case "D" -> apply("d", new Range(p, VimText.lineEnd(t, lastLine(t, p, n)), false), register, 1);
            case "C" -> apply("c", new Range(p, VimText.lineEnd(t, lastLine(t, p, n)), false), register, 1);
            case "Y" -> apply("y", new Range(p, lastLine(t, p, n), true), register, 1);
            case "r" -> replaceChar(p, n, lineEnd);
            case "R" -> {
                noteChange();
                mode = Mode.REPLACE;
                beginInsert(1, t.hashCode());
            }
            case "~" -> {
                noteChange();
                int end = Math.min(lineEnd, p + n);
                host.replace(p, end, toggleCase(t.substring(p, end)));
                host.move(end);
            }
            case "J" -> join(p, Math.max(2, n), true);
            case "p", "P" -> paste(register, "p".equals(k), n, false);
            case "u" -> {
                for (int i = 0; i < n; i++) undo(true);
            }
            case "<C-r>" -> {
                for (int i = 0; i < n; i++) undo(false);
            }
            case "." -> {
                for (int i = 0; i < n; i++) repeatChange();
            }
            case "v", "V" -> {
                mode = "v".equals(k) ? Mode.VISUAL : Mode.VISUAL_LINE;
                anchor = p;
                head = p;
                showSelection();
            }
            case "<C-v>", "<C-q>" -> {
                mode = Mode.VISUAL_BLOCK;
                toEol = false;
                anchor = p;
                head = p;
                showSelection();
            }
            case "m" -> {
                String name = next();
                if (!incomplete) marks.put(name.charAt(0), position(p));
            }
            case "q" -> record();
            case "@" -> {
                String name = next();
                if (!incomplete) play("@".equals(name) ? lastMacro : name.charAt(0), n);
            }
            case "&" -> commands.repeatSubstitution(p);
            case "<C-a>", "<C-x>" -> increment(t, p, "<C-a>".equals(k) ? n : -n);
            case "<C-o>", "<C-i>" -> jump("<C-o>".equals(k), p);
            default -> shared(k, n, count);
        }
    }

    private static int lastLine(String t, int p, int n) {
        int line = VimText.line(t, p, n - 1);
        return line < 0 ? t.length() : line;
    }

    /** Was im Normalmodus und mit Auswahl gleich ist und nichts am Text aendert. */
    private void shared(String k, int n, int count) {
        switch (k) {
            case ":" -> openLine(":", visual() ? "'<,'>" : count > 0 ? count == 1 ? "." : ".,.+" + (count - 1) : "");
            case "/", "?" -> openLine(k, "");
            case "<C-d>", "<C-u>", "<C-f>", "<C-b>" -> page(k, n);
            case "<C-e>" -> host.scroll("down");
            case "<C-y>" -> host.scroll("up");
            case "<C-w>" -> window();
            case "z" -> {
                String where = next();
                if ("z".equals(where) || ".".equals(where)) host.scroll("center");
                else if ("t".equals(where) || "<CR>".equals(where)) host.scroll("top");
                else if ("b".equals(where) || "-".equals(where)) host.scroll("bottom");
                else if (List.of("a", "o", "c").contains(where)) host.run("editor.fold");
                else if ("M".equals(where)) host.run("editor.foldAll");
                else if ("R".equals(where)) host.run("editor.unfoldAll");
            }
            case "Z" -> {
                String what = next();
                if ("Z".equals(what) && host.save()) host.close(false);
                else if ("Q".equals(what)) host.close(true);
            }
            case "g" -> go(next(), n);
            case "[", "]" -> {
                if ("d".equals(next())) host.run("]".equals(k) ? "code.next" : "code.previous");
            }
            case "K" -> host.run("code.definition");
            default -> { }
        }
    }

    private void go(String k, int n) {
        switch (k) {
            case "t" -> host.run("tab.next");
            case "T" -> host.run("tab.previous");
            case "d", "D" -> {
                remember(host.caret());
                host.run("code.definition");
            }
            case "r" -> host.run("code.references");
            case "v" -> {
                if (marks.containsKey('<') && marks.containsKey('>')) {
                    mode = Mode.VISUAL;
                    anchor = offset(marks.get('<'));
                    head = offset(marks.get('>'));
                    showSelection();
                }
            }
            case "i" -> {
                if (marks.containsKey('^')) startInsert(offset(marks.get('^')), n);
            }
            case "J" -> join(host.caret(), Math.max(2, n), false);
            case "p", "P" -> paste((char) 0, "p".equals(k), n, true);
            default -> { }
        }
    }

    private void window() {
        switch (next()) {
            case "w", "<C-w>", "h", "l", "j", "k", "p", "<C-h>", "<C-l>" -> host.run("view.focusOther");
            case "v", "s" -> host.run("view.split");
            case "x", "H", "L" -> host.run("view.moveOther");
            case "q", "c" -> host.close(false);
            default -> { }
        }
    }

    private void page(String k, int n) {
        int[] seen = host.visibleLines();
        int lines = Math.max(1, seen[1] - seen[0]);
        boolean half = "<C-d>".equals(k) || "<C-u>".equals(k);
        boolean down = "<C-d>".equals(k) || "<C-f>".equals(k);
        int by = (half ? Math.max(1, lines / 2) : Math.max(1, lines - 1)) * n;
        Move m = vertical(text(), visual() ? head : host.caret(), down ? Math.max(2, by) : -Math.max(2, by), false);
        if (m != NONE) go(m.to);
        host.scroll("center");
    }

    private void replaceChar(int p, int n, int lineEnd) {
        String c = next();
        if (incomplete || p + n > lineEnd || c.length() > 1 && !"<CR>".equals(c)) return;
        noteChange();
        boolean enter = "<CR>".equals(c);
        host.replace(p, p + n, enter ? "\n" : c.repeat(n));
        host.move(enter ? p + 1 : p + n - 1);
    }

    private void join(int p, int lines, boolean space) {
        noteChange();
        String t = text();
        int start = VimText.lineStart(t, p);
        StringBuilder out = new StringBuilder(t.substring(start, VimText.lineEnd(t, p)));
        int end = VimText.lineEnd(t, p);
        int caret = out.length();
        for (int i = 1; i < lines && end < t.length(); i++) {
            int next = end + 1;
            end = VimText.lineEnd(t, next);
            String l = t.substring(next, end);
            if (space) {
                l = l.stripLeading();
                boolean gap = !l.isEmpty() && l.charAt(0) != ')' && !out.isEmpty() && !Character.isWhitespace(out.charAt(out.length() - 1));
                caret = out.length();
                if (gap) out.append(' ');
            } else {
                caret = out.length();
            }
            out.append(l);
        }
        host.replace(start, end, out.toString());
        host.move(start + caret);
    }

    private void increment(String t, int p, int by) {
        int end = VimText.lineEnd(t, p);
        Matcher m = Pattern.compile("-?\\d+").matcher(t).region(VimText.lineStart(t, p), end);
        while (m.find()) {
            if (m.end() <= p || m.group().length() > 15) continue;
            noteChange();
            String s = String.valueOf(Long.parseLong(m.group()) + by);
            host.replace(m.start(), m.end(), s);
            host.move(m.start() + s.length() - 1);
            return;
        }
    }

    private void jump(boolean back, int p) {
        if (back) {
            if (jump == 0) return;
            if (jump == jumps.size()) jumps.add(position(p));
            jump--;
        } else {
            if (jump >= jumps.size() - 1) return;
            jump++;
        }
        host.move(VimText.clamp(text(), offset(jumps.get(jump))));
    }

    // ---------------------------------------------------------------- Auswahl

    private void showSelection() {
        String t = text();
        if (mode == Mode.VISUAL_BLOCK) {
            host.showBlock(blockParts(t));
            host.move(VimText.clamp(t, head));
            return;
        }
        host.showBlock(List.of());
        int from = Math.min(anchor, head);
        int to = Math.max(anchor, head);
        if (mode == Mode.VISUAL_LINE) {
            from = VimText.lineStart(t, from);
            to = VimText.lineEnd(t, to);
        } else {
            to = Math.min(t.length(), to + 1);
        }
        if (head < anchor) host.select(to, from);
        else host.select(from, to);
    }

    private Range selection() {
        String t = text();
        int from = Math.min(anchor, head);
        int to = Math.max(anchor, head);
        return new Range(from, mode == Mode.VISUAL_LINE ? to : Math.min(t.length(), to + 1), mode == Mode.VISUAL_LINE);
    }

    /** Zeilen und Zeichen der letzten Zeile, damit der Punkt gleich viel nimmt. */
    private int[] selectionSize() {
        String t = text();
        Range r = selection();
        int last = VimText.lineStart(t, Math.max(anchor, head));
        int lines = (int) t.substring(r.start(), Math.max(r.start(), last)).chars().filter(c -> c == '\n').count();
        return new int[]{r.linewise() ? 1 : 0, lines, Math.max(anchor, head) - (lines == 0 ? r.start() : last)};
    }

    private void leaveVisual() {
        host.showBlock(List.of());
        toEol = false;
        marks.put('<', position(Math.min(anchor, head)));
        marks.put('>', position(Math.max(anchor, head)));
        mode = Mode.NORMAL;
        host.move(VimText.clamp(text(), head));
        lastCaret = host.caret();
    }

    private void visualCommand() {
        int n = count();
        char register = 0;
        String k = next();
        if ("\"".equals(k)) {
            String r = next();
            if (incomplete) return;
            register = r.charAt(0);
            k = next();
        }
        if (incomplete) return;
        int times = Math.max(1, n);
        if ("i".equals(k) || "a".equals(k)) {
            String which = next();
            if (incomplete) return;
            Range r = VimText.object(text(), head, "a".equals(k), which.charAt(0), times);
            if (r == null) return;
            anchor = r.start();
            head = r.linewise() ? r.end() : Math.max(r.start(), r.end() - 1);
            if (r.linewise()) mode = Mode.VISUAL_LINE;
            showSelection();
            return;
        }
        String op = operator(k);
        if (incomplete) return;
        if (op == null) {
            op = switch (k) {
                case "x", "<Del>", "X", "D" -> "d";
                case "s", "S", "R", "C" -> "c";
                case "Y" -> "y";
                case "u" -> "gu";
                case "U" -> "gU";
                case "~" -> "g~";
                default -> null;
            };
        }
        if (op != null) {
            Range r = selection();
            boolean whole = r.linewise() || List.of("X", "D", "S", "R", "C", "Y").contains(k);
            leaveVisual();
            apply(op, new Range(r.start(), whole && !r.linewise() ? r.end() - 1 : r.end(), whole), register, times);
            return;
        }
        visualOnly(k, times, n, register);
    }

    private void visualOnly(String k, int times, int count, char register) {
        Range r = selection();
        switch (k) {
            case "<C-v>", "<C-q>" -> {
                mode = Mode.VISUAL_BLOCK;
                toEol = false;
                showSelection();
            }
            case "v", "V" -> {
                Mode wanted = "v".equals(k) ? Mode.VISUAL : Mode.VISUAL_LINE;
                if (mode == wanted) {
                    leaveVisual();
                } else {
                    mode = wanted;
                    showSelection();
                }
            }
            case "o", "O" -> {
                int swap = anchor;
                anchor = head;
                head = swap;
                showSelection();
            }
            case "J" -> {
                String t = text();
                int lines = (int) t.substring(r.start(), Math.max(anchor, head)).chars().filter(c -> c == '\n').count() + 1;
                leaveVisual();
                join(r.start(), Math.max(2, lines), true);
            }
            case "p", "P" -> {
                Register put = register(register);
                if (put == null) return;
                leaveVisual();
                replaceSelection(r, put, times, "p".equals(k));
            }
            case "r" -> {
                String c = next();
                if (incomplete || c.length() != 1) return;
                String t = text();
                int start = r.from(t);
                int end = r.to(t);
                leaveVisual();
                noteChange();
                host.replace(start, end, t.substring(start, end).replaceAll("[^\n]", Matcher.quoteReplacement(c)));
                host.move(start);
            }
            case "I", "A" -> {
                int at = "I".equals(k) ? r.start() : Math.min(r.end(), VimText.lineEnd(text(), r.end()));
                leaveVisual();
                startInsert(at, 1);
            }
            default -> {
                Move m = motion(k, times, count > 0, head, false);
                if (incomplete) return;
                if (m != NONE) go("$".equals(k) ? Math.min(text().length(), m.to + 1) : m.to);
                else shared(k, times, count);
            }
        }
    }

    private void replaceSelection(Range r, Register put, int times, boolean keepOld) {
        noteChange();
        String t = text();
        int start = r.from(t);
        int end = r.to(t);
        String s = put.text.repeat(times);
        if (r.linewise() && s.endsWith("\n")) s = s.substring(0, s.length() - 1);
        else if (!r.linewise() && put.linewise) s = "\n" + s;
        if (keepOld) yank(t, start, end, r.linewise(), (char) 0, false);
        host.replace(start, end, s);
        host.move(s.contains("\n") ? start : Math.max(start, start + s.length() - 1));
    }

    // ---------------------------------------------------------------- Blockauswahl (Ctrl+V)

    /** Zeilen top bis bottom (Anfaenge im Text), Spalten left bis right (ausschliesslich). */
    private record Block(List<Integer> lines, int left, int right) {}

    /** Wohin beim Verlassen des Einfuegens getippter Text kopiert wird. @param pad kurze Zeilen mit Leerzeichen auffuellen ("A") */
    private record BlockInsert(int firstLine, int lineCount, int column, boolean pad) {}

    private Block block(String t) {
        int a = VimText.lineStart(t, anchor);
        int h = VimText.lineStart(t, head);
        int top = Math.min(a, h);
        int bottom = Math.max(a, h);
        List<Integer> lines = new ArrayList<>();
        for (int s = top; ; s = VimText.lineEnd(t, s) + 1) {
            lines.add(s);
            if (s >= bottom || VimText.lineEnd(t, s) >= t.length()) break;
        }
        int ca = anchor - a;
        int ch = head - h;
        return new Block(lines, Math.min(ca, ch), Math.max(ca, ch) + 1);
    }

    /** Je Zeile der Bereich {von, bis}; kurze Zeilen bekommen ein leeres Stueck an ihrem Ende. */
    private List<int[]> blockParts(String t) {
        Block b = block(t);
        List<int[]> parts = new ArrayList<>();
        for (int s : b.lines()) {
            int end = VimText.lineEnd(t, s);
            int from = Math.min(s + b.left(), end);
            int to = toEol ? end : Math.min(s + b.right(), end);
            parts.add(new int[]{from, Math.max(from, to)});
        }
        return parts;
    }

    /** Ersetzt jedes Stueck des Blocks in einem Schritt, damit "u" alles auf einmal zuruecknimmt. */
    private void replaceParts(String t, List<int[]> parts, java.util.function.UnaryOperator<String> change) {
        int start = parts.get(0)[0];
        int end = parts.get(parts.size() - 1)[1];
        StringBuilder out = new StringBuilder();
        int at = start;
        for (int[] p : parts) {
            out.append(t, at, p[0]).append(change.apply(t.substring(p[0], p[1])));
            at = p[1];
        }
        out.append(t, at, end);
        noteChange();
        host.replace(start, end, out.toString());
    }

    private void blockYank(String t, List<int[]> parts, char register) {
        if (register == '_') return;
        List<String> pieces = new ArrayList<>();
        for (int[] p : parts) pieces.add(t.substring(p[0], p[1]));
        Register r = new Register(String.join("\n", pieces), false, true);
        char name = Character.toLowerCase(register);
        if (register != 0 && register != '"') registers.put(name, r);
        if (register == 0) registers.put('0', r);
        registers.put('"', r);
        if (register == 0 || register == '+' || register == '*') host.clipboard(r.text());
        seenClipboard = host.clipboard();
    }

    private void blockCommand() {
        count();
        char register = 0;
        String k = next();
        if ("\"".equals(k)) {
            String r = next();
            if (incomplete) return;
            register = r.charAt(0);
            k = next();
        }
        if (incomplete) return;
        String t = text();
        List<int[]> parts = blockParts(t);
        Block b = block(t);
        int topLeft = parts.get(0)[0];
        switch (k) {
            case "<C-v>", "<C-q>" -> leaveVisual();
            case "v", "V" -> {
                mode = "v".equals(k) ? Mode.VISUAL : Mode.VISUAL_LINE;
                toEol = false;
                showSelection();
            }
            case "o" -> {
                int swap = anchor;
                anchor = head;
                head = swap;
                showSelection();
            }
            case "O" -> {
                // Spalten tauschen: die andere Ecke derselben Zeile
                int a = VimText.lineStart(t, anchor);
                int h = VimText.lineStart(t, head);
                int ca = anchor - a;
                anchor = Math.min(VimText.lineEnd(t, a), a + head - h);
                head = Math.min(VimText.lineEnd(t, h), h + ca);
                showSelection();
            }
            case "$" -> {
                toEol = true;
                head = Math.max(VimText.lineStart(t, head), VimText.lineEnd(t, head) - 1);
                showSelection();
            }
            case "y", "Y" -> {
                blockYank(t, parts, register);
                leaveVisual();
                host.move(topLeft);
            }
            case "d", "x", "<Del>", "X", "D" -> {
                if ("D".equals(k) || "X".equals(k)) toEol = true;
                List<int[]> cut = blockParts(t);
                blockYank(t, cut, register);
                leaveVisual();
                replaceParts(t, cut, s -> "");
                host.move(VimText.clamp(text(), topLeft));
            }
            case "c", "s", "C" -> {
                if ("C".equals(k)) toEol = true;
                List<int[]> cut = blockParts(t);
                blockYank(t, cut, register);
                leaveVisual();
                replaceParts(t, cut, s -> "");
                blockInsert = new BlockInsert(b.lines().get(0), b.lines().size(), b.left(), false);
                startInsert(Math.min(topLeft, text().length()), 1);
            }
            case "I", "A" -> {
                boolean append = "A".equals(k);
                int column = append ? (toEol ? -1 : b.right()) : b.left();
                leaveVisual();
                int first = b.lines().get(0);
                int lineEnd = VimText.lineEnd(text(), first);
                int at = column < 0 ? lineEnd : first + column;
                if (at > lineEnd) {
                    // Die erste Zeile ist zu kurz: wie Vim mit Leerzeichen auffuellen
                    noteChange();
                    host.replace(lineEnd, lineEnd, " ".repeat(at - lineEnd));
                }
                blockInsert = new BlockInsert(first, b.lines().size(), column, append);
                startInsert(at, 1);
            }
            case "r" -> {
                String c = next();
                if (incomplete || c.length() != 1) return;
                leaveVisual();
                replaceParts(t, parts, s -> c.repeat(s.length()));
                host.move(topLeft);
            }
            case "~", "u", "U" -> {
                leaveVisual();
                String how = k;
                replaceParts(t, parts, s -> "~".equals(how) ? toggleCase(s) : "u".equals(how) ? s.toLowerCase(java.util.Locale.ROOT) : s.toUpperCase(java.util.Locale.ROOT));
                host.move(topLeft);
            }
            default -> {
                Move m = motion(k, 1, false, head, false);
                if (incomplete) return;
                if (m != NONE) {
                    toEol = false;
                    go(m.to);
                } else {
                    shared(k, 1, 0);
                }
            }
        }
    }

    /** Nach "I", "A" oder "c": Was in der ersten Zeile getippt wurde, kommt in alle anderen Zeilen des Blocks. */
    private void spreadBlockInsert(BlockInsert b, String typed) {
        if (typed.isEmpty() || typed.contains("\n") || b.lineCount() < 2) return;
        String t = text();
        int first = VimText.lineEnd(t, b.firstLine()) + 1;
        if (first > t.length()) return;
        int last = first;
        for (int i = 2; i < b.lineCount() && VimText.lineEnd(t, last) < t.length(); i++) last = VimText.lineEnd(t, last) + 1;
        int end = VimText.lineEnd(t, last);
        StringBuilder out = new StringBuilder();
        for (int s = first; ; s = VimText.lineEnd(t, s) + 1) {
            String line = t.substring(s, VimText.lineEnd(t, s));
            int column = b.column() < 0 ? line.length() : b.column();
            if (line.length() < column) {
                if (b.pad()) line = line + " ".repeat(column - line.length());
                else column = -1; // "I" laesst zu kurze Zeilen aus
            }
            out.append(column < 0 ? line : line.substring(0, column) + typed + line.substring(column));
            if (s >= last) break;
            out.append('\n');
        }
        int keep = host.caret();
        host.replace(first, end, out.toString());
        host.move(keep);
    }

    /** Ein Block aus dem Register: Zeile fuer Zeile an derselben Spalte, fehlende Zeilen kommen dazu. */
    private void pasteBlock(Register r, boolean after) {
        String t = text();
        int p = host.caret();
        int start = VimText.lineStart(t, p);
        int column = p - start + (after && VimText.lineEnd(t, p) > p ? 1 : 0);
        String[] pieces = r.text().split("\n", -1);
        int width = 0;
        for (String piece : pieces) width = Math.max(width, piece.length());
        int s = start;
        int end = start;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pieces.length; i++) {
            boolean exists = s <= t.length() && (i == 0 || s > end);
            String line = exists ? t.substring(s, VimText.lineEnd(t, s)) : "";
            if (line.length() < column) line = line + " ".repeat(column - line.length());
            String piece = pieces[i];
            // Kuerzere Stuecke bekommen Leerzeichen, solange rechts davon noch Text steht
            if (line.length() > column && piece.length() < width) piece = piece + " ".repeat(width - piece.length());
            out.append(i == 0 ? "" : "\n").append(line, 0, column).append(piece).append(line.substring(column));
            if (exists) end = VimText.lineEnd(t, s);
            s = exists && VimText.lineEnd(t, s) < t.length() ? VimText.lineEnd(t, s) + 1 : t.length() + 1;
        }
        noteChange();
        host.replace(start, Math.min(end, t.length()), out.toString());
        host.move(start + column);
    }

    // ---------------------------------------------------------------- Einfuegen, Punkt, Rueckgaengig

    private void startInsert(int at, int n) {
        noteChange();
        host.move(at);
        insert(n, false);
    }

    private void openLine(boolean below, int n) {
        noteChange();
        String t = text();
        int p = host.caret();
        int mark = t.hashCode();
        if (below) {
            host.move(VimText.lineEnd(t, p));
            host.type("<CR>");
        } else {
            int start = VimText.lineStart(t, p);
            String indent = VimText.indent(t, p);
            host.replace(start, start, indent + "\n");
            host.move(start + indent.length());
        }
        undoMark = mark;
        insert(n, true);
    }

    /** @param marked undoMark steht schon auf dem Stand vor dem Befehl */
    private void insert(int n, boolean marked) {
        mode = Mode.INSERT;
        beginInsert(n, marked ? undoMark : text().hashCode());
        if (repeating) {
            String typed = changeText == null ? "" : changeText;
            int at = host.caret();
            host.replace(at, at, typed);
            host.move(at + typed.length());
            finishInsert();
        }
    }

    private void beginInsert(int n, int mark) {
        insertBefore = text();
        insertAt = host.caret();
        insertCount = n;
        undoMark = mark;
    }

    private void insertKey(String k) {
        if ("<Esc>".equals(k) || "<C-[>".equals(k)) {
            BlockInsert b = blockInsert;
            blockInsert = null;
            String typed = b == null ? "" : inserted(insertBefore, text(), insertAt);
            finishInsert();
            if (b != null) spreadBlockInsert(b, typed);
        } else if (mode == Mode.REPLACE && k.length() == 1) {
            int p = host.caret();
            host.replace(p, Math.min(VimText.lineEnd(text(), p), p + 1), k);
            host.move(p + 1);
        } else if ("<C-w>".equals(k)) {
            int p = host.caret();
            int from = Math.max(VimText.lineStart(text(), p), VimText.wordBack(text(), p, false));
            if (p > 0 && from == p) from = p - 1;
            host.replace(from, p, "");
            host.move(from);
        } else if (playing || mode == Mode.REPLACE) {
            host.type(k); // aus einem Makro; sonst hat der Editor es schon getippt
        }
    }

    private void finishInsert() {
        String t = text();
        int p = host.caret();
        String typed = inserted(insertBefore, t, insertAt);
        if (!repeating) {
            changeText = typed;
            change = running;
            changeVisual = runningVisual;
        }
        if (insertCount > 1 && !typed.isEmpty() && mode == Mode.INSERT) {
            boolean lines = change.contains("o") || change.contains("O");
            String more = (lines ? "\n" + VimText.indent(t, p) + typed : typed).repeat(insertCount - 1);
            host.replace(p, p, more);
            p += more.length();
        } else if (typed.isEmpty() && t.substring(VimText.lineStart(t, p), VimText.lineEnd(t, p)).isBlank()
                && (running.contains("o") || running.contains("O"))) {
            int start = VimText.lineStart(t, p);
            host.replace(start, VimText.lineEnd(t, p), ""); // leere Zeile ohne uebrige Einrueckung
            p = start;
        }
        mode = Mode.NORMAL;
        marks.put('^', position(p));
        host.move(p > VimText.lineStart(text(), p) ? p - 1 : p);
        lastCaret = host.caret();
        group(undoMark, text().hashCode());
    }

    private void group(int from, int to) {
        if (from == to) return;
        undoTo.put(to, from);
        redoTo.put(from, to);
    }

    /** Was zwischen beiden Staenden dazukam. */
    static String inserted(String before, String after, int at) {
        int max = Math.min(before.length(), after.length());
        int head = 0;
        while (head < Math.min(at, max) && before.charAt(head) == after.charAt(head)) head++;
        int tail = 0;
        while (tail < max - head && before.charAt(before.length() - 1 - tail) == after.charAt(after.length() - 1 - tail)) tail++;
        return after.substring(head, after.length() - tail);
    }

    private void undo(boolean back) {
        String old = text();
        Integer goal = (back ? undoTo : redoTo).get(text().hashCode());
        int guard = 0;
        do {
            if (!(back ? host.undo() : host.redo())) {
                if (guard == 0) message = back ? "Nothing to undo" : "Nothing to redo";
                break;
            }
        } while (goal != null && text().hashCode() != goal && ++guard < MAX_STEPS);
        int changed = java.util.Arrays.mismatch(old.toCharArray(), text().toCharArray());
        if (changed >= 0) host.move(changed);
    }

    /** Merkt sich den laufenden Befehl fuer den Punkt. */
    private void noteChange() {
        if (repeating) return;
        change = running;
        changeText = null;
        changeVisual = runningVisual;
    }

    private void repeatChange() {
        if (change.isEmpty() || repeating) return;
        List<String> keys = change;
        int[] size = changeVisual;
        int mark = text().hashCode();
        repeating = true;
        List<String> outer = new ArrayList<>(pending);
        int outerRead = read;
        try {
            pending.clear();
            if (size != null) {
                String t = text();
                anchor = host.caret();
                int line = Math.max(VimText.lineStart(t, anchor), VimText.line(t, anchor, size[1]));
                head = size[1] == 0 ? anchor + size[2] : line + size[2];
                head = Math.min(head, VimText.lineEnd(t, line));
                mode = size[0] == 1 ? Mode.VISUAL_LINE : Mode.VISUAL;
                showSelection();
            }
            pending.addAll(keys);
            read = 0;
            incomplete = false;
            if (visual()) visualCommand();
            else normalCommand();
        } finally {
            repeating = false;
            pending.clear();
            pending.addAll(outer);
            read = outerRead;
            incomplete = false;
        }
        if (mode != Mode.NORMAL) mode = Mode.NORMAL;
        host.move(VimText.clamp(text(), host.caret()));
        group(mark, text().hashCode());
    }

    private void record() {
        if (recording != 0) {
            recorded.remove(recorded.size() - 1); // das q zum Beenden
            macros.put(recording, List.copyOf(recorded));
            recording = 0;
            return;
        }
        String name = next();
        if (incomplete) return;
        recording = name.charAt(0);
        recorded.clear();
    }

    private void play(char name, int n) {
        List<String> keys = macros.get(name);
        if (keys == null) {
            message = "Nothing recorded in @" + name;
            return;
        }
        lastMacro = name;
        // Nicht verschachtelt aufrufen: Ein Makro darf sich selbst wiederholen, bis eine Bewegung ins Leere geht
        for (int i = 0; i < n && feed.size() < MAX_STEPS; i++) {
            for (int j = keys.size() - 1; j >= 0; j--) feed.addFirst(keys.get(j));
        }
    }

    // ---------------------------------------------------------------- Eingabezeile

    private void openLine(String kind, String initial) {
        onFound = null;
        before = mode;
        if (visual()) {
            marks.put('<', position(Math.min(anchor, head)));
            marks.put('>', position(Math.max(anchor, head)));
        }
        mode = Mode.COMMAND;
        prompt = kind;
        line = new StringBuilder(initial);
        historyAt = history.size();
    }

    private void commandKey(String k) {
        switch (k) {
            case "<Esc>", "<C-[>" -> mode = before;
            case "<BS>" -> {
                if (line.isEmpty()) mode = before;
                else line.deleteCharAt(line.length() - 1);
            }
            case "<C-u>" -> line.setLength(0);
            case "<Up>", "<Down>" -> {
                List<String> same = history.stream().filter(h -> h.startsWith(prompt)).toList();
                historyAt = Math.max(0, Math.min(same.size(), Math.min(historyAt, same.size()) + ("<Up>".equals(k) ? -1 : 1)));
                line = new StringBuilder(historyAt < same.size() ? same.get(historyAt).substring(1) : "");
            }
            case "<CR>" -> {
                String entered = line.toString();
                mode = before;
                history.remove(prompt + entered);
                if (!entered.isBlank()) history.add(prompt + entered);
                if (":".equals(prompt)) execute(entered);
                else searchFor(entered);
            }
            default -> {
                if (k.length() == 1) line.append(k);
            }
        }
    }

    private void searchFor(String pattern) {
        searchForward = "/".equals(prompt);
        if (!pattern.isEmpty()) search = VimText.regex(pattern);
        if (search == null) return;
        Move m = searchMove(visual() ? head : host.caret(), searchForward, 1);
        IntConsumer found = onFound;
        onFound = null;
        if (m == NONE) failed = true;
        else if (found == null) go(m.to);
        else found.accept(m.to);
    }

    private void execute(String command) {
        if (visual()) leaveVisual();
        int mark = text().hashCode();
        message = commands.run(command, host.caret(), name -> marks.containsKey(name) ? offset(marks.get(name)) : -1, search);
        if (mode == Mode.NORMAL) host.move(VimText.clamp(text(), host.caret()));
        group(mark, text().hashCode());
    }
}
