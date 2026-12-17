package dev.gimbal.terminal;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import java.util.Locale;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Findet in der Ausgabe von Compilern und Programmen Stellen wie {@code App.java:55} und ordnet sie Dateien zu.
 * Neue Schreibweise = neues Muster in {@link #FORMATS}, dazu ein Beispiel im Test.
 */
public final class OutputLocations {
    /** @param message die Zeile, in der die Stelle stand, ohne Einrueckung */
    public record Location(Path file, int line, String message) {}

    /** Stelle, bevor klar ist, ob es die Datei gibt. */
    record Mention(String file, int line, String message) {}

    private static final String PATH = "((?:[A-Za-z]:)?[^\\s:*?\"<>|()\\[\\],;']+\\.[A-Za-z]\\w{0,9})";
    private static final String PATH_WITH_SPACES = "((?:[A-Za-z]:)?[^:*?\"<>|\\t]+\\.[A-Za-z]\\w{0,9})";

    /** Gruppe 1 = Datei, Gruppe 2 = Zeile. Das erste passende Muster je Zeile gewinnt. */
    private static final List<Pattern> FORMATS = List.of(
            Pattern.compile("\\bat (?:[\\w.]+/)?((?:[\\w$]+\\.)+)[\\w$<>]+\\(([\\w$]+\\.(?:java|kt|groovy|scala)):(\\d+)\\)"), // Java: Gruppen siehe mention()
            Pattern.compile("File \"([^\"]+)\", line (\\d+)"),                                          // Python
            Pattern.compile("\\[(?:ERROR|WARNING)\\] /?" + PATH_WITH_SPACES + ":\\[(\\d+),\\d+\\]"),     // Maven
            Pattern.compile("\\bin " + PATH_WITH_SPACES + ":(?:line|Zeile) (\\d+)"),                     // .NET zur Laufzeit
            Pattern.compile("(?:^|\\s)(?:At|In) " + PATH_WITH_SPACES + ":(\\d+) (?:char|Zeichen):\\d+"), // PowerShell
            Pattern.compile("\\(?(?:file:///)" + PATH + ":(\\d+)(?::\\d+)?"),                            // Node mit ES-Modulen
            Pattern.compile("^" + PATH_WITH_SPACES + ":(\\d+)(?::\\d+)?: "),                             // javac, gcc, clang, go
            Pattern.compile("^" + PATH_WITH_SPACES + ": (?:line|Zeile) (\\d+):"),                        // Bash
            Pattern.compile("^\\s*" + PATH_WITH_SPACES + "\\((\\d+)(?:,\\d+)*\\): "),                    // tsc, C#
            Pattern.compile("\\(" + PATH_WITH_SPACES + ":(\\d+):\\d+\\)"),                               // Node
            Pattern.compile("--> " + PATH_WITH_SPACES + ":(\\d+):\\d+"),                                 // Rust
            Pattern.compile("(?:^|\\s)" + PATH + ":(\\d+)(?::\\d+)?(?=[\\s:,)]|$)"));                    // alles uebrige

    private static final Set<String> SKIPPED = Set.of(".git", "node_modules", "target", "build", "dist", "bin", "out", ".venv", "venv");
    private static final int MAX_LOCATIONS = 200;
    private static final int MAX_LINE = 2000;
    private static final int MAX_FILES = 30_000;

    private OutputLocations() {}

    static Optional<Mention> mention(String whole) {
        // Riesige Zeilen, etwa aus gepacktem JavaScript, wuerden die Muster sehr lange beschaeftigen
        String line = whole.length() <= MAX_LINE ? whole : whole.substring(0, MAX_LINE);
        for (Pattern p : FORMATS) {
            Matcher m = p.matcher(line);
            if (!m.find()) continue;
            try {
                if (m.groupCount() == 3) { // Java nennt nur den Dateinamen; das Paket hilft, die richtige zu finden
                    String packageAndClass = m.group(1);
                    int lastDot = packageAndClass.lastIndexOf('.', packageAndClass.length() - 2);
                    String folder = lastDot < 0 ? "" : packageAndClass.substring(0, lastDot + 1).replace('.', '/');
                    return Optional.of(new Mention(folder + m.group(2), Integer.parseInt(m.group(3)), line.strip()));
                }
                return Optional.of(new Mention(m.group(1).strip(), Integer.parseInt(m.group(2)), line.strip()));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * Stellen, deren Datei wirklich existiert; Bibliotheken fallen damit weg. Liest Ordner, also im Hintergrund aufrufen.
     *
     * @param folder Ordner, in dem der Befehl lief
     */
    public static List<Location> find(List<String> output, Path folder) {
        Map<String, Location> found = new LinkedHashMap<>();
        Index index = new Index(folder);
        for (String line : output) {
            if (found.size() >= MAX_LOCATIONS) break;
            mention(line).ifPresent(m -> index.resolve(m.file).ifPresent(p ->
                    found.putIfAbsent(p + ":" + m.line, new Location(p, m.line, m.message))));
        }
        return new ArrayList<>(found.values());
    }

    /** Eine einzelne angeklickte Stelle. */
    public static Optional<Location> find(String text, Path folder) {
        return find(List.of(text), folder).stream().findFirst();
    }

    /** Sucht Dateien erst direkt, dann nach dem Ende ihres Pfads im ganzen Projekt. Gelesen wird nur bei Bedarf. */
    private static final class Index {
        private final Path folder;
        private Map<String, List<Path>> byName;

        Index(Path folder) {
            this.folder = folder;
        }

        Optional<Path> resolve(String name) {
            try {
                Path direct = folder.resolve(name).normalize();
                if (PathUtil.otherComputer(direct, folder)) return Optional.empty();
                if (Files.isRegularFile(direct)) return Optional.of(direct);
                Path wanted = Path.of(name).normalize();
                if (wanted.isAbsolute()) return Optional.empty();
                List<Path> same = files().getOrDefault(Texts.name(wanted).toLowerCase(Locale.ROOT), List.of());
                List<Path> matching = same.stream().filter(p -> p.endsWith(wanted)).toList();
                // Mehrere gleichnamige Dateien und kein Ordner dazu: lieber nichts anbieten als die falsche.
                return matching.size() == 1 || matching.size() > 1 && wanted.getNameCount() > 1 ? Optional.of(matching.get(0)) : Optional.empty();
            } catch (InvalidPathException e) {
                return Optional.empty();
            }
        }

        private Map<String, List<Path>> files() {
            if (byName != null) return byName;
            byName = new HashMap<>();
            int[] count = {0};
            try {
                Files.walkFileTree(folder, Set.of(), 14, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                        boolean skip = !d.equals(folder) && SKIPPED.contains(Texts.name(d));
                        return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                        byName.computeIfAbsent(Texts.name(f).toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(f);
                        return ++count[0] >= MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path f, IOException e) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                return byName;
            }
            return byName;
        }
    }
}
