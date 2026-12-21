package dev.gimbal.debug;

import dev.gimbal.debug.Values.Variable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Eine Verbindung zu einem Programm unter dem Debugger. Java spricht ueber JDI ({@link DebugSession}), alle anderen
 * Sprachen ueber das Debug Adapter Protocol ({@link DapSession}). Der {@link Debugger} kennt nur diese Schnittstelle.
 */
interface Backend {
    enum Step { OVER, INTO, OUT }

    /**
     * @param source bei Java der Pfad ab dem Paket ("demo/App.java"), sonst der volle Pfad mit "/"; leer = unbekannt
     * @param line   ab 1
     */
    record Frame(int index, String name, String source, int line) {}

    /** @param reason Ueberschrift, z. B. "Breakpoint" oder die Ausnahme */
    record Stop(String thread, String reason, List<Frame> frames) {
        static final String STEP = "Step";
        static final String BREAKPOINT = "Breakpoint";

        boolean step() {
            return STEP.equals(reason);
        }
    }

    interface Listener {
        void connected();

        void stopped(Stop stop);

        void resumed();

        /** @param reason leer = normal beendet */
        void ended(String reason);
    }

    /** Alle Haltepunkte, wie {@link Breakpoints} sie fuehrt: Zeile und Bedingung. Darf im Hintergrund Dateien lesen. */
    void updateBreakpoints(Map<Path, Map<Integer, String>> points);

    void resume();

    void pause();

    void step(Step step);

    /** Beendet ein selbst gestartetes Programm; ein fremdes laeuft ohne Debugger weiter. */
    void stop();

    /** Was im Aufruf {@code frame} sichtbar ist. */
    CompletableFuture<List<Variable>> variables(int frame);

    /** Inhalt eines aufklappbaren Werts. */
    CompletableFuture<List<Variable>> expand(Variable v);

    /** Wert eines Ausdrucks; leer, wenn er hier nichts bedeutet. */
    CompletableFuture<Optional<Variable>> evaluate(int frame, String expression);
}
