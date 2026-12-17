package dev.gimbal.search;

import dev.gimbal.core.TextChange;
import dev.gimbal.core.TextFile;
import dev.gimbal.search.ProjectSearch.FileHits;
import dev.gimbal.search.ProjectSearch.Hit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Ersetzt Treffer der Projektsuche. Ersetzt wird genau, was die Liste zeigt: Hat sich eine Datei seit der Suche
 * geaendert, bleibt sie unberuehrt.
 */
final class ProjectReplace {
    private ProjectReplace() {}

    /** Bytes einer Datei vor und nach dem Ersetzen, zum Rueckgaengigmachen. */
    record Written(Path file, byte[] before, byte[] after) {
        /** False, wenn seitdem jemand anders die Datei geaendert hat. */
        boolean undo() throws IOException {
            if (!Files.isRegularFile(file) || !Arrays.equals(Files.readAllBytes(file), after)) return false;
            Files.write(file, before);
            return true;
        }
    }

    /**
     * @param template Ersatztext; bei regulaeren Ausdruecken stehen {@code $1}, {@code ${name}} und {@code $0} fuer
     *                 Gruppen und {@code \n}, {@code \t} fuer Umbruch und Tab
     * @param groups   Namen der Gruppen, null = woertlich ersetzen
     */
    record Replacement(String template, Map<String, Integer> groups) {
        String of(Hit hit) {
            return groups == null ? template : expand(template, hit.groups(), groups);
        }

        List<TextChange> changes(List<Hit> hits) {
            return hits.stream().map(h -> new TextChange(h.start(), h.start() + h.groups().get(0).length(), of(h))).toList();
        }
    }

    /** Wie beim Ersetzen in VS Code: Eine Gruppe, die es nicht gibt, bleibt als Text stehen. */
    static String expand(String template, List<String> groups, Map<String, Integer> names) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            char next = i + 1 < template.length() ? template.charAt(i + 1) : 0;
            if (c == '\\' && "nt\\$".indexOf(next) >= 0 && next != 0) {
                out.append(next == 'n' ? '\n' : next == 't' ? '\t' : next);
                i++;
            } else if (c == '$' && next == '$') {
                out.append('$');
                i++;
            } else if (c == '$' && next >= '0' && next <= '9' && next - '0' < groups.size()) {
                int group = next - '0';
                i++;
                // $12 ist Gruppe 12, wenn es so viele gibt, sonst Gruppe 1 und eine 2
                while (i + 1 < template.length() && Character.digit(template.charAt(i + 1), 10) >= 0
                        && group * 10 + Character.digit(template.charAt(i + 1), 10) < groups.size()) {
                    group = group * 10 + Character.digit(template.charAt(++i), 10);
                }
                out.append(groups.get(group));
            } else if (c == '$' && next == '{' && template.indexOf('}', i) > 0
                    && names.containsKey(template.substring(i + 2, template.indexOf('}', i)))) {
                int close = template.indexOf('}', i);
                out.append(groups.get(names.get(template.substring(i + 2, close))));
                i = close;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Null, wenn sich die Datei seit der Suche geaendert hat. Alles ausser den Treffern bleibt Byte fuer Byte gleich. */
    static Written write(FileHits found, Replacement by) throws IOException {
        byte[] before = Files.readAllBytes(found.file());
        if (TextFile.decode(before).text().hashCode() != found.textHash()) return null;
        byte[] after = TextFile.edit(before, by.changes(found.hits()));
        Files.write(found.file(), after);
        return new Written(found.file(), before, after);
    }
}
