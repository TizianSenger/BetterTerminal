package dev.gimbal.git;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Eine Angabe im Git-Teil des Prompts.
 *
 * @param symbol kurze Form, z. B. {@code "~"} fuer {@code ~2}
 * @param word   ausgeschriebene Form, z. B. {@code "unstaged"} fuer {@code 2 unstaged}; leer = nur Symbol
 * @param tone   Farbrolle: branch, success, warning, danger, info, accent2
 * @param value  Anzahl oder Text; null laesst die Angabe weg
 */
public record GitSegment(String id, String label, String symbol, String word, String tone,
                         Function<GitStatus, Object> value) {

    public static List<GitSegment> builtIn() {
        return List.of(
                new GitSegment("branch", "Branch", "", "", "branch", GitStatus::branch),
                new GitSegment("operation", "Merge/rebase in progress", "", "", "danger",
                        s -> s.operation().isEmpty() ? null : s.operation().toUpperCase(Locale.ROOT)),
                new GitSegment("conflicts", "Conflicts", "!", "conflicts", "danger", s -> s.conflicts().size()),
                new GitSegment("local", "Local commits", "↑", "", "info", GitStatus::localCommits),
                new GitSegment("incoming", "Incoming commits", "↓", "", "accent2", GitStatus::incomingCommits),
                new GitSegment("staged", "Staged", "+", "staged", "success", s -> s.staged().size()),
                new GitSegment("unstaged", "Unstaged", "~", "unstaged", "warning", s -> s.unstaged().size()),
                new GitSegment("untracked", "New files", "?", "new", "accent2", s -> s.untracked().size()),
                new GitSegment("stash", "Stashes", "$", "stashed", "info", GitStatus::stashes));
    }

    /** In der eingestellten Reihenfolge; unbekannte (neue) kommen ans Ende. */
    public static List<GitSegment> ordered(List<GitSegment> available, List<String> order) {
        List<GitSegment> result = new ArrayList<>();
        for (String id : order) {
            available.stream().filter(s -> s.id().equals(id) && !result.contains(s)).findFirst().ifPresent(result::add);
        }
        available.stream().filter(s -> !result.contains(s)).forEach(result::add);
        return result;
    }
}
