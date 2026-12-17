package dev.gimbal.git;

import dev.gimbal.git.GitStatus.Change;
import dev.gimbal.git.GitStatus.Kind;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Liest {@code git status --porcelain=v2 --branch --show-stash -z}. */
final class GitStatusParser {
    private GitStatusParser() {}

    static GitStatus parse(Path root, String operation, String output) {
        String branch = "";
        String oid = "";
        String upstream = "";
        boolean upstreamExists = false;
        int ahead = 0;
        int behind = 0;
        int stashes = 0;
        List<Change> changes = new ArrayList<>();

        String[] records = output.split("\0");
        for (int i = 0; i < records.length; i++) {
            String r = records[i];
            if (r.isEmpty()) continue;
            switch (r.charAt(0)) {
                case '#' -> {
                    String[] p = r.split(" ");
                    switch (p[1]) {
                        case "branch.oid" -> oid = p[2];
                        case "branch.head" -> branch = r.substring("# branch.head ".length());
                        case "branch.upstream" -> upstream = r.substring("# branch.upstream ".length());
                        case "branch.ab" -> {
                            upstreamExists = true;
                            ahead = Integer.parseInt(p[2].substring(1));
                            behind = Integer.parseInt(p[3].substring(1));
                        }
                        case "stash" -> stashes = Integer.parseInt(p[2]);
                        default -> { }
                    }
                }
                case '1' -> {
                    String[] p = r.split(" ", 9);
                    changes.add(new Change(p[8], null, p[1].charAt(0), p[1].charAt(1), Kind.TRACKED));
                }
                case '2' -> {
                    // Bei Umbenennungen folgt der alte Pfad als eigener Eintrag.
                    String[] p = r.split(" ", 10);
                    String original = i + 1 < records.length ? records[++i] : null;
                    changes.add(new Change(p[9], original, p[1].charAt(0), p[1].charAt(1), Kind.TRACKED));
                }
                case 'u' -> {
                    String[] p = r.split(" ", 11);
                    changes.add(new Change(p[10], null, p[1].charAt(0), p[1].charAt(1), Kind.CONFLICT));
                }
                case '?' -> changes.add(new Change(r.substring(2), null, '?', '?', Kind.UNTRACKED));
                default -> { }
            }
        }
        // Eingetragen, aber (noch) nicht vorhanden, z. B. nach dem Klonen eines leeren Repositorys.
        if (!upstreamExists) upstream = "";
        boolean detached = "(detached)".equals(branch);
        if (detached) branch = oid.length() > 8 ? oid.substring(0, 8) : oid;
        return new GitStatus(root, oid.startsWith("(") ? "" : oid, branch, detached, upstream, ahead, behind, stashes, operation, List.copyOf(changes));
    }
}
