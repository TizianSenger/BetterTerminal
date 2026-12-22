package dev.gimbal.search;

import dev.gimbal.core.ProjectGroup;
import dev.gimbal.core.ProjectGroups;
import dev.gimbal.core.TextFile;
import dev.gimbal.core.Texts;
import dev.gimbal.ui.FileTab;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Volltextsuche ueber ein Projekt. In einem Git-Repository zaehlen die Dateien, die Git kennt oder kennen
 * koennte (also ohne .gitignore-Treffer), sonst alles ausser typischen Build- und Abhaengigkeitsordnern.
 */
public final class ProjectSearch {
    /** Mehr Treffer helfen niemandem, und die Liste bliebe bedienbar. */
    public static final int MAX_HITS = 5_000;
    private static final long MAX_FILE = 4L * 1024 * 1024;
    private static final int MAX_LINE = 240;
    private static final Set<String> SKIPPED = Set.of(".git", "node_modules", "target", "build", "dist", "out",
            ".idea", ".vscode", ".gradle", ".venv", "venv", "__pycache__", ".mypy_cache", ".pytest_cache", "bin", "obj",
            ".next", ".cache", "coverage");

    private ProjectSearch() {}

    /**
     * @param include Muster, durch Komma getrennt, z. B. {@code *.java, src/**}; leer = alle
     * @param exclude Muster, die ausgeschlossen werden
     */
    public record Query(String text, boolean caseSensitive, boolean wholeWord, boolean regex, String include, String exclude) {
        public Query(String text) {
            this(text, false, false, false, "", "");
        }
    }

    /**
     * @param line   ab 1, column ab 0
     * @param start  Stelle im ganzen Text (mit \n als Zeilenende)
     * @param groups gefundener Text, dahinter die Gruppen eines regulaeren Ausdrucks
     */
    public record Hit(int line, int column, int length, String text, int textOffset, int start, List<String> groups) {}

    /** @param textHash erkennt, ob sich die Datei seit der Suche geaendert hat */
    public record FileHits(Path file, List<Hit> hits, int textHash) {}

    public record Result(List<FileHits> files, int hits, int filesSearched, boolean truncated) {}

    /** Muster ohne Schraegstrich gelten fuer den Dateinamen und jeden Ordnernamen, sonst fuer den ganzen Pfad. */
    record Glob(Pattern pattern, boolean wholePath) {
        boolean matches(String relative) {
            if (wholePath) return pattern.matcher(relative).matches();
            for (String part : relative.split("/")) {
                if (pattern.matcher(part).matches()) return true;
            }
            return false;
        }
    }

    /** Wirft PatternSyntaxException bei einem kaputten regulaeren Ausdruck. */
    public static Pattern compile(Query q) {
        String body = q.regex() ? q.text() : Pattern.quote(q.text());
        if (q.wholeWord()) body = "(?<![\\p{L}\\p{N}_])(?:" + body + ")(?![\\p{L}\\p{N}_])";
        int flags = q.caseSensitive() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return Pattern.compile(body, flags);
    }

    public static Result run(Path root, Query q, BooleanSupplier cancelled) throws IOException {
        return run(root, q, Map.of(), cancelled);
    }

    /** @param unsaved Text von Dateien mit ungespeicherten Aenderungen, nach {@link FileTab#keyOf} */
    public static Result run(Path root, Query q, Map<String, String> unsaved, BooleanSupplier cancelled) throws IOException {
        Pattern pattern = compile(q);
        List<Glob> include = globs(q.include());
        List<Glob> exclude = globs(q.exclude());
        List<FileHits> found = new ArrayList<>();
        int total = 0;
        int searched = 0;
        for (Path file : filesIn(root)) {
            if (cancelled.getAsBoolean()) break;
            String rel = relative(rootOf(root, file), file);
            if (!include.isEmpty() && include.stream().noneMatch(g -> g.matches(rel))) continue;
            if (exclude.stream().anyMatch(g -> g.matches(rel))) continue;
            String typed = unsaved.isEmpty() ? null : unsaved.get(FileTab.keyOf(file));
            String text = typed != null ? typed : read(file);
            if (text == null) continue;
            searched++;
            List<Hit> hits;
            try {
                hits = search(new Stoppable(text, cancelled), text, pattern, MAX_HITS - total);
            } catch (StackOverflowError e) {
                continue; // Ausdruck zu verschachtelt fuer diese Datei
            } catch (CancellationException e) {
                break;
            }
            if (hits.isEmpty()) continue;
            found.add(new FileHits(file, hits, text.hashCode()));
            total += hits.size();
            if (total >= MAX_HITS) return new Result(found, total, searched, true);
        }
        return new Result(found, total, searched, false);
    }

