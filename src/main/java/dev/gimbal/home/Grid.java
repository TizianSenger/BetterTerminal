package dev.gimbal.home;

import dev.gimbal.core.Settings.Tile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Rechnet aus, wo die Widgets der Startseite stehen. Jedes hat seinen festen Platz, Luecken sind erlaubt. Nur wenn das
 * Fenster fuer die Anordnung zu schmal ist, wird sie fuer die Anzeige umgebrochen.
 */
final class Grid {
    static final double GAP = 10;
    static final int MAX_COLUMNS = 8;
    private static final double COLUMN = 150;
    /** So schmal duerfen Spalten werden, bevor umgebrochen wird. */
    private static final double NARROWEST = 120;

    record Slot(int column, int row, int width, int height) {
        boolean overlaps(Slot o) {
            return column < o.column + o.width && o.column < column + width && row < o.row + o.height && o.row < row + height;
        }

        Slot atRow(int r) { return new Slot(column, r, width, height); }

        int bottom() { return row + height; }
    }

    private Grid() {}

    static boolean placed(Tile t) { return t.column >= 0 && t.row >= 0; }

    /** Wie viele Spalten die festen Plaetze belegen. */
    static int needed(List<Tile> tiles) {
        return tiles.stream().filter(Grid::placed).mapToInt(t -> t.column + t.width).max().orElse(0);
    }

    static boolean fits(List<Tile> tiles, int columns) { return needed(tiles) <= columns; }

    /**
     * Ab zwei Spalten immer gerade: Die meisten Widgets sind zwei oder vier breit, eine einzelne bliebe leer.
     *
     * @param needed so viele braucht die Anordnung; dafuer werden die Spalten notfalls etwas schmaler
     */
    static int columns(double width, int needed) {
        int fit = Math.max(1, Math.min(MAX_COLUMNS, (int) ((width + GAP) / (COLUMN + GAP))));
        int even = fit > 1 ? fit - fit % 2 : fit;
        int wanted = Math.min(MAX_COLUMNS, needed + needed % 2);
        return wanted > even && wanted * (NARROWEST + GAP) - GAP <= width ? wanted : even;
    }

    /** Anordnung, solange der Nutzer nichts geaendert hat: oben Wetter und Uhr, darunter Projekte und Dateien. */
    static List<Tile> standard(int columns) {
        boolean wide = columns >= 8;
        List<Tile> tiles = new ArrayList<>(List.of(
                new Tile("weather", 4, 2, 0, 0), new Tile("clock", 2, 2, 4, 0),
                new Tile("projects", 4, 3, 0, 2), new Tile("files", 2, 3, 4, 2)));
        tiles.addAll(wide
                ? List.of(new Tile("calendar", 2, 2, 6, 0), new Tile("todo", 2, 3, 6, 2), new Tile("hours", 4, 2, 0, 5),
                        new Tile("notes", 2, 2, 4, 5), new Tile("system", 2, 2, 6, 5))
                : List.of(new Tile("todo", 2, 2, 0, 5), new Tile("notes", 2, 2, 2, 5), new Tile("system", 2, 2, 4, 5),
                        new Tile("hours", 4, 2, 0, 7), new Tile("calendar", 2, 2, 4, 7)));
        return tiles;
    }

    /** Platz jedes Widgets, in der Reihenfolge der Liste. Wer noch keinen hat, kommt an die erste freie Stelle. */
    static List<Slot> arrange(List<Tile> tiles, int columns) {
        boolean fits = fits(tiles, columns);
        Slot[] out = new Slot[tiles.size()];
        List<Slot> used = new ArrayList<>();
        for (int i : readingOrder(tiles)) {
            Tile t = tiles.get(i);
            int w = Math.max(1, Math.min(t.width, columns));
            int h = Math.max(1, t.height);
            Slot s = fits && placed(t) ? down(new Slot(t.column, t.row, w, h), used) : firstFree(w, h, columns, used);
            out[i] = s;
            used.add(s);
        }
        return List.of(out);
    }

    /** Von links oben nach rechts unten; Widgets ohne Platz zuletzt. */
    private static List<Integer> readingOrder(List<Tile> tiles) {
        return IntStream.range(0, tiles.size()).boxed().sorted(Comparator
                .comparingInt((Integer i) -> placed(tiles.get(i)) ? tiles.get(i).row : Integer.MAX_VALUE)
                .thenComparingInt(i -> tiles.get(i).column)).toList();
    }

    private static Slot firstFree(int w, int h, int columns, List<Slot> used) {
        for (int row = 0; ; row++) {
            for (int col = 0; col + w <= columns; col++) {
                Slot s = new Slot(col, row, w, h);
                if (free(s, used)) return s;
            }
        }
    }

    private static boolean free(Slot s, List<Slot> used) {
        return used.stream().noneMatch(s::overlaps);
    }

    private static Slot down(Slot s, List<Slot> used) {
        Slot at = s;
        while (!free(at, used)) at = at.atRow(at.row + 1);
        return at;
    }

    /**
     * Setzt ein Widget auf einen Platz, die anderen machen ihn frei: nach oben, wenn dort naeher Platz ist, sonst nach
     * unten. Wer nicht im Weg ist, bleibt stehen.
     *
     * @param index das Widget in der Liste
     */
    static List<Slot> put(List<Slot> slots, int index, Slot target) {
        Slot[] out = slots.toArray(Slot[]::new);
        out[index] = target;
        List<Slot> used = new ArrayList<>(List.of(target));
        List<Integer> others = IntStream.range(0, out.length).filter(i -> i != index).boxed()
                .sorted(Comparator.comparingInt((Integer i) -> slots.get(i).row).thenComparingInt(i -> slots.get(i).column)).toList();
        List<Slot> blocked = new ArrayList<>(List.of(target));
        others.forEach(i -> blocked.add(slots.get(i)));
        for (int i : others) {
            Slot own = slots.get(i);
            Slot below = down(own, used);
            if (own.overlaps(target)) {
                blocked.remove(own);
                Slot above = own;
                while (above.row > 0 && !free(above, blocked)) above = above.atRow(above.row - 1);
                if (free(above, blocked) && own.row - above.row <= below.row - own.row) below = above;
            }
            blocked.add(below);
            out[i] = below;
            used.add(below);
        }
        return List.of(out);
    }
}
