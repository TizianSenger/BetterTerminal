package dev.gimbal.editor;

import dev.gimbal.Fx;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarkdownTest {
    /** MarkdownView laedt Steuerelemente von JavaFX; ohne gestartetes Toolkit hinge der Test von der Reihenfolge ab. */
    @BeforeAll
    static void toolkit() {
        Fx.start();
    }

    private static double[] widths(double[] min, double[] max, double available) {
        double[] w = MarkdownTable.widths(min, max, available);
        for (int i = 0; i < w.length; i++) assertTrue(w[i] >= min[i] - 0.01, "kein Wort zerrissen: " + Arrays.toString(w));
        return w;
    }

    @Test
    void tableTakesOnlyWhatItNeeds() {
        assertArrayEquals(new double[]{50, 80}, widths(new double[]{20, 30}, new double[]{50, 80}, 500));
    }

    @Test
    void shortColumnsStayWholeAndLongOnesShareTheRest() {
        double[] w = widths(new double[]{40, 60, 100, 100}, new double[]{40, 90, 2000, 500}, 800);
        assertEquals(40, w[0]);
        assertEquals(90, w[1]);
        assertTrue(w[2] > w[3], "mehr Text, mehr Platz");
        assertEquals(800, Arrays.stream(w).sum(), 0.01);
    }

    @Test
    void tooNarrowTableKeepsItsWords() {
        assertArrayEquals(new double[]{200, 300}, widths(new double[]{200, 300}, new double[]{900, 900}, 400), "dann wird geschoben");
        double[] w = widths(new double[]{300, 40}, new double[]{310, 4000}, 420);
        assertEquals(420, Arrays.stream(w).sum(), 0.01);
    }

    @Test
    void findsTheYamlHead() {
        assertEquals(3, MarkdownView.frontMatter(List.of("---", "title: A", "---", "# A")));
        assertEquals(0, MarkdownView.frontMatter(List.of("---", "Nur eine Linie", "---")));
        assertEquals(0, MarkdownView.frontMatter(List.of("---", "title: nie geschlossen", "Text")));
        assertEquals(0, MarkdownView.frontMatter(List.of("# A", "---", "b: c", "---")));
    }

    @Test
    void anchorsLikeGitHub() {
        assertEquals("1-plan-und-stand", MarkdownView.anchor("1. Plan und Stand"));
        assertEquals("git--mehr", MarkdownView.anchor("Git & mehr"));
    }
}
