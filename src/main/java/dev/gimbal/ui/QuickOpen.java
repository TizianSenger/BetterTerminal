package dev.gimbal.ui;

import java.util.Locale;
import dev.gimbal.core.Texts;
import dev.gimbal.core.AppCommand;
import dev.gimbal.core.CommandRegistry;
import dev.gimbal.core.Fuzzy;
import dev.gimbal.ext.AppContext;
import dev.gimbal.files.FileTypes;
import dev.gimbal.git.GitPanel;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** Inhalte der Schnellauswahl: Befehle, Ordner, Dateien und Branches. */
final class QuickOpen {
    private static final int MAX_FILES = 20_000;
    private static final Set<String> SKIPPED = Set.of("node_modules", "target", "build", "AppData");

    private final AppContext app;
    private final GitPanel git;

    QuickOpen(AppContext app, GitPanel git) {
        this.app = app;
        this.git = git;
    }

    /** So viele zuletzt benutzte Befehle stehen oben, wenn noch nichts getippt ist. */
    private static final int RECENT = 6;
    private List<String> recent;

    /**
     * Leer: erst die zuletzt benutzten Befehle, dann alle nach dem Alphabet. Befehle fuer Bilder, Videos und Ton
     * erscheinen nur, solange so etwas bearbeitet wird; sonst taeten sie ohnehin nichts.
     */
    Function<String, List<PaletteItem>> commands(boolean editingMedia) {
        List<AppCommand> usable = app.commands.all().stream().filter(c -> editingMedia || c.scope() != AppCommand.Scope.MEDIA).toList();
        List<String> used = recent();
        return q -> {
            if (!q.isBlank()) {
                // Gesucht wird im vollen Titel, damit "git push" trifft; die Gruppe steht dann klein daneben
                return Fuzzy.filter(q, usable, AppCommand::title, 80).stream().map(c -> command(c, group(c))).toList();
            }
            List<PaletteItem> out = new ArrayList<>();
            List<AppCommand> recently = used.stream().flatMap(id -> usable.stream().filter(c -> c.id().equals(id))).toList();
            if (!recently.isEmpty()) {
                out.add(PaletteItem.header("Recently used"));
                recently.forEach(c -> out.add(command(c, group(c))));
            }
            java.util.Map<String, List<AppCommand>> groups = new java.util.TreeMap<>((a, b) -> a.equals(b) ? 0 : a.equals(GENERAL) ? -1 : b.equals(GENERAL) ? 1 : a.compareToIgnoreCase(b));
            for (AppCommand c : usable) if (!recently.contains(c)) groups.computeIfAbsent(group(c), g -> new ArrayList<>()).add(c);
            groups.forEach((name, members) -> {
                out.add(PaletteItem.header(name));
                members.stream().sorted(java.util.Comparator.comparing(QuickOpen::shortTitle, String.CASE_INSENSITIVE_ORDER)).forEach(c -> out.add(command(c, "")));
            });
            return out;
        };
    }

    /** Befehle ohne Gruppe im Titel, etwa "New terminal". */
    static final String GENERAL = "General";

    /** "Git" aus "Git: push"; ohne Doppelpunkt {@link #GENERAL}. */
    static String group(AppCommand c) {
        int colon = c.title().indexOf(": ");
        return colon > 0 ? c.title().substring(0, colon) : GENERAL;
    }

    /** "Push" aus "Git: push": Die Gruppe steht schon als Ueberschrift darueber. */
    static String shortTitle(AppCommand c) {
        int colon = c.title().indexOf(": ");
        if (colon < 0) return c.title();
        String rest = c.title().substring(colon + 2);
        return rest.isEmpty() ? c.title() : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
    }

    private PaletteItem command(AppCommand c, String note) {
        return new PaletteItem(shortTitle(c), note, c.icon(), CommandRegistry.display(app.commands.shortcutOf(c)), () -> {
            remember(c.id());
            app.commands.run(c);
        });
    }

    /** Die zuletzt aus der Palette gestarteten Befehle, neueste zuerst; ueberstehen einen Neustart. */
    synchronized List<String> recent() {
        if (recent == null) {
            recent = new ArrayList<>();
            try {
                Path file = recentFile();
                if (Files.isRegularFile(file)) {
                    for (var n : dev.gimbal.core.Json.MAPPER.readTree(file.toFile())) if (n.isTextual()) recent.add(n.asText());
                }
            } catch (IOException e) {
                recent.clear(); // kaputt: dann eben ohne Verlauf
            }
        }
        return List.copyOf(recent);
    }

