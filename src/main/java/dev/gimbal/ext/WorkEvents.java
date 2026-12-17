package dev.gimbal.ext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Sagt weiter, woran gerade gearbeitet wird: getippt, gebaut, getestet, committet. Der Companion hoert hier zu,
 * Erweiterungen koennen es auch. Alles laeuft auf dem JavaFX-Thread.
 */
public final class WorkEvents {
    public enum Task { BUILD, TEST, OTHER }

    /**
     * Ein Befehl im Terminal ist fertig.
     *
     * @param known  false, wenn die Shell kein Ergebnis meldet (cmd)
     * @param passed bestandene Tests, -1 = keine Angabe in der Ausgabe
     * @param away   der Befehl lief lang, und niemand schaut gerade auf dieses Terminal
     * @param show   holt das Terminal nach vorn
     */
    public record Finished(Task task, String command, boolean success, boolean known, long millis, int passed, int failed,
                           boolean away, Runnable show) {}

    public interface Listener {
        default void typed() {}

        default void started(Task task) {}

        default void finished(Finished f) {}

        default void committed() {}

        default void pushed() {}

        default void conflict(boolean open) {}

        default void searching(boolean on) {}
    }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    public Runnable add(Listener l) {
        listeners.add(l);
        return () -> listeners.remove(l);
    }

    public void tell(Consumer<Listener> event) {
        listeners.forEach(event);
    }
}
