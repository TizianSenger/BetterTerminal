package dev.gimbal.git;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import java.util.concurrent.TimeUnit;

/**
 * Duenne Schicht ueber dem installierten {@code git}. So gelten automatisch die Konfiguration,
 * Anmeldedaten und Hooks des Nutzers. Alle Methoden blockieren, also nie auf dem JavaFX-Thread aufrufen.
 */
public final class GitService {
    private static final int LOCAL_TIMEOUT = 30;
    private static final int NETWORK_TIMEOUT = 180;

    public static final class GitException extends IOException {
        private static final long serialVersionUID = 1L;

        public GitException(String message) {
            super(message);
        }

        public GitException(String message, Throwable cause) {
            super(message, cause);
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
        // Ueber stdin: Windows verschluckt sonst Anfuehrungszeichen in Argumenten.
        Result r = exec(root, NETWORK_TIMEOUT, Map.of(), List.of("commit", "-F", "-"), message);
        check(r);
    }

    public static void fetch(Path root) throws IOException {
        run(root, NETWORK_TIMEOUT, "fetch", "--quiet");
    }

    /** Eintraege in .git/config, die beim Abrufen ein Programm starten oder das Ziel umbiegen koennen. */
    private static final Pattern RUNS_PROGRAMS = Pattern.compile("(?i)core\\.(sshcommand|gitproxy|hookspath|askpass)|credential\\..*|"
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

    private static Result exec(Path root, int timeout, Map<String, String> env, List<String> args, String input) throws IOException {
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
