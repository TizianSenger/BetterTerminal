package dev.gimbal.media;

/** Das Aussehen eines Bildes oder Videos: ein Look, wie stark er wirkt, und darueber die eigenen Regler. */
record Style(Look look, double strength, Grade own) {
    /** Ein fertiges Aussehen mit Namen. @param custom vom Nutzer gespeichert, laesst sich loeschen */
    record Look(String name, Grade grade, boolean custom) {
        static final Look ORIGINAL = new Look("Original", Grade.NONE, false);
    }

    static final Style NONE = new Style(Look.ORIGINAL, 1, Grade.NONE);

    /** Beides zusammengerechnet. */
    Grade grade() {
        return look.grade().scaled(strength).plus(own);
    }

    Style with(Look next) {
        return new Style(next, 1, own);
    }

    Style strong(double factor) {
        return new Style(look, factor, own);
    }

    Style with(Grade next) {
        return new Style(look, strength, next);
    }

    Style with(Grade.Param p, double v) {
        return with(own.with(p, v));
    }
}
