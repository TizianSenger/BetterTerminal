package dev.gimbal.media;

import java.util.ArrayList;
import java.util.List;

/**
 * Was von einer Aufnahme uebrig ist: Stuecke der Quelle, der Reihe nach. Schneiden aendert nur diese Liste, nie die
 * Aufnahme. Stellen "im Schnitt" zaehlen ohne Luecken ab 0, Stellen "in der Quelle" wie in der Datei. Die Einheit ist
 * egal, bei Ton sind es Abtastwerte.
 */
record CutList(List<Piece> pieces) {
    /** Ein Stueck der Quelle, to gehoert nicht mehr dazu. */
    record Piece(long from, long to) {
        long length() {
            return to - from;
        }
    }

    CutList {
        pieces = pieces.stream().filter(p -> p.length() > 0).toList();
    }

    static CutList whole(long length) {
        return new CutList(List.of(new Piece(0, length)));
    }

    /** Dieselben Stuecke in einer anderen Einheit, etwa Abtastwerte statt Millisekunden. */
    CutList scaled(double factor) {
        return new CutList(pieces.stream().map(p -> new Piece(Math.round(p.from * factor), Math.round(p.to * factor))).toList());
    }

    long length() {
        return pieces.stream().mapToLong(Piece::length).sum();
    }

    /** Ohne den Bereich [from, to) des Schnitts. */
    CutList without(long from, long to) {
        List<Piece> out = new ArrayList<>(only(0, from).pieces);
        out.addAll(only(to, length()).pieces);
        return new CutList(joined(out));
    }

    /** Nur der Bereich [from, to) des Schnitts. */
    CutList only(long from, long to) {
        List<Piece> out = new ArrayList<>();
        long at = 0;
        for (Piece p : pieces) {
            long a = Math.max(from, at);
            long b = Math.min(to, at + p.length());
            if (a < b) out.add(new Piece(p.from + a - at, p.from + b - at));
            at += p.length();
        }
        return new CutList(out);
    }

    /** Stuecke, die in der Quelle direkt aneinanderliegen, sind eins. */
    private static List<Piece> joined(List<Piece> pieces) {
        List<Piece> out = new ArrayList<>();
        for (Piece p : pieces) {
            int last = out.size() - 1;
            if (last >= 0 && out.get(last).to == p.from) out.set(last, new Piece(out.get(last).from, p.to));
            else out.add(p);
        }
        return out;
    }

    /** Stelle im Schnitt -> Stelle in der Quelle; am Ende das Ende des letzten Stuecks. */
    long source(long position) {
        long at = 0;
        for (Piece p : pieces) {
            if (position < at + p.length()) return p.from + Math.max(0, position - at);
            at += p.length();
        }
        return pieces.isEmpty() ? 0 : pieces.get(pieces.size() - 1).to;
    }

    /** Dieselbe Stelle der Quelle, wenn sie noch da ist, sonst der Anfang des naechsten Stuecks; -1 = danach kommt nichts mehr. */
    long next(long source) {
        for (Piece p : pieces) if (source < p.to) return Math.max(source, p.from);
        return -1;
    }

    /** Stelle in der Quelle -> Stelle im Schnitt; Herausgeschnittenes zaehlt zum naechsten Stueck. */
    long position(long source) {
        long at = 0;
        for (Piece p : pieces) {
            if (source < p.to) return at + Math.max(0, source - p.from);
            at += p.length();
        }
        return at;
    }

    /** Stellen im Schnitt, an denen etwas herausgeschnitten wurde. */
    List<Long> joints() {
        List<Long> out = new ArrayList<>();
        long at = 0;
        for (int i = 0; i < pieces.size() - 1; i++) {
            at += pieces.get(i).length();
            out.add(at);
        }
        return out;
    }
}
