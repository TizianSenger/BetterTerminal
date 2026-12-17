package dev.gimbal.editor;

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Die Befehle nach dem Doppelpunkt, etwa {@code :w}, {@code :%s/alt/neu/g} oder {@code :12}. */
final class VimCommands {
    private static final String ADDRESS = "(?:\\d+|\\.|\\$|'[a-z<>'])?(?:[+-]\\d+)*";
    private static final Pattern COMMAND = Pattern.compile("^:*\\s*(%|" + ADDRESS + "(?:," + ADDRESS + ")?)\\s*(.*)$");
    private static final Pattern OFFSET = Pattern.compile("[+-]\\d+");

    private final Vim.Host host;
    private Pattern lastPattern;
    private String lastReplacement;
    private Function<Character, Integer> marks = name -> -1;

    VimCommands(Vim.Host host) {
        this.host = host;
    }

    /** @return Hinweis fuer die Zeile unter dem Editor, leer = keiner */
    String run(String command, int caret, Function<Character, Integer> markPositions, Pattern search) {
        marks = markPositions;
        Matcher m = COMMAND.matcher(command);
        if (!m.matches()) return "Not understood: " + command;
        String range = m.group(1);
        String rest = m.group(2).strip();
        String t = host.text();
        int first = VimText.lineStart(t, caret);
        int last = first;
        if ("%".equals(range)) {
            first = 0;
            last = t.length();
        } else if (!range.isEmpty()) {
            int comma = range.indexOf(',');
            first = address(t, comma < 0 ? range : range.substring(0, comma), caret);
            last = comma < 0 ? first : address(t, range.substring(comma + 1), caret);
            if (first < 0 || last < 0) return "Mark is not set";
        }
        int start = VimText.lineStart(t, Math.min(first, last));
        int end = VimText.lineEnd(t, Math.max(first, last));
        if (rest.isEmpty()) {
            if (!range.isEmpty()) host.move(VimText.firstNonBlank(t, last));
            return "";
        }
        return named(rest, start, end, search);
    }

    private int address(String t, String a, int caret) {
        int p = VimText.lineStart(t, caret);
        Matcher offset = OFFSET.matcher(a);
        int at = offset.find() ? offset.start() : a.length();
        String base = a.substring(0, at);
        if ("$".equals(base)) p = t.length();
        else if (base.startsWith("'")) p = marks.apply(base.charAt(1));
        else if (!base.isEmpty() && !".".equals(base)) p = VimText.lineNumber(t, number(base));
        if (p < 0) return -1;
        offset.reset();
        while (offset.find()) {
            int by = offset.group().charAt(0) == '-' ? -number(offset.group().substring(1)) : number(offset.group().substring(1));
            int moved = VimText.line(t, p, by);
            p = moved >= 0 ? moved : by > 0 ? t.length() : 0;
        }
        return p;
    }

    private static int number(String digits) {
        return digits.length() > 8 ? 99_999_999 : Integer.parseInt(digits);
    }

    private String named(String command, int start, int end, Pattern search) {
        if (command.matches("s[^\\w\\s\"|].*")) return substitute(command.substring(1), start, end, search);
        int split = 0;
        while (split < command.length() && Character.isLetter(command.charAt(split))) split++;
        if (split == 0) split = 1;
        String name = command.substring(0, split);
        boolean force = command.startsWith("!", split);
        String argument = command.substring(Math.min(command.length(), split + (force ? 1 : 0))).strip();
        switch (name) {
            case "w", "write", "up", "update" -> {
                if (!argument.isEmpty()) return "Saving under another name is not supported";
                return host.save() ? "Saved" : "Not saved";
            }
            case "q", "quit", "bd", "close", "clo" -> host.close(force);
            case "wq", "x", "xit" -> {
                if (host.save()) host.close(false);
            }
            case "wa", "wall" -> host.run("file.saveAll");
            case "e", "edit", "tabe", "tabedit", "tabnew" -> {
                if (argument.isEmpty()) host.run("file.find");
                else host.open(argument);
            }
            case "bn", "bnext", "tabn", "tabnext" -> host.run("tab.next");
            case "bp", "bprevious", "bN", "tabp", "tabprevious" -> host.run("tab.previous");
            case "sp", "split", "vs", "vsp", "vsplit" -> host.run("view.split");
            case "on", "only" -> host.run("view.split");
            case "term", "terminal" -> host.run("tab.new");
            case "noh", "nohlsearch" -> { }
            case "d", "delete" -> {
                String t = host.text();
                host.replace(end < t.length() ? start : Math.max(0, start - 1), Math.min(t.length(), end + 1), "");
                host.move(Math.min(start, host.text().length()));
            }
            case "y", "yank" -> host.clipboard(host.text().substring(start, end) + "\n");
            case "u", "undo" -> host.undo();
            case "red", "redo" -> host.redo();
            default -> {
                return "Not supported: " + name;
            }
        }
        return "";
    }

