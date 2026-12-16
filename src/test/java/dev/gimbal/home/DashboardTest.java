package dev.gimbal.home;

import dev.gimbal.core.Settings.Tile;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DashboardTest {
    private final List<Tile> tiles = List.of(new Tile("a", 4, 2), new Tile("b", 2, 1), new Tile("c", 2, 3), new Tile("d", 1, 1), new Tile("e", 3, 2));

    @Test
    void neverOverlapsAtAnyWidth() {
        for (int columns = 1; columns <= 12; columns++) {
            List<Dashboard.Slot> slots = Dashboard.place(tiles, columns);
            assertEquals(tiles.size(), slots.size());
            Set<String> cells = new HashSet<>();
            for (Dashboard.Slot s : slots) {
                assertTrue(s.column() >= 0 && s.column() + s.width() <= columns, "passt in " + columns + " Spalten");
                for (int x = s.column(); x < s.column() + s.width(); x++) {
                    for (int y = s.row(); y < s.row() + s.height(); y++) assertTrue(cells.add(x + "," + y), "Überlappung bei " + columns);
                }
            }
        }
    }

    @Test
    void fillsGapsWithSmallTiles() {
        // b passt neben a, c darunter, d in die Luecke unter b
        List<Dashboard.Slot> s = Dashboard.place(tiles, 6);
        assertEquals(new Dashboard.Slot(4, 0, 2, 1), s.get(1));
        assertEquals(new Dashboard.Slot(4, 1, 2, 3), s.get(2));
        assertEquals(new Dashboard.Slot(0, 2, 1, 1), s.get(3));
    }

    @Test
    void columnsFollowWidth() {
        assertEquals(1, Dashboard.columnsFor(200));
        assertEquals(2, Dashboard.columnsFor(320));
        assertEquals(4, Dashboard.columnsFor(810), "fünf passen, aber die fünfte bliebe leer");
        assertEquals(12, Dashboard.columnsFor(5000));
    }
}
