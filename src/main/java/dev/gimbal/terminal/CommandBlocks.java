package dev.gimbal.terminal;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.LongFunction;

/**
 * Merkt sich, welche Zeilen des Terminals zu welchem Befehl gehoeren. Die Shell bleibt dabei die echte Shell:
 * Beginn und Ende melden ihre Prompts, hier werden sie nur gebucht. Zeilen sind "absolute Zeilen" der
 * {@link TerminalView}. Nur auf dem JavaFX-Thread benutzen.
 */
final class CommandBlocks {
    private static final int MAX_BLOCKS = 2000;
    /** So viele Zeilen darf ein Prompt hoch sein; mehr heisst, dass zwischendurch der Bildschirm geleert wurde. */
    private static final int MAX_PROMPT_ROWS = 6;

    enum State { RUNNING, OK, FAILED, STOPPED, UNKNOWN }

    /**
     * @param first   erste Zeile des Prompts
     * @param above   Prompt-Zeilen ueber der Befehlszeile, Umbrueche nicht mitgezaehlt; gilt bei jeder Breite
     * @param input   Zeile, in der der Befehl steht
     * @param last    letzte Zeile der Ausgabe; solange der Befehl laeuft, offen
     * @param line    Text der Befehlszeile samt Prompt, um den Block nach einem Umbruch wiederzufinden
     * @param command der Befehl ohne Prompt
     */
    record Block(long first, int above, long input, long last, String line, String command, State state, int exitCode, Duration duration) {
        boolean contains(long row) {
            return row >= first && row <= last;
        }

        boolean running() {
            return state == State.RUNNING;
        }

        private Block movedTo(long newFirst, long newInput, long newLast) {
            return new Block(newFirst, above, newInput, newLast, line, command, state, exitCode, duration);
        }
    }

    private final List<Block> blocks = new ArrayList<>();

    /** Ob ein Prompt, der in dieser Zeile begann, wirklich zur Eingabe gehoert. Negativ = unbekannt. */
    static boolean plausiblePrompt(long promptRow, long inputRow) {
        return promptRow >= 0 && promptRow <= inputRow && inputRow - promptRow <= MAX_PROMPT_ROWS;
    }

    /**
     * @param promptRow Zeile, in der der Prompt begann; negativ = unbekannt
     * @param above     Prompt-Zeilen ueber der Befehlszeile
     */
    void started(long promptRow, int above, long inputRow, String line) {
        finishWithoutResult();
        boolean plausible = plausiblePrompt(promptRow, inputRow);
        blocks.add(new Block(plausible ? promptRow : inputRow, plausible ? above : 0, inputRow, Long.MAX_VALUE, line, "", State.RUNNING, 0, Duration.ZERO));
        if (blocks.size() > MAX_BLOCKS) blocks.remove(0);
    }

    /**
     * Der Befehl ist fertig, ab {@code nextPrompt} beginnt der naechste Prompt.
     *
     * @param exitKnown false bei cmd, das seinen Exit-Code nicht verraet
     */
    Optional<Block> finished(long nextPrompt, String line, String command, int exitCode, boolean exitKnown, Duration duration) {
        Block b = running().orElse(null);
        if (b == null) return Optional.empty();
        blocks.remove(b);
        // Leere Eingabe, oder der Befehl hat den Bildschirm geleert und damit seine eigenen Zeilen
        if (command.isBlank() || nextPrompt <= b.input) return Optional.empty();
        Block done = new Block(b.first, b.above, b.input, nextPrompt - 1, line, command, stateOf(exitCode, exitKnown), exitCode, duration);
        blocks.add(done);
        return Optional.of(done);
    }

    /** Die Befehlszeile des laufenden Blocks steht woanders als beim Start gedacht. */
    void correctInput(long inputRow, int above) {
        running().ifPresent(b -> blocks.set(blocks.size() - 1,
                new Block(b.first, above, inputRow, b.last, b.line, b.command, b.state, b.exitCode, b.duration)));
    }

    private void finishWithoutResult() {
        blocks.removeIf(Block::running);
    }