    /** Treffer in einem Text, hoechstens limit Stueck. Leere Treffer (z. B. bei "a*") zaehlen nicht. */
    static List<Hit> search(String text, Pattern pattern, int limit) {
        return search(text, text, pattern, limit);
    }

    /**
     * Text, der das Suchen abbricht, sobald die Suche ueberholt ist. Ausdruecke wie {@code (a+)+$} rechnen sonst an einer
     * einzigen Zeile ewig weiter, auch wenn laengst etwas anderes gesucht wird.
     */
    private static final class Stoppable implements CharSequence {
        private final CharSequence text;
        private final BooleanSupplier cancelled;
        private int reads;

        Stoppable(CharSequence text, BooleanSupplier cancelled) {
            this.text = text;
            this.cancelled = cancelled;
        }

        @Override
        public char charAt(int index) {
            if ((++reads & 0xFFFF) == 0 && cancelled.getAsBoolean()) throw new CancellationException();
            return text.charAt(index);
        }

        @Override
        public int length() { return text.length(); }

        @Override
        public CharSequence subSequence(int start, int end) { return text.subSequence(start, end); }

        @Override
        public String toString() { return text.toString(); }
    }

    private static List<Hit> search(CharSequence searched, String text, Pattern pattern, int limit) {
        List<Hit> hits = new ArrayList<>();
        Matcher m = pattern.matcher(searched);
        int line = 1;
        int lineStart = 0;
        int scanned = 0;
        while (hits.size() < limit && m.find()) {
            if (m.end() == m.start()) continue;
            for (int i = scanned; i < m.start(); i++) {
                if (text.charAt(i) == '\n') {
                    line++;
                    lineStart = i + 1;
                }
            }
            scanned = m.start();
            int lineEnd = text.indexOf('\n', m.start());
            if (lineEnd < 0) lineEnd = text.length();
            int column = m.start() - lineStart;
            int length = Math.min(m.end(), lineEnd) - m.start();
            // Lange Zeilen um den Treffer herum kuerzen, damit er sichtbar bleibt
            int from = Math.max(lineStart, m.start() - MAX_LINE / 3);
            int to = Math.min(lineEnd, Math.max(m.end(), from + MAX_LINE));
            String shown = text.substring(from, to).replace('\t', ' ').stripTrailing();
            if (shown.endsWith("\r")) shown = shown.substring(0, shown.length() - 1);
            List<String> groups = new ArrayList<>();
            for (int i = 0; i <= m.groupCount(); i++) groups.add(m.group(i) == null ? "" : m.group(i));
            hits.add(new Hit(line, column, Math.max(1, length), shown, m.start() - from, m.start(), groups));
        }
        return hits;
    }

    /** Alle Kandidaten, sortiert, damit die Ergebnisse stabil in derselben Reihenfolge kommen. */
    /** Ordner, die eine Suche in root durchgeht: bei einer Projektgruppe alle ihre Ordner. */
    public static List<Path> roots(Path root) {
        return ProjectGroups.byFile(root).map(ProjectGroup::folders).orElse(List.of(root));
    }

    /** Bezug fuer kurze Pfade in der Ergebnisliste: bei einer Gruppe der gemeinsame Elternordner, also "frontend/src". */
    public static Path base(Path root) {
        return ProjectGroups.byFile(root).map(g -> g.commonParent() != null ? g.commonParent() : root).orElse(root);
    }

    /** Name fuer die Zeile "in …" ueber den Ergebnissen. */
    public static String describeRoot(Path root) {
        return ProjectGroups.byFile(root).map(g -> g.name() + " (" + String.join(", ", g.folders().stream().map(Texts::name).toList()) + ")")
                .orElse(root.toString());
    }

    private static Path rootOf(Path root, Path file) {
        for (Path r : roots(root)) if (file.startsWith(r)) return r;
        return root;
    }

    private static List<Path> filesIn(Path root) throws IOException {
        List<Path> all = new ArrayList<>();
        for (Path r : roots(root)) all.addAll(files(r));
        return all;
    }