    private synchronized void remember(String id) {
        recent();
        recent.remove(id);
        recent.add(0, id);
        while (recent.size() > RECENT) recent.remove(recent.size() - 1);
        List<String> now = List.copyOf(recent);
        dev.gimbal.core.Async.run(() -> {
            try {
                dev.gimbal.core.Json.write(recentFile(), now);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    private Path recentFile() {
        return app.dirs.root().resolve("recent-commands.json");
    }

    /** Verlauf nach Haeufigkeit, dazu Vervollstaendigung, sobald ein Pfad eingetippt wird. */
    Function<String, List<PaletteItem>> folders(Path current) {
        return q -> {
            Set<Path> result = new LinkedHashSet<>(completePath(q, current));
            result.addAll(Fuzzy.filter(q, app.history.ranked(300), Path::toString, 40));
            return result.stream().map(p -> new PaletteItem(Texts.name(p),
                    p.toString(), "fth-folder", "", () -> app.workspace().navigateTo(p))).toList();
        };
    }

    static List<Path> completePath(String query, Path current) {
        String q = query.trim();
        if (q.startsWith("~")) q = System.getProperty("user.home") + q.substring(1);
        int slash = Math.max(q.lastIndexOf('/'), q.lastIndexOf('\\'));
        List<Path> found = new ArrayList<>();
        if (slash < 0) return found;
        try {
            Path base = Path.of(q.substring(0, slash + 1));
            if (!base.isAbsolute() && current != null) base = current.resolve(base);
            base = base.normalize();
            String start = q.substring(slash + 1).toLowerCase(Locale.ROOT);
            if (start.isEmpty() && Files.isDirectory(base)) found.add(base);
            try (DirectoryStream<Path> s = Files.newDirectoryStream(base, Files::isDirectory)) {
                for (Path p : s) {
                    if (Texts.name(p).toLowerCase(Locale.ROOT).startsWith(start)) found.add(p);
                    if (found.size() >= 30) break;
                }
            }
        } catch (IOException | InvalidPathException e) {
            return found; // noch unfertige Eingabe
        }
        return found;
    }

    Path fileRoot(Path current) {
        GitStatus s = app.git.status();
        return s != null ? s.root() : current;
    }

    Function<String, List<PaletteItem>> files(Path base) {
        // Einmal je Palette lesen; die Suchanfragen laufen auf virtuellen Threads, deshalb kein synchronized.
        CompletableFuture<List<String>> files = new CompletableFuture<>();
        AtomicBoolean started = new AtomicBoolean();
        return q -> {
            if (started.compareAndSet(false, true)) files.complete(list(base));
            return Fuzzy.filter(q, files.join(), s -> s, 60).stream().map(rel -> {
                Path p = base.resolve(rel);
                int slash = rel.lastIndexOf('/');
                return new PaletteItem(rel.substring(slash + 1), slash < 0 ? "" : rel.substring(0, slash),
                        FileTypes.icon(p), "", () -> app.workspace().openFile(p));
            }).toList();
        };
    }

    private static List<String> list(Path base) {
        if (Files.exists(base.resolve(".git"))) {
            try {
                return GitService.files(base);
            } catch (IOException e) {
                return walk(base);
            }
        }
        return walk(base);
    }

    /** Ohne Repository nur begrenzt tief, damit C:\ nicht minutenlang durchlaufen wird. */
    private static List<String> walk(Path root) {
        List<String> files = new ArrayList<>();
        try {
            Files.walkFileTree(root, Set.of(), 6, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                    String n = Texts.name(d);
                    boolean skip = !d.equals(root) && (n.startsWith(".") || SKIPPED.contains(n));
                    return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                    if (a.isRegularFile()) files.add(root.relativize(f).toString().replace('\\', '/'));
                    return files.size() >= MAX_FILES ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path f, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return files;
        }
        return files;
    }

    Function<String, List<PaletteItem>> branches(GitStatus s) {
        PaletteItem create = new PaletteItem("New branch …", "", "fth-plus", "", git::createBranch);
        return q -> {
            List<PaletteItem> items = new ArrayList<>();
            try {
                for (String b : GitService.branches(s.root())) {
                    items.add(new PaletteItem(b, b.equals(s.branch()) ? "current" : "", "fth-git-branch", "",
                            () -> git.switchTo(b)));
                }
            } catch (IOException e) {
                return List.of(create);
            }
            // Wer einen neuen Namen tippt, findet keinen Branch, soll aber einen anlegen koennen
            List<PaletteItem> result = new ArrayList<>(List.of(create));
            result.addAll(Fuzzy.filter(q, items, PaletteItem::title, 60));
            return result;
        };
    }
}
