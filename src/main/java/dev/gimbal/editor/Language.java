package dev.gimbal.editor;

import dev.gimbal.core.Texts;
import java.util.Locale;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Eine Sprache fuer den Editor, definiert in {@code languages.json} oder {@code ~/.gimbal/languages/*.json}.
 *
 * @param extensions  Endungen ohne Punkt
 * @param files       exakte Dateinamen, z. B. "Dockerfile"
 * @param lineComment z. B. "//"; null = keine Zeilenkommentare
 * @param blockComment Anfang und Ende, z. B. "<!--" und "-->", fuer Sprachen ohne Zeilenkommentare
 * @param run         Befehl fuer "Datei ausfuehren", {@code {file}} steht fuer den Pfad
 * @param rules       werden der Reihe nach probiert, die erste passende gewinnt
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Language(String id, String name, List<String> extensions, List<String> files,
                       String lineComment, List<String> blockComment, String run, List<Rule> rules) {

    /**
     * Genau eines von {@code use}, {@code words} oder {@code regex} ist gesetzt.
     *
     * @param style comment, string, keyword, type, number, function, annotation, tag, attribute, constant, heading
     * @param use   Name eines gemeinsamen Musters aus {@link SharedPatterns}
     * @param words mit Leerzeichen getrennte Woerter
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Rule(String style, String use, String words, String regex, boolean ignoreCase) {
        String toRegex() {
            String r;
            if (use != null) r = SharedPatterns.get(use);
            else if (words != null) r = "\\b(?:" + String.join("|", words.trim().split("\\s+")) + ")\\b";
            else r = regex;
            return ignoreCase ? "(?i:" + r + ")" : r;
        }
    }

    public static final Language PLAIN =
            new Language("text", "Text", List.of("txt", "log"), List.of(), null, null, null, List.of());

    public Language {
        extensions = extensions == null ? List.of() : extensions;
        files = files == null ? List.of() : files;
        blockComment = blockComment == null || blockComment.size() != 2 ? List.of() : blockComment;
        rules = rules == null ? List.of() : rules;
    }

    boolean matches(Path file) {
        String n = Texts.name(file);
        if (files.stream().anyMatch(n::equalsIgnoreCase)) return true;
        int dot = n.lastIndexOf('.');
        return dot >= 0 && extensions.contains(n.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** Ein Gesamtmuster mit einer benannten Gruppe je Regel: r0, r1 ... */
    Pattern compile() {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) parts.add("(?<r" + i + ">" + rules.get(i).toRegex() + ")");
        return Pattern.compile(String.join("|", parts), Pattern.MULTILINE);
    }

    List<String> keywords() {
        List<String> all = new ArrayList<>();
        for (Rule r : rules) if (r.words != null) all.addAll(List.of(r.words.trim().split("\\s+")));
        return all;
    }
}
