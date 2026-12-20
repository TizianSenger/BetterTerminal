package dev.gimbal.editor;

import dev.gimbal.core.TextChange;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class LineDiffTest {
    /** Wendet die Aenderungen von hinten an, wie der Editor. */
    private static String apply(String old, List<TextChange> changes) {
        StringBuilder s = new StringBuilder(old);
        for (int k = changes.size() - 1; k >= 0; k--) s.replace(changes.get(k).start(), changes.get(k).end(), changes.get(k).text());
        return s.toString();
    }

    @Test
    void touchesOnlyTheChangedLines() {
        String old = "a\nb\nc\nd\ne\n";
        List<TextChange> c = LineDiff.changes(old, "A\nb\nc\nd\nE\n");
        assertEquals(List.of(new TextChange(0, 2, "A\n"), new TextChange(8, 10, "E\n")), c);
        assertEquals(List.of(), LineDiff.changes(old, old));
    }

    @Test
    void insertsAndRemovesLines() {
        assertEquals(List.of(new TextChange(2, 2, "neu\n")), LineDiff.changes("a\nb\n", "a\nneu\nb\n"));
        assertEquals(List.of(new TextChange(2, 4, "")), LineDiff.changes("a\nb\nc\n", "a\nc\n"));
        assertEquals(List.of(new TextChange(0, 0, "x")), LineDiff.changes("", "x"));
        assertEquals(List.of(new TextChange(0, 1, "a\n")), LineDiff.changes("a", "a\n"), "Umbruch am Ende");
    }

    @Test
    void movedLinesAndRepeatsStillGiveTheNewText() {
        Random random = new Random(7);
        String[] words = {"x\n", "y\n", "z\n", "\n", "w"};
        for (int run = 0; run < 2000; run++) {
            StringBuilder a = new StringBuilder();
            StringBuilder b = new StringBuilder();
            for (int k = random.nextInt(12); k > 0; k--) a.append(words[random.nextInt(4)]);
            for (int k = random.nextInt(12); k > 0; k--) b.append(words[random.nextInt(4)]);
            if (random.nextBoolean()) a.append(words[4]);
            if (random.nextBoolean()) b.append(words[4]);
            List<TextChange> c = LineDiff.changes(a.toString(), b.toString());
            assertEquals(b.toString(), apply(a.toString(), c), a + " -> " + b);
            for (int k = 1; k < c.size(); k++) assertTrue(c.get(k - 1).end() <= c.get(k).start(), "aufsteigend: " + c);
        }
    }

    @Test
    void hugeChangesBecomeOneBlock() {
        StringBuilder a = new StringBuilder("gleich\n");
        StringBuilder b = new StringBuilder("gleich\n");
        for (int k = 0; k < 2100; k++) {
            a.append("a").append(k).append('\n');
            b.append("b").append(k).append('\n');
        }
        a.append("ende\n");
        b.append("ende\n");
        List<TextChange> c = LineDiff.changes(a.toString(), b.toString());
        assertEquals(1, c.size());
        assertEquals(7, c.get(0).start());
        assertEquals(b.toString(), apply(a.toString(), c));
    }
}