    void repeatSubstitution(int caret) {
        if (lastPattern == null) return;
        String t = host.text();
        substitute(lastPattern, lastReplacement, false, VimText.lineStart(t, caret), VimText.lineEnd(t, caret));
    }

    private String substitute(String command, int start, int end, Pattern search) {
        char delimiter = command.charAt(0);
        String[] parts = {"", "", ""};
        int part = 0;
        for (int i = 1; i < command.length(); i++) {
            char c = command.charAt(i);
            if (c == '\\' && i + 1 < command.length()) {
                char n = command.charAt(++i);
                parts[part] += n == delimiter ? String.valueOf(n) : "\\" + n;
            } else if (c == delimiter && part < 2) {
                part++;
            } else {
                parts[part] += c;
            }
        }
        if (parts[2].contains("c")) return "Asking for every match (c) is not supported. Use Replace in project for a preview.";
        Pattern p = parts[0].isEmpty() ? search : VimText.regex(parts[0] + (parts[2].contains("i") ? "\\c" : parts[2].contains("I") ? "\\C" : ""));
        if (p == null) return "Nothing searched yet";
        lastPattern = p;
        lastReplacement = parts[1];
        return substitute(p, parts[1], parts[2].contains("g"), start, end);
    }

    private String substitute(Pattern p, String replacement, boolean all, int start, int end) {
        String[] lines = host.text().substring(start, end).split("\n", -1);
        int matches = 0;
        int changed = 0;
        int lastEnd = start;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            Matcher m = p.matcher(lines[i]);
            int from = 0;
            int found = 0;
            while ((all || found == 0) && m.find()) {
                out.append(lines[i], from, m.start());
                expand(replacement, m, out);
                from = m.end();
                found++;
            }
            if (found > 0) changed++;
            matches += found;
            out.append(lines[i].substring(from));
            if (found > 0) lastEnd = start + out.length();
        }
        if (matches == 0) return "Not found: " + p.pattern();
        host.replace(start, end, out.toString());
        host.move(VimText.firstNonBlank(host.text(), lastEnd));
        return matches == 1 ? "1 replaced" : matches + " replaced on " + changed + (changed == 1 ? " line" : " lines");
    }

    /** {@code &} ist der ganze Treffer, {@code \1} die erste Gruppe, {@code \r} ein Umbruch. */
    private static void expand(String replacement, Matcher m, StringBuilder out) {
        for (int i = 0; i < replacement.length(); i++) {
            char c = replacement.charAt(i);
            if (c == '&') {
                out.append(m.group());
            } else if (c == '\\' && i + 1 < replacement.length()) {
                char n = replacement.charAt(++i);
                if (n >= '0' && n <= '9') {
                    int group = n - '0';
                    if (group <= m.groupCount() && m.group(group) != null) out.append(m.group(group));
                } else {
                    out.append(n == 'n' || n == 'r' ? '\n' : n == 't' ? '\t' : n);
                }
            } else {
                out.append(c);
            }
        }
    }
}