    static List<Path> files(Path root) throws IOException {
        if (Files.exists(root.resolve(".git"))) { // in Worktrees ist .git eine Datei
            List<Path> fromGit = gitFiles(root);
            if (fromGit != null) return fromGit;
        }
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return !dir.equals(root) && SKIPPED.contains(Texts.name(dir)) ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) files.add(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE; // gesperrte Ordner ueberspringen
            }
        });
        files.sort(Comparator.comparing(p -> relative(root, p)));
        return files;
    }

    /**
     * Null, wenn git nicht laeuft; dann sucht der Aufrufer selbst. Auch in fremden Repositorys, ohne dass ihnen jemand
     * vertraut: Beim Auflisten koennte Git nur ueber core.fsmonitor ein Programm aus deren Konfiguration starten, und
     * das schaltet die Befehlszeile ab, die jede Einstellung im Repository uebertrumpft.
     */
    private static List<Path> gitFiles(Path root) {
        try {
            Process p = new ProcessBuilder("git", "-c", "core.quotepath=off", "-c", "core.fsmonitor=false", "--no-optional-locks", "ls-files", "-z",
                    "--cached", "--others", "--exclude-standard").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                out = in.readAllBytes();
            }
            if (!p.waitFor(20, TimeUnit.SECONDS) || p.exitValue() != 0) return null;
            return Arrays.stream(new String(out, StandardCharsets.UTF_8).split("\0"))
                    .filter(s -> !s.isEmpty()).sorted().map(root::resolve).filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** Null fuer grosse, binaere oder unlesbare Dateien. */
    private static String read(Path file) {
        try {
            if (Files.size(file) > MAX_FILE) return null;
            return TextFile.decode(Files.readAllBytes(file)).text(); // genau wie im Editor, sonst passen die Stellen nicht
        } catch (IOException e) {
            return null;
        }
    }

    static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    static List<Glob> globs(String text) {
        List<Glob> list = new ArrayList<>();
        for (String g : splitOutsideBraces(text)) {
            String t = g.strip().replace('\\', '/');
            if (t.startsWith("./")) t = t.substring(2);
            String pattern = t.endsWith("/") ? t + "**" : t;
            if (!pattern.isEmpty()) list.add(new Glob(glob(pattern), pattern.contains("/")));
        }
        return list;
    }

    /** Komma trennt Muster, ausser innerhalb von {a,b}. */
    private static List<String> splitOutsideBraces(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        for (char c : text.toCharArray()) {
            if (c == '{') depth++;
            else if (c == '}' && depth > 0) depth--;
            if (c == ',' && depth == 0) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    /** Glob nach Regex: ** ueber Ordner hinweg, * und ? innerhalb eines Namens, {a,b} als Auswahl. */
    static Pattern glob(String glob) {
        StringBuilder re = new StringBuilder();
        boolean inGroup = false;
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                boolean slash = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
                re.append(slash ? "(?:.*/)?" : ".*");
                i += slash ? 2 : 1;
            } else if (c == '*') {
                re.append("[^/]*");
            } else if (c == '?') {
                re.append("[^/]");
            } else if (c == '{') {
                re.append("(?:");
                inGroup = true;
            } else if (c == '}' && inGroup) {
                re.append(')');
                inGroup = false;
            } else if (c == ',' && inGroup) {
                re.append('|');
            } else {
                re.append(Pattern.quote(String.valueOf(c)));
            }
        }
        if (inGroup) re.append(')'); // "{a,b" beim Tippen
        return Pattern.compile(re.toString(), Pattern.CASE_INSENSITIVE);
    }

    /** Fuer die Statuszeile. */
    public static String describe(Result r) {
        if (r.hits() == 0) return "No results in " + r.filesSearched() + (r.filesSearched() == 1 ? " file" : " files");
        String s = r.hits() + (r.hits() == 1 ? " result in " : " results in ") + r.files().size()
                + (r.files().size() == 1 ? " file" : " files");
        return r.truncated() ? s + " (stopped at " + MAX_HITS + ")" : s;
    }

    /** Fehlermeldung eines kaputten Ausdrucks, ohne die mehrzeilige Markierung von Java. */
    public static String explain(PatternSyntaxException e) {
        return "Invalid regular expression: " + e.getDescription().toLowerCase(Locale.ROOT);
    }
}
