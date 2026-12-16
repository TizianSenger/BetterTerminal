package dev.gimbal.editor;

import java.util.Map;

/**
 * Muster, die viele Sprachen teilen. Possessive Quantoren (*+) und die Form {@code normal*(sonder normal*)*}
 * halten die Regex-Engine auch bei sehr langen Zeichenketten flach.
 */
final class SharedPatterns {
    private static final Map<String, String> ALL = Map.ofEntries(
            Map.entry("slash-comment", "//[^\\n]*+|/\\*[\\s\\S]*?(?:\\*/|\\z)"),
            Map.entry("hash-comment", "(?<![\\w$&\"'])#[^\\n]*+"),
            Map.entry("xml-comment", "<!--[\\s\\S]*?(?:-->|\\z)"),
            Map.entry("double-string", "\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"?"),
            Map.entry("single-string", "'[^'\\\\\\n]*+(?:\\\\.[^'\\\\\\n]*+)*+'?"),
            Map.entry("template-string", "`[^`\\\\]*+(?:\\\\[\\s\\S][^`\\\\]*+)*+`?"),
            Map.entry("text-block", "\"\"\"[\\s\\S]*?(?:\"\"\"|\\z)"),
            Map.entry("number", "\\b(?:0[xX][0-9a-fA-F_]++|0[bB][01_]++|\\d[\\d_]*+(?:\\.\\d[\\d_]*+)?(?:[eE][+-]?\\d++)?)[a-zA-Z]{0,3}\\b"),
            Map.entry("function", "\\b[a-zA-Z_$][\\w$]*+(?=\\s*+\\()"),
            Map.entry("type", "\\b[A-Z][a-zA-Z0-9_$]*+\\b"),
            Map.entry("annotation", "@[a-zA-Z_][\\w.]*+"));

    private SharedPatterns() {}

    static String get(String name) {
        String p = ALL.get(name);
        if (p == null) throw new IllegalArgumentException("Unbekanntes Muster: " + name);
        return p;
    }
}
