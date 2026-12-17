package dev.gimbal.terminal;

import dev.gimbal.terminal.CommandBlocks.Block;
import dev.gimbal.terminal.CommandBlocks.State;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandBlocksTest {
    private final CommandBlocks blocks = new CommandBlocks();

    private void run(long prompt, long input, long next, String command, int exit) {
        blocks.started(prompt, (int) (input - prompt), input, "> " + command);
        blocks.finished(next, "> " + command, command, exit, true, Duration.ofMillis(1200));
    }

    @Test
    void knowsWhichRowsBelongToACommand() {
        run(0, 1, 5, "git log", 0);
        blocks.started(5, 1, 6, "> mvn te"); // dahinter stand noch ein Vorschlag der Shell
        assertTrue(blocks.running().isPresent());
        assertEquals("git log", blocks.at(4).orElseThrow().command());
        assertTrue(blocks.at(900).orElseThrow().running(), "ein laufender Block ist nach unten offen");
        Block failed = blocks.finished(40, "> mvn test", "mvn test", 1, true, Duration.ofSeconds(75)).orElseThrow();
        assertEquals(State.FAILED, failed.state());
        assertEquals(39, failed.last());
        assertTrue(blocks.at(40).isEmpty(), "der neue Prompt gehoert noch zu keinem Befehl");
        assertEquals("✗ exit 1 · 1 min 15 s", CommandBlocks.describe(failed, Duration.ZERO));
    }

    @Test
    void ignoresEmptyInputAndClearedScreens() {
        run(0, 1, 2, "", 0);
        run(2, 3, 0, "cls", 0);
        assertTrue(blocks.all().isEmpty());
        assertTrue(blocks.finished(9, "", "x", 0, true, Duration.ZERO).isEmpty(), "Ende ohne Anfang");
        blocks.started(50, 0, 10, "> x");
        assertEquals(10, blocks.all().get(0).first(), "unplausible Prompt-Zeile");
    }

    @Test
    void stepsThroughCommands() {
        run(0, 0, 3, "a", 0);
        run(3, 3, 6, "b", 0);
        Block b = blocks.step(null, -1).orElseThrow();
        assertEquals("b", b.command());
        Block a = blocks.step(b, -1).orElseThrow();
        assertEquals("a", a.command());
        assertEquals(a, blocks.step(a, -1).orElseThrow(), "oben ist Schluss");
        assertTrue(blocks.step(b, 1).isEmpty(), "unten geht es zurueck zum Prompt");
        assertTrue(blocks.step(null, 1).isEmpty());
    }

    @Test
    void dropsBlocksWhoseLinesAreGone() {
        run(0, 1, 5, "alt", 0);
        run(5, 6, 9, "weg", 0);
        run(9, 10, 12, "da", 0);
        blocks.verify(3, row -> row == 10 ? "> da" : "etwas anderes");
        assertEquals(List.of("da"), blocks.all().stream().map(Block::command).toList());
    }

    @Test
    void findsBlocksAgainAfterAResize() {
        run(0, 1, 4, "ls", 0);
        run(4, 5, 8, "ls", 0);
        run(8, 9, 12, "pwd", 0);
        // Schmaler: Ausgaben brechen um. Das erste "ls" ist oben schon aus dem Verlauf gefallen.
        List<String> lines = List.of("lange Ausgabe", "PS x", "> ls", "lange Ausgabe", "PS x", "> pwd", "x", "PS x", "> ");
        blocks.remap(lines, List.of(10L, 12L, 13L, 14L, 16L, 17L, 18L, 19L, 20L), 19);
        List<Block> found = blocks.all();
        assertEquals(List.of("ls", "pwd"), found.stream().map(Block::command).toList());
        assertEquals(12, found.get(0).first());
        assertEquals(15, found.get(0).last(), "bis vor den naechsten Prompt");
        assertEquals(18, found.get(1).last());
    }

    @Test
    void readsExitCodes() {
        assertEquals(State.OK, CommandBlocks.stateOf(0, true));
        assertEquals(State.STOPPED, CommandBlocks.stateOf(130, true));
        assertEquals(State.STOPPED, CommandBlocks.stateOf(-1073741510, true), "Strg+C unter Windows");
        assertEquals(State.UNKNOWN, CommandBlocks.stateOf(0, false), "cmd verraet nichts");
        assertEquals("340 ms", CommandBlocks.format(Duration.ofMillis(340)));
        assertEquals("1.2 s", CommandBlocks.format(Duration.ofMillis(1234)));
        assertEquals("1 h 5 min", CommandBlocks.format(Duration.ofMinutes(65)));
        Block running = new Block(0, 0, 0, 9, "", "", State.RUNNING, 0, Duration.ZERO);
        assertEquals("running · 0 s", CommandBlocks.describe(running, Duration.ofMillis(300)));
        assertEquals("running · 12 s", CommandBlocks.describe(running, Duration.ofMillis(12_700)));
    }
}
