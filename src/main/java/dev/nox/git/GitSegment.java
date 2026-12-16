package dev.nox.git;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Ein Feld der Git-Leiste.
 *
 * @param tone   Farbrolle: path, branch, success, warning, danger, info, accent2
 * @param render liefert den Text; null blendet das Feld ganz aus
 */
public record GitSegment(String id, String label, String icon, String tone,
                         BiFunction<GitStatus, Path, View> render) {

    /** @param empty nichts zu tun (Zaehler 0): wird gedaempft gezeigt oder ausgeblendet */
    public record View(String text, boolean empty) {}

    private static View count(int n) {
        return new View(String.valueOf(n), n == 0);
    }

    private static View onlyIf(int n) {
        return n == 0 ? null : count(n);
    }

    public static List<GitSegment> builtIn() {
        return List.of(
                new GitSegment("path", "Pfad", "fth-folder", "path",
                        (s, dir) -> new View(displayPath(s.root(), dir), false)),
                new GitSegment("branch", "Branch", "fth-git-branch", "branch",
                        (s, dir) -> new View(s.branch(), false)),
                new GitSegment("operation", "Laufender Merge/Rebase", "fth-git-merge", "danger",
                        (s, dir) -> s.operation().isEmpty() ? null : new View(s.operation(), false)),
                new GitSegment("conflicts", "Konflikte", "fth-alert-triangle", "danger",
                        (s, dir) -> onlyIf(s.conflicts().size())),
                new GitSegment("unstaged", "Unstaged", "fth-edit-3", "warning",
                        (s, dir) -> count(s.unstaged().size())),
                new GitSegment("untracked", "Neue Dateien", "fth-file-plus", "accent2",
                        (s, dir) -> count(s.untracked().size())),
                new GitSegment("staged", "Staged", "fth-check-square", "success",
                        (s, dir) -> count(s.staged().size())),
                new GitSegment("local", "Lokale Commits", "fth-arrow-up", "info",
                        (s, dir) -> count(s.localCommits())),
                new GitSegment("incoming", "Eingehende Commits", "fth-arrow-down", "accent2",
                        (s, dir) -> s.hasUpstream() ? count(s.incomingCommits()) : null),
                new GitSegment("stash", "Stashes", "fth-archive", "info",
                        (s, dir) -> onlyIf(s.stashes())));
    }

    static String displayPath(Path root, Path dir) {
        String name = root.getFileName() == null ? root.toString() : root.getFileName().toString();
        if (dir == null || !dir.startsWith(root) || dir.equals(root)) return name;
        String rel = root.relativize(dir).toString().replace('\\', '/');
        String[] parts = rel.split("/");
        return parts.length > 3 ? name + "/…/" + parts[parts.length - 2] + "/" + parts[parts.length - 1] : name + "/" + rel;
    }
}
