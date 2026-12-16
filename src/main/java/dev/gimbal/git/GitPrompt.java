package dev.gimbal.git;

import dev.gimbal.core.Settings;
import dev.gimbal.core.Settings.PromptStyle;
import dev.gimbal.theme.Theme;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/** Baut aus Status und Einstellungen den Git-Teil des Prompts. */
public final class GitPrompt {
    private static final String RESET = "\u001b[0m";
    private static final char ARROW = '';

    /** Ein fertig formuliertes Stueck, z. B. "2 unstaged". */
    public record Part(String id, String text, String tone) {}

    private GitPrompt() {}

    /** @param branchShown true, wenn die Shell den Branch schon selbst anzeigt */
    public static List<Part> parts(GitStatus status, List<GitSegment> segments, Settings.Git prefs, boolean branchShown) {
        List<Part> parts = new ArrayList<>();
        boolean anyCount = false;
        for (GitSegment s : GitSegment.ordered(segments, prefs.segmentOrder)) {
            if (prefs.hiddenSegments.contains(s.id()) || branchShown && "branch".equals(s.id())) continue;
            Object value = s.value().apply(status);
            if (value == null) continue;
            if (value instanceof Integer n) {
                boolean rare = "conflicts".equals(s.id()) || "stash".equals(s.id());
                if (n == 0 && (rare || !prefs.showZero)) continue;
                anyCount |= n > 0;
                boolean words = prefs.promptStyle != PromptStyle.COMPACT && !s.word().isEmpty();
                parts.add(new Part(s.id(), words ? n + " " + s.word() : s.symbol() + n, n == 0 ? "muted" : s.tone()));
            } else {
                String text = value.toString();
                boolean plainBranch = "branch".equals(s.id()) && prefs.promptStyle != PromptStyle.POWERLINE;
                parts.add(new Part(s.id(), plainBranch ? "(" + text + ")" : text, s.tone()));
            }
        }
        if (!anyCount && !prefs.showZero && status.operation().isEmpty()) parts.add(new Part("clean", "clean", "muted"));
        return parts;
    }

    /** Mit ANSI-Farben, ohne Zeilenumbruch. Steuerzeichen in Branch-Namen werden entfernt. */
    public static String ansi(List<Part> parts, PromptStyle style, Theme theme) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            String text = p.text().replaceAll("\\p{Cntrl}", "");
            if (style == PromptStyle.POWERLINE) {
                String tone = color(theme, p.tone());
                out.append("\u001b[48;2;").append(tone).append("m\u001b[38;2;")
                        .append(rgb(theme.dark() ? "#11131a" : "#ffffff")).append("m ").append(text).append(' ');
                String next = i + 1 < parts.size() ? "\u001b[48;2;" + color(theme, parts.get(i + 1).tone()) + "m" : "\u001b[49m";
                out.append("\u001b[38;2;").append(tone).append('m').append(next).append(ARROW);
            } else {
                if (i > 0) out.append("  ");
                out.append("\u001b[").append(code(p.tone())).append('m').append(text).append(RESET);
            }
        }
        return out.append(RESET).toString();
    }

    /** Palettenfarben statt fester Werte: So faerben sich auch alte Zeilen beim Themenwechsel um. */
    private static int code(String tone) {
        return switch (tone) {
            case "success" -> 32;
            case "warning" -> 33;
            case "danger" -> 31;
            case "info" -> 34;
            case "accent2" -> 35;
            case "branch" -> 36;
            default -> 90;
        };
    }

    public static String hex(Theme t, String tone) {
        return "muted".equals(tone) ? t.ansi().get(8) : t.ansi().get(code(tone) - 30);
    }

    private static String color(Theme t, String tone) {
        return rgb(hex(t, tone));
    }

    private static String rgb(String hex) {
        Color c = Color.web(hex);
        return Math.round(c.getRed() * 255) + ";" + Math.round(c.getGreen() * 255) + ";" + Math.round(c.getBlue() * 255);
    }
}
