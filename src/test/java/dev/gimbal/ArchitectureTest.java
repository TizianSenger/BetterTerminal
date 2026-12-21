package dev.gimbal;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Haelt die Grundschichten frei von Abhaengigkeiten nach oben. */
class ArchitectureTest {
    private static final Path SOURCES = Path.of("src/main/java/dev/gimbal");
    private static final Pattern IMPORT = Pattern.compile("^import (?:static )?dev\\.gimbal\\.([a-z]+)\\.", Pattern.MULTILINE);
    /** Auch voll ausgeschriebene Namen im Code zaehlen, nicht nur Imports. */
    private static final Pattern INLINE = Pattern.compile("(?<![\\w.])dev\\.gimbal\\.([a-z]+)\\.[A-Z]");

    /** Paket -> was es hoechstens benutzen darf. */
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "core", Set.of(),
            "ai", Set.of("core"),
            "raw", Set.of(),
            "theme", Set.of("core"),
            "lsp", Set.of("core", "git", "terminal"),
            "viewer", Set.of("core", "ext", "files", "media", "raw", "ui"),
            "media", Set.of("ai", "core", "ext", "files", "raw", "terminal", "theme", "ui"),
            "search", Set.of("core", "ext", "files", "ui"),
            "run", Set.of("core", "ext", "terminal", "ui"),
            "weather", Set.of("core", "ext", "theme", "ui"));

    @Test
    void lowerLayersDoNotKnowHigherOnes() throws IOException {
        List<String> violations = new ArrayList<>();
        for (var rule : ALLOWED.entrySet()) {
            try (Stream<Path> files = Files.list(SOURCES.resolve(rule.getKey()))) {
                for (Path f : files.toList()) {
                    String code = Files.readString(f);
                    for (Pattern p : List.of(IMPORT, INLINE)) {
                        Matcher m = p.matcher(code);
                        while (m.find()) {
                            String target = m.group(1);
                            if (!target.equals(rule.getKey()) && !rule.getValue().contains(target)) {
                                violations.add(rule.getKey() + "/" + f.getFileName() + " benutzt " + target);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), violations);
    }
}
