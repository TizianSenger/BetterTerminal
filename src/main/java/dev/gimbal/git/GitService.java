package dev.gimbal.git;

import dev.gimbal.core.Trash;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Duenne Schicht ueber dem installierten {@code git}. So gelten automatisch die Konfiguration,
 * Anmeldedaten und Hooks des Nutzers. Alle Methoden blockieren, also nie auf dem JavaFX-Thread aufrufen.
 */
public final class GitService {
    /** Ist Git auf diesem Rechner zu finden? Ohne Git sieht jeder Ordner aus wie einer ohne Repository. */
    public static boolean installed() {
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? "git.exe" : "git";
        return dev.gimbal.terminal.ShellRegistry.findOnPath(exe).isPresent();
    }

    /** Befehl, der Git installiert; leer, wenn Gimbal keinen kennt. */
    public static String installCommand() {
        if (dev.gimbal.terminal.ShellRegistry.isWindows()) return "winget install --id Git.Git -e";
        if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("mac")) return "xcode-select --install";
        return "";
    }

    private static final int LOCAL_TIMEOUT = 30;
    private static final int NETWORK_TIMEOUT = 180;

    /**
     * Eintraege in der Konfiguration eines Repositorys, mit denen Git selbst Programme startet: bei status ueber Filter
     * und fsmonitor, beim Diff ueber externe Programme, beim Commit ueber Hooks, bei Includes unsichtbar ueber andere Dateien.
     */
    private static final Pattern STARTS_PROGRAMS = Pattern.compile("(?i)core\\.(fsmonitor|hookspath|sshcommand|gitproxy|askpass|editor|pager|alternaterefscommand)"
            + "|filter\\..*|diff\\.external|diff\\..*\\.(command|textconv)|merge\\..*\\.driver|gpg\\..*|credential\\..*|include(if)?\\..*"
            + "|remote\\..*\\.(uploadpack|receivepack|vcs)|sequence\\.editor|uploadpack\\..*|extensions\\.worktreeconfig");
    /** Wer entscheidet, ob einem Ordner vertraut wird. Ohne Anmeldung (Tests, Werkzeuge) gilt jeder als vertraut. */
    private static volatile Predicate<Path> trust = p -> true;
    private static final Map<Path, Risk> RISKS = new ConcurrentHashMap<>();

    /** Gemerkte Pruefung; gilt, solange sich Konfiguration und Hook-Ordner nicht aendern. */
    private record Risk(Path config, Path hooks, long configTime, long hooksTime, boolean risky) {}

    public static void setTrust(Predicate<Path> rule) {
        trust = rule;
    }

    public static class GitException extends IOException {
        private static final long serialVersionUID = 1L;

        public GitException(String message) {
            super(message);
        }

        public GitException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Gimbal ruft Git in diesem Repository erst auf, wenn man ihm vertraut. */
    public static final class Untrusted extends GitException {
        private static final long serialVersionUID = 1L;
        private final transient Path root;

        Untrusted(Path root) {
            super("This repository's own Git settings can start programs. Gimbal leaves it alone until you trust it.");
            this.root = root;
        }

        public Path root() {
            return root;
        }
    }

    /** Rebase, Merge oder Cherry-Pick hat angehalten und wartet auf den Nutzer. */
    public static final class Stopped extends GitException {
        private static final long serialVersionUID = 1L;

        Stopped(String message) {
            super(message);
        }
    }

    /** @param pushed false = nur lokal vorhanden */
    public record Commit(String hash, String author, String when, String subject, boolean pushed) {}

    /** Sucht den Ordner mit {@code .git} aufwaerts, ohne dafuer einen Prozess zu starten. */
    public static Optional<Path> findRoot(Path dir) {
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve(".git"))) return Optional.of(p);
        }
        return Optional.empty();
    }

    /** Stand eines Ordners; leer, wenn er kein Repository ist oder Git nicht antwortet, etwa bei fremdem Besitzer. */
    public static Optional<GitStatus> quietStatus(Path root) {
        if (!Files.exists(root.resolve(".git"))) return Optional.empty();
        try {
            return Optional.of(status(root));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public static GitStatus status(Path root) throws IOException {
        // fsmonitor aus: Sonst koennte ein fremdes Repo beim blossen Hineinwechseln ein Programm starten.
        String out = run(root, LOCAL_TIMEOUT, "--no-optional-locks", "-c", "core.fsmonitor=false",
                "status", "--porcelain=v2", "--branch", "--show-stash", "-z");
        GitStatus s = GitStatusParser.parse(root, operation(root), out);
        if (!s.hasUpstream() && !s.detached()) s = s.withLocalCommits(countUnpushed(root));
        return s;
    }

    /** Der Stand aus einer Antwort, die Git schon gegeben hat, etwa in WSL. */
    public static GitStatus statusOf(Path root, String answer) {
        return GitStatusParser.parse(root, operation(root), answer);
    }

    /** Ohne Upstream zaehlt alles, was auf keinem Remote liegt. */
    private static int countUnpushed(Path root) {
        try {
            return Integer.parseInt(run(root, LOCAL_TIMEOUT, "rev-list", "--count", "HEAD", "--not", "--remotes").trim());
        } catch (IOException | NumberFormatException e) {
            return 0; // noch kein Commit
        }
    }

    private static String operation(Path root) {
        Path git = root.resolve(".git");
        if (Files.isRegularFile(git)) {
            // Worktree oder Submodul: .git ist eine Datei mit einem Verweis
            try {
                git = root.resolve(Files.readString(git).replaceFirst("^gitdir:\\s*", "").trim());
            } catch (IOException | RuntimeException e) {
                return "";
            }
        }
        if (Files.exists(git.resolve("rebase-merge")) || Files.exists(git.resolve("rebase-apply"))) return "Rebase";
        if (Files.exists(git.resolve("MERGE_HEAD"))) return "Merge";
        if (Files.exists(git.resolve("CHERRY_PICK_HEAD"))) return "Cherry-Pick";
        if (Files.exists(git.resolve("REVERT_HEAD"))) return "Revert";
        if (Files.exists(git.resolve("BISECT_LOG"))) return "Bisect";
        return "";
    }

    public static void init(Path dir) throws IOException {
        run(dir, LOCAL_TIMEOUT, "init");
    }

    public static void stage(Path root, Collection<String> paths) throws IOException {
        runWithPaths(root, List.of("add", "-A"), paths);
    }

    public static void unstage(Path root, Collection<String> paths) throws IOException {
        runWithPaths(root, List.of("reset", "-q"), paths);
    }

    public static void commit(Path root, String message) throws IOException {
        commit(root, message, List.of());
    }

    private static void commit(Path root, String message, List<String> options) throws IOException {
        List<String> args = new ArrayList<>(List.of("commit", "-F", "-"));
        args.addAll(options);
        // Ueber stdin: Windows verschluckt sonst Anfuehrungszeichen in Argumenten.
        check(exec(root, NETWORK_TIMEOUT, Map.of(), args, message));
    }

    /** @param pushed liegt schon auf einem Server */
    public record LastCommit(String hash, String message, boolean pushed) {}

    public static LastCommit lastCommit(Path root) throws IOException {
        String[] p = run(root, LOCAL_TIMEOUT, "log", "-1", "--format=%H%n%B").split("\n", 2);
        boolean pushed = run(root, LOCAL_TIMEOUT, "rev-list", "-n", "1", "HEAD", "--not", "--remotes").isBlank();
        return new LastCommit(p[0].strip(), p[1].strip(), pushed);
    }

    /** Ersetzt den letzten Commit. Kam inzwischen einer dazu, etwa aus dem Terminal, bleibt alles, wie es ist. */
    public static void amend(Path root, String message, LastCommit expected) throws IOException {
        if (!expected.hash.equals(run(root, LOCAL_TIMEOUT, "rev-parse", "HEAD").strip())) {
            throw new GitException("The last commit has changed in the meantime. Tick “Amend” again.");
        }
        commit(root, message, List.of("--amend"));
    }

    /**
     * Verwirft Aenderungen im Arbeitsverzeichnis; Gestagtes bleibt. Der bisherige Stand jeder Datei landet im
     * Papierkorb, wenn es einen gibt. Submodule bleiben unberuehrt.
     */
    public static void discard(Path root, Collection<GitStatus.Change> changes) throws IOException {
        List<String> restore = new ArrayList<>();
        List<String> added = new ArrayList<>();
        List<Path> trash = new ArrayList<>();
        for (GitStatus.Change c : changes) {
            Path file = root.resolve(c.path());
            boolean untracked = c.kind() == GitStatus.Kind.UNTRACKED;
            if (c.kind() == GitStatus.Kind.CONFLICT || !untracked && Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) continue;
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) trash.add(file);
            if (untracked) continue;
            // Mit "git add -N" angemeldet: Im Index steht nur der Name, es gibt nichts zurueckzuholen
            if (c.worktree() == 'A' || c.worktree() == 'R' || c.worktree() == 'C') {
                added.add(c.path());
                if (c.worktree() == 'R' && c.originalPath() != null) restore.add(c.originalPath());
            } else {
                restore.add(c.path());
            }
        }
        if (Trash.available()) {
            for (Path file : trash) Trash.move(file);
        } else if (restore.size() < trash.size()) {
            throw new GitException("There is no recycle bin, so new files are not deleted.");
        }
        if (!added.isEmpty()) unstage(root, added);
        runWithPaths(root, List.of("restore", "--worktree"), restore);
    }

    /** @param ref z. B. stash@{0}; verschiebt sich, sobald ein anderer dazukommt */
    public record Stash(String ref, String hash, String when, String title) {}

    public static List<Stash> stashes(Path root) throws IOException {
        long now = System.currentTimeMillis() / 1000;
        return run(root, LOCAL_TIMEOUT, "stash", "list", "--format=%gd%x1f%H%x1f%ct%x1f%gs").lines()
                .map(l -> l.split("\u001f", 4)).filter(p -> p.length == 4)
                .map(p -> new Stash(p[0], p[1], ago(Long.parseLong(p[2]), now), p[3].replaceFirst("^(WIP on|On) ", ""))).toList();
    }

    /** Legt alles Geaenderte beiseite, auch neue Dateien. */
    public static void stash(Path root) throws IOException {
        // Git raeumt hier selbst mit einem Muster auf; woertlich genommen blieben die neuen Dateien liegen
        run(root, LOCAL_TIMEOUT, Map.of("GIT_LITERAL_PATHSPECS", "0"), "stash", "push", "--include-untracked");
    }

    /** Holt einen Stash zurueck. Passt er nicht konfliktfrei, bleibt er in der Liste. */
    public static void unstash(Path root, Stash stash) throws IOException {
        try {
            run(root, LOCAL_TIMEOUT, "stash", "apply", "--index", stash.hash); // Gestagtes soll wieder gestagt sein
        } catch (GitException e) {
            if (!status(root).conflicts().isEmpty()) throw e;
            run(root, LOCAL_TIMEOUT, "stash", "apply", stash.hash);
        }
        dropStash(root, stash);
    }

    public static void dropStash(Path root, Stash stash) throws IOException {
        // Die Nummern verschieben sich; der Hash nicht
        Stash now = stashes(root).stream().filter(s -> s.hash.equals(stash.hash)).findFirst()
                .orElseThrow(() -> new GitException("This stash is already gone."));
        run(root, LOCAL_TIMEOUT, "stash", "drop", "--quiet", now.ref);
    }

    public static String showStash(Path root, Stash stash) throws IOException {
        return run(root, LOCAL_TIMEOUT, "stash", "show", "--include-untracked", "--no-ext-diff", "--no-textconv", "--no-color",
                "--stat", "--patch", stash.hash);
    }

    public static void fetch(Path root) throws IOException {
        run(root, NETWORK_TIMEOUT, "fetch", "--quiet");
    }

    /** Eintraege in .git/config, die beim Abrufen ein Programm starten oder das Ziel umbiegen koennen. */
    private static final Pattern RUNS_PROGRAMS = Pattern.compile("(?i)core\\.(sshcommand|gitproxy|askpass)|credential\\..*|"
            + "remote\\..*\\.(uploadpack|vcs|proxy)|protocol\\..*|url\\..*|http\\..*|ssh\\..*|include(if)?\\..*|extensions\\.worktreeconfig");

    /**
     * Abruf im Hintergrund, ohne Anmeldefenster. Er laeuft schon, wenn man in einen Ordner nur hineinwechselt. Deshalb
     * nicht in Repositorys, deren eigene Einstellungen dabei Programme starten koennten, etwa aus einem fremden Archiv.
     */
    static void quietFetch(Path root) throws IOException {
        if (!harmless(root)) return;
        Map<String, String> env = new HashMap<>(Map.of("GCM_INTERACTIVE", "never", "GIT_ALLOW_PROTOCOL", "file:git:http:https:ssh"));
        boolean ownSsh = System.getenv("GIT_SSH_COMMAND") != null || System.getenv("GIT_SSH") != null
                || exec(root, LOCAL_TIMEOUT, Map.of(), List.of("config", "--get", "core.sshCommand"), "").exit == 0;
        if (!ownSsh) env.put("GIT_SSH_COMMAND", "ssh -o BatchMode=yes");
        run(root, NETWORK_TIMEOUT, env, "fetch", "--quiet", "--no-recurse-submodules", "--no-auto-maintenance");
    }

    static boolean harmless(Path root) throws IOException {
        String hooks = run(root, LOCAL_TIMEOUT, "rev-parse", "--git-path", "hooks").strip();
        return !Files.exists(root.resolve(hooks).resolve("reference-transaction")) && run(root, LOCAL_TIMEOUT, "config", "--local", "--name-only", "--list").lines()
                .noneMatch(name -> RUNS_PROGRAMS.matcher(name).matches());
    }

    public static void pull(Path root) throws IOException {
        run(root, NETWORK_TIMEOUT, "pull");
    }

    public static void push(Path root, boolean hasUpstream) throws IOException {
        if (hasUpstream) run(root, NETWORK_TIMEOUT, "push");
        else run(root, NETWORK_TIMEOUT, "push", "-u", "origin", "HEAD");
    }

    public static boolean hasRemote(Path root) {
        try {
            return !run(root, LOCAL_TIMEOUT, "remote").isBlank();
        } catch (IOException e) {
            return false;
        }
    }

    public static List<String> branches(Path root) throws IOException {
        return run(root, LOCAL_TIMEOUT, "for-each-ref", "--sort=-committerdate",
                "--format=%(refname:short)", "refs/heads").lines().toList();
    }

    public static void switchTo(Path root, String branch) throws IOException {
        run(root, LOCAL_TIMEOUT, "switch", branch);
    }

    /** Alle anderen Branches, auch die vom Server, zuletzt benutzte zuerst. */
    public static List<String> otherBranches(Path root, String current) throws IOException {
        return run(root, LOCAL_TIMEOUT, "for-each-ref", "--sort=-committerdate", "--format=%(symref)%(refname:short)", "refs/heads", "refs/remotes")
                .lines().filter(b -> !b.startsWith("refs/") && !b.equals(current)).toList(); // origin/HEAD ist nur ein Verweis
    }

    /** Wie es nach einem Halt weitergeht. */
    public enum Step { CONTINUE, SKIP, ABORT }

    /** Setzt die eigenen Commits auf einen anderen Branch. Nicht Committetes legt Git solange beiseite. */
    public static void rebase(Path root, String onto) throws IOException {
        mayStop(root, "rebase", "--autostash", onto);
    }

    public static void cherryPick(Path root, String hash) throws IOException {
        mayStop(root, "cherry-pick", hash);
    }

    public static void step(Path root, Step step) throws IOException {
        String operation = operation(root);
        if (operation.isEmpty()) throw new GitException("Nothing is in progress any more.");
        mayStop(root, operation.toLowerCase(java.util.Locale.ROOT), "--" + step.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Fuer Befehle, die bei einem Konflikt mittendrin anhalten. */
    private static void mayStop(Path root, String... args) throws IOException {
        // Die Commit-Nachricht bleibt, wie sie ist; ein Editor koennte hier nirgends aufgehen
        Result r = exec(root, NETWORK_TIMEOUT, Map.of("GIT_EDITOR", "true"), List.of(args), "");
        if (r.exit == 0) return;
        String operation = operation(root);
        if (operation.isEmpty()) check(r);
        int open = status(root).conflicts().size();
        throw new Stopped(open == 0 ? operation + " stopped: " + (r.err.isBlank() ? r.out : r.err).strip()
                : operation + " stopped at a conflict. Resolve it, then press Continue in the Git panel.");
    }

    /** Commits, die es nur auf dem anderen Branch gibt; schon uebernommene erkennt Git am Inhalt. */
    public static List<Commit> missing(Path root, String branch, int limit) throws IOException {
        return parseLog(run(root, LOCAL_TIMEOUT, "log", "-n", String.valueOf(limit), "--no-merges", "--cherry-pick", "--right-only",
                "--format=%h%x1f%an%x1f%ct%x1f%s", "HEAD..." + branch), List.of());
    }

    public static void createBranch(Path root, String name) throws IOException {
        run(root, LOCAL_TIMEOUT, "switch", "-c", name);
    }

    public static List<Commit> log(Path root, int limit) throws IOException {
        String format = "--format=%h%x1f%an%x1f%ct%x1f%s";
        List<String> local = run(root, LOCAL_TIMEOUT, "rev-list", "--abbrev-commit", "-n", String.valueOf(limit),
                "HEAD", "--not", "--remotes").lines().toList();
        return parseLog(run(root, LOCAL_TIMEOUT, "log", "-n", String.valueOf(limit), format), local);
    }

    public static List<Commit> incoming(Path root, int limit) throws IOException {
        return parseLog(run(root, LOCAL_TIMEOUT, "log", "-n", String.valueOf(limit),
                "--format=%h%x1f%an%x1f%ct%x1f%s", "HEAD..@{upstream}"), List.of());
    }

    private static List<Commit> parseLog(String out, List<String> local) {
        return out.lines().map(l -> l.split("\u001f", 4)).filter(p -> p.length == 4)
                .map(p -> new Commit(p[0], p[1], ago(Long.parseLong(p[2]), System.currentTimeMillis() / 1000), p[3], !local.contains(p[0]))).toList();
    }

    /** Zeitabstand in Worten; beide Angaben in Sekunden. */
    public static String ago(long then, long now) {
        long s = Math.max(0, now - then);
        if (s < 60) return "just now";
        if (s < 3600) return s / 60 + " min ago";
        if (s < 86_400) return s / 3600 + " h ago";
        long days = s / 86_400;
        if (days < 30) return days == 1 ? "yesterday" : days + " days ago";
        if (days < 365) return days < 60 ? "a month ago" : days / 30 + " months ago";
        return days < 730 ? "a year ago" : days / 365 + " years ago";
    }

    public static String show(Path root, String hash) throws IOException {
        return run(root, LOCAL_TIMEOUT, "show", "--no-ext-diff", "--no-textconv", "--no-color", "--stat", "--patch", hash);
    }

    public static String diff(Path root, GitStatus.Change change, boolean staged) throws IOException {
        if (change.kind() == GitStatus.Kind.UNTRACKED) {
            if (change.path().endsWith("/")) return "New folder: " + change.path();
            // git diff --no-index endet bei Unterschieden mit Code 1
            return exec(root, LOCAL_TIMEOUT, Map.of(), List.of("diff", "--no-ext-diff", "--no-textconv", "--no-color", "--no-index",
                    "--", "/dev/null", change.path()), "").out;
        }
        List<String> args = new ArrayList<>(List.of("diff", "--no-ext-diff", "--no-textconv", "--no-color"));
        if (staged) args.add("--cached");
        args.add("--");
        args.add(change.path());
        return run(root, LOCAL_TIMEOUT, args.toArray(String[]::new));
    }

    /** Alle Dateien des Repos (versioniert und neu, ohne ignorierte). */
    public static List<String> files(Path root) throws IOException {
        return Arrays.stream(run(root, LOCAL_TIMEOUT, "ls-files", "-z", "--cached", "--others", "--exclude-standard")
                .split("\0")).filter(s -> !s.isEmpty()).distinct().toList();
    }

    /** Viele Pfade auf mehrere Aufrufe verteilen, weil Windows die Befehlslaenge begrenzt. */
    private static void runWithPaths(Path root, List<String> command, Collection<String> paths) throws IOException {
        List<String> args = new ArrayList<>(command);
        args.add("--");
        int length = 0;
        for (String p : paths) {
            args.add(p);
            length += p.length() + 3;
            if (length > 20_000) {
                run(root, LOCAL_TIMEOUT, args.toArray(String[]::new));
                args = new ArrayList<>(command);
                args.add("--");
                length = 0;
            }
        }
        if (length > 0) run(root, LOCAL_TIMEOUT, args.toArray(String[]::new));
    }

    private static String run(Path root, int timeout, String... args) throws IOException {
        return run(root, timeout, Map.of(), args);
    }

    private static String run(Path root, int timeout, Map<String, String> env, String... args) throws IOException {
        Result r = exec(root, timeout, env, List.of(args), "");
        check(r);
        return r.out;
    }

    private static void check(Result r) throws GitException {
        if (r.exit != 0) {
            String message = r.err.isBlank() ? r.out.strip() : r.err.strip();
            throw new GitException(message.isEmpty() ? "git exited with code " + r.exit : message);
        }
    }

    private record Result(int exit, String out, String err) {}

    /**
     * Koennte Git in diesem Repository von selbst Programme starten, ueber eigene Einstellungen oder Hooks? Bei einem
     * geklonten Repository nie: Konfiguration und Hooks kommen beim Klonen nicht mit, wohl aber aus einem Archiv.
     */
    public static boolean risky(Path root) throws IOException {
        Risk known = RISKS.get(root);
        if (known != null && known.configTime == modified(known.config) && known.hooksTime == modified(known.hooks)) return known.risky;
        Result paths = execRaw(root, LOCAL_TIMEOUT, Map.of(), List.of("rev-parse", "--git-path", "config", "--git-path", "hooks"), "");
        if (paths.exit != 0) return false; // kein Repository
        List<String> lines = paths.out.lines().toList();
        if (lines.size() < 2) return false;
        Path config = root.resolve(lines.get(0).strip());
        Path hooks = root.resolve(lines.get(1).strip());
        long configTime = modified(config);
        long hooksTime = modified(hooks);
        Result names = execRaw(root, LOCAL_TIMEOUT, Map.of(), List.of("config", "--local", "--name-only", "--list"), "");
        boolean risky = names.out.lines().anyMatch(n -> STARTS_PROGRAMS.matcher(n.strip()).matches()) || hasHooks(hooks);
        RISKS.put(root, new Risk(config, hooks, configTime, hooksTime, risky));
        return risky;
    }

    /** Beispiele, die Git beim Anlegen mitbringt, enden auf ".sample" und laufen nie. */
    private static boolean hasHooks(Path hooks) {
        try (var files = Files.list(hooks)) {
            return files.anyMatch(f -> !f.getFileName().toString().endsWith(".sample") && Files.isRegularFile(f));
        } catch (IOException e) {
            return false;
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return -1;
        }
    }

    /** Wirft {@link Untrusted}, wenn Git hier Programme starten koennte und niemand dem Repository vertraut. */
    private static void guard(Path dir) throws IOException {
        Optional<Path> root = findRoot(dir);
        if (root.isEmpty() || trust.test(root.get()) || trust.test(dir)) return;
        if (risky(root.get())) throw new Untrusted(root.get());
    }

    private static Result exec(Path root, int timeout, Map<String, String> env, List<String> args, String input) throws IOException {
        guard(root);
        return execRaw(root, timeout, env, args, input);
    }

    private static Result execRaw(Path root, int timeout, Map<String, String> env, List<String> args, String input) throws IOException {
        List<String> command = new ArrayList<>(List.of("git", "-c", "core.quotepath=off"));
        command.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(command).directory(root.toFile());
        pb.environment().put("GIT_TERMINAL_PROMPT", "0"); // es gibt kein Terminal, in dem man antworten koennte
        pb.environment().put("GIT_LITERAL_PATHSPECS", "1"); // Dateinamen mit * oder [ sind keine Muster
        pb.environment().putAll(env);
        Process p = pb.start();
        CompletableFuture<String> out = read(p.getInputStream());
        CompletableFuture<String> err = read(p.getErrorStream());
        try (OutputStream in = p.getOutputStream()) {
            in.write(input.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // git hat sich schon beendet; der Exit-Code sagt, warum
        }
        try {
            if (!p.waitFor(timeout, TimeUnit.SECONDS)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                throw new GitException("git did not answer after " + timeout + " seconds");
            }
            return new Result(p.exitValue(), out.join(), err.join());
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new GitException("Cancelled", e);
        }
    }

    private static CompletableFuture<String> read(InputStream in) {
        CompletableFuture<String> f = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try (in) {
                f.complete(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                f.complete("");
            }
        });
        return f;
    }

    private GitService() {}
}
