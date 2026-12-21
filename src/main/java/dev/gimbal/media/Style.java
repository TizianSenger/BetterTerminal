package dev.gimbal.media;

import java.util.List;

/** Das Aussehen eines Bildes oder Videos: ein Look, wie stark er wirkt, darueber die eigenen Regler und die Bereiche. */
record Style(Look look, double strength, Grade own, List<Area> areas) {
    Style {
        areas = List.copyOf(areas);
    }

    /** Ein fertiges Aussehen mit Namen. @param mood Art des Looks, zum Filtern. @param custom vom Nutzer gespeichert, laesst sich loeschen */
    record Look(String name, String mood, Grade grade, boolean custom) {
        static final Look ORIGINAL = new Look("Original", "", Grade.NONE, false);
    }

    static final Style NONE = new Style(Look.ORIGINAL, 1, Grade.NONE, List.of());

    /** Beides zusammengerechnet. */
    Grade grade() {
        return look.grade().scaled(strength).plus(own);
    }

    Style with(Look next) {
        return new Style(next, 1, own, areas);
    }

    Style strong(double factor) {
        return new Style(look, factor, own, areas);
    }

    Style with(Grade next) {
        return new Style(look, strength, next, areas);
    }

    Style with(List<Area> next) {
        return new Style(look, strength, own, next);
    }

    /** True, wenn nichts zu tun ist. */
    boolean none() {
        return grade().none() && areas.stream().allMatch(a -> a.grade().none());
    }

    Style with(Grade.Param p, double v) {
        return with(own.with(p, v));
    }
}
