package dev.gimbal.media;

import dev.gimbal.media.CutList.Piece;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Schneiden ohne Aufnahme: nur die Liste der Stuecke. */
class CutListTest {
    @Test
    void cutsAndKeeps() {
        CutList c = CutList.whole(100).without(20, 30);
        assertEquals(List.of(new Piece(0, 20), new Piece(30, 100)), c.pieces());
        assertEquals(90, c.length());
        assertEquals(List.of(20L), c.joints());
        assertEquals(19, c.source(19));
        assertEquals(30, c.source(20));
        assertEquals(100, c.source(90), "am Ende das Ende der Quelle");
        assertEquals(30, c.next(25), "herausgeschnitten: weiter beim naechsten Stueck");
        assertEquals(35, c.next(35));
        assertEquals(-1, c.next(100));
        assertEquals(20, c.position(25));
        assertEquals(25, c.position(35));
        assertEquals(90, c.position(100));
        assertEquals(List.of(new Piece(10, 20), new Piece(30, 40)), c.only(10, 30).pieces());
        assertEquals(List.of(new Piece(0, 100)), CutList.whole(100).without(50, 50).pieces(), "nichts geschnitten: ein Stueck");
        assertEquals(0, CutList.whole(100).without(0, 100).length());
        assertEquals(0, new CutList(List.of()).source(5));
    }

    /** Dasselbe wie Schneiden in einer echten Liste von Werten. */
    @Test
    void behavesLikeARealRecording() {
        Random random = new Random(3);
        for (int round = 0; round < 300; round++) {
            CutList c = CutList.whole(200);
            List<Long> real = new ArrayList<>();
            for (long i = 0; i < 200; i++) real.add(i);
            for (int k = 0; k < 8 && real.size() > 1; k++) {
                int from = random.nextInt(real.size());
                int to = from + random.nextInt(real.size() - from);
                if (random.nextInt(4) == 0) {
                    c = c.only(from, to);
                    real = new ArrayList<>(real.subList(from, to));
                } else {
                    c = c.without(from, to);
                    real.subList(from, to).clear();
                }
                assertEquals(real.size(), c.length());
                for (int i = 0; i < real.size(); i++) assertEquals(real.get(i), c.source(i));
            }
        }
    }
}
