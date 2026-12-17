package dev.gimbal.home;

import dev.gimbal.core.Settings.Tile;
import dev.gimbal.home.Grid.Slot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GridTest {
    private static final List<Tile> LOOSE = List.of(new Tile("a", 4, 2), new Tile("b", 2, 1), new Tile("c", 2, 3), new Tile("d", 1, 1), new Tile("e", 3, 2));

    private static void assertTidy(List<Slot> slots, int columns, String what) {
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            assertTrue(s.column() >= 0 && s.row() >= 0 && s.column() + s.width() <= columns, what + ": passt nicht hinein " + s);
            for (int j = 0; j < i; j++) assertFalse(s.overlaps(slots.get(j)), what + ": " + s + " liegt auf " + slots.get(j));
        }
    }

    @Test
    void neverOverlapsAtAnyWidth() {
        for (int columns = 1; columns <= Grid.MAX_COLUMNS; columns++) {
            assertTidy(Grid.arrange(LOOSE, columns), columns, "ohne Platz, " + columns);
            assertTidy(Grid.arrange(Grid.standard(columns), columns), columns, "Standard, " + columns);
        }
    }

    @Test
    void looseTilesFillGaps() {
        // b passt neben a, c darunter, d in die Luecke unter a
        List<Slot> s = Grid.arrange(LOOSE, 6);
        assertEquals(new Slot(4, 0, 2, 1), s.get(1));
        assertEquals(new Slot(4, 1, 2, 3), s.get(2));
        assertEquals(new Slot(0, 2, 1, 1), s.get(3));
    }

    @Test
    void keepsPlacesAndGapsUnlessTooNarrow() {
        List<Tile> tiles = List.of(new Tile("unten", 2, 2, 4, 5), new Tile("oben", 2, 1, 0, 1), new Tile("neu", 2, 1));
        assertEquals(List.of(new Slot(4, 5, 2, 2), new Slot(0, 1, 2, 1), new Slot(0, 0, 2, 1)), Grid.arrange(tiles, 6));
        assertFalse(Grid.fits(tiles, 4));
        assertEquals(List.of(new Slot(2, 0, 2, 2), new Slot(0, 0, 2, 1), new Slot(0, 1, 2, 1)), Grid.arrange(tiles, 4), "umgebrochen von oben nach unten");
    }

    @Test
    void othersMakeRoomByTheShortestWay() {
        Slot weather = new Slot(0, 0, 4, 2);
        Slot projects = new Slot(0, 2, 4, 3);
        Slot files = new Slot(4, 2, 2, 3);
        List<Slot> start = List.of(weather, projects, files);
        assertEquals(List.of(weather.atRow(3), projects.atRow(0), files), Grid.put(start, 0, weather.atRow(3)), "tauschen");
        assertEquals(List.of(weather, projects.atRow(1), files).get(0), Grid.put(start, 1, projects.atRow(5)).get(0), "wer nicht im Weg ist, bleibt");
        Slot wider = new Slot(0, 0, 4, 3);
        assertEquals(List.of(wider, projects.atRow(3), files), Grid.put(start, 0, wider), "groesser ziehen schiebt nach unten");
    }

    @Test
    void anyMoveStaysTidy() {
        Random random = new Random(7);
        for (int round = 0; round < 3000; round++) {
            List<Tile> tiles = new ArrayList<>();
            for (int i = 0; i < 8; i++) tiles.add(new Tile("t" + i, 1 + random.nextInt(4), 1 + random.nextInt(3)));
            List<Slot> slots = Grid.arrange(tiles, 6);
            for (int step = 0; step < 4; step++) {
                int i = random.nextInt(8);
                int w = 1 + random.nextInt(4);
                slots = Grid.put(slots, i, new Slot(random.nextInt(7 - w), random.nextInt(9), w, 1 + random.nextInt(4)));
                assertTidy(slots, 6, "Runde " + round);
            }
        }
    }

    @Test
    void columnsFollowWidth() {
        assertEquals(1, Grid.columns(200, 0));
        assertEquals(2, Grid.columns(320, 0));
        assertEquals(4, Grid.columns(810, 0), "fünf passen, aber die fünfte bliebe leer");
        assertEquals(6, Grid.columns(810, 6), "schmalere Spalten statt Umbruch");
        assertEquals(4, Grid.columns(700, 6), "zu schmal: umbrechen");
        assertEquals(8, Grid.columns(5000, 0));
    }
}