    static State stateOf(int exitCode, boolean known) {
        if (!known) return State.UNKNOWN;
        return switch (exitCode) {
            case 0 -> State.OK;
            case 130, 0xC000013A -> State.STOPPED; // Strg+C in Bash und unter Windows
            default -> State.FAILED;
        };
    }

    Optional<Block> running() {
        return blocks.isEmpty() || !last().running() ? Optional.empty() : Optional.of(last());
    }

    private Block last() {
        return blocks.get(blocks.size() - 1);
    }

    List<Block> all() {
        return List.copyOf(blocks);
    }

    Optional<Block> at(long row) {
        for (int i = blocks.size() - 1; i >= 0; i--) {
            if (blocks.get(i).contains(row)) return Optional.of(blocks.get(i));
        }
        return Optional.empty();
    }

    /** Der Block davor (-1) oder danach (+1); ohne Ausgangspunkt der letzte. Leer, wenn es dort nicht weitergeht. */
    Optional<Block> step(Block from, int by) {
        if (blocks.isEmpty()) return Optional.empty();
        int i = from == null ? -1 : blocks.indexOf(from);
        if (i < 0) return by < 0 ? Optional.of(last()) : Optional.empty();
        int target = i + by;
        return target >= blocks.size() ? Optional.empty() : Optional.of(blocks.get(Math.max(0, target)));
    }

    void clear() {
        blocks.clear();
    }

    /** Wirft Bloecke weg, deren Zeilen es nicht mehr gibt, etwa nach cls oder weil der Verlauf voll ist. */
    void verify(long firstRow, LongFunction<String> lineAt) {
        blocks.removeIf(b -> b.input < firstRow || !matches(b, lineAt.apply(b.input)));
    }

    /**
     * Nach einer neuen Breite liegen alle Zeilen woanders. Sucht die Befehlszeilen wieder, von unten nach oben, weil
     * oben Zeilen aus dem Verlauf gefallen sein koennen.
     *
     * @param lines alle Zeilen, Umbrueche zusammengefasst
     * @param rows  die absolute Zeile zu jedem Eintrag
     * @param end   erste Zeile des wartenden Prompts
     */
    void remap(List<String> lines, List<Long> rows, long end) {
        List<Block> moved = new ArrayList<>();
        long below = end;
        int i = lines.size() - 1;
        for (int n = blocks.size() - 1; n >= 0; n--) {
            Block b = blocks.get(n);
            int at = i;
            while (at >= 0 && !matches(b, lines.get(at))) at--;
            if (at < 0) continue;
            Block m = b.movedTo(rows.get(Math.max(0, at - b.above)), rows.get(at), b.running() ? Long.MAX_VALUE : Math.max(rows.get(at), below - 1));
            moved.add(0, m);
            below = m.first;
            i = at - 1;
        }
        blocks.clear();
        blocks.addAll(moved);
    }

    /** Waehrend der Befehl laeuft, ist nur der Anfang sicher: Vorschlaege der Shell hinter dem Cursor verschwinden noch. */
    private static boolean matches(Block b, String text) {
        return b.running() ? text.startsWith(b.line) : text.equals(b.line);
    }

    static String format(Duration d) {
        if (d.toMillis() < 1000) return d.toMillis() + " ms";
        if (d.toSeconds() < 60) return String.format(Locale.ROOT, "%.1f s", d.toMillis() / 1000.0);
        if (d.toMinutes() < 60) return d.toMinutes() + " min " + d.toSecondsPart() + " s";
        return d.toHours() + " h " + d.toMinutesPart() + " min";
    }

    /** Kurz, fuer den rechten Rand. */
    static String describe(Block b, Duration elapsed) {
        return switch (b.state) {
            case RUNNING -> "running · " + format(Duration.ofSeconds(elapsed.toSeconds())).replace("0 ms", "0 s").replace(".0 s", " s");
            case OK -> "✓ " + format(b.duration);
            case FAILED -> "✗ exit " + b.exitCode + " · " + format(b.duration);
            case STOPPED -> "stopped · " + format(b.duration);
            case UNKNOWN -> format(b.duration);
        };
    }
}
