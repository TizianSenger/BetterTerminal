package dev.gimbal.core;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Was Gimbal gerade von sich aus tut: eine Datei neu laden, einen Sprachserver starten, ein Programm uebersetzen.
 * Die Leiste unten zeigt es leise an, damit nichts heimlich passiert. Von jedem Thread aus aufrufbar; die Listen
 * aendern sich nur auf dem JavaFX-Thread.
 */
public final class Activity {
    /** So viele Eintraege merkt sich der Verlauf. */
    static final int KEEP = 60;

    /** Ein Eintrag; laeuft noch, solange {@code running} gilt. */
    public record Entry(long id, LocalTime started, String text, boolean running, boolean failed) {}

    /** Ein laufender Vorgang. Abschliessen mit {@link #done()} oder {@link #failed(String)}; mehrfach ist harmlos. */
    public final class Task {
        private final long id;
        private volatile boolean over;

        private Task(long id) {
            this.id = id;
        }

        /** Zwischenstand, etwa "Exporting film.mp4, 40 %". */
        public void progress(String text) {
            fx(() -> {
                if (over) return;
                for (int i = 0; i < recent.size(); i++) {
                    Entry e = recent.get(i);
                    if (e.id() != id) continue;
                    Entry now = new Entry(id, e.started(), text, true, false);
                    recent.set(i, now);
                    if (e.equals(latest.get())) latest.set(now);
                    return;
                }
            });
        }

        public void done() {
            finish(null, false);
        }

        /** @param text ersetzt den Text, etwa "Reloaded report.pdf" statt "Reloading report.pdf …" */
        public void done(String text) {
            finish(text, false);
        }

        public void failed(String text) {
            finish(text, true);
        }

        private void finish(String text, boolean failed) {
            if (over) return;
            over = true;
            fx(() -> replace(id, text, failed));
        }
    }

    private final ObservableList<Entry> recent = FXCollections.observableArrayList();
    private final ReadOnlyObjectWrapper<Entry> latest = new ReadOnlyObjectWrapper<>();
    private final List<Long> running = new ArrayList<>();
    private long next;

    /** Etwas, das sofort fertig ist, etwa "Reloaded report.pdf". */
    public void note(String text) {
        long id = nextId();
        fx(() -> add(new Entry(id, LocalTime.now(), text, false, false)));
    }

    /** Beginnt einen Vorgang, etwa "Starting Java language server …". */
    public Task start(String text) {
        long id = nextId();
        fx(() -> {
            running.add(id);
            add(new Entry(id, LocalTime.now(), text, true, false));
        });
        return new Task(id);
    }

    /** Neueste zuerst. */
    public ObservableList<Entry> recent() {
        return FXCollections.unmodifiableObservableList(recent);
    }

    /** Was die Leiste zeigt: ein laufender Vorgang, sonst das zuletzt Fertige. */
    public ReadOnlyObjectProperty<Entry> latestProperty() {
        return latest.getReadOnlyProperty();
    }

    private synchronized long nextId() {
        return ++next;
    }

    private void add(Entry e) {
        recent.add(0, e);
        if (recent.size() > KEEP) recent.remove(KEEP, recent.size());
        latest.set(e);
    }

    private void replace(long id, String text, boolean failed) {
        running.remove(id);
        for (int i = 0; i < recent.size(); i++) {
            Entry old = recent.get(i);
            if (old.id() != id) continue;
            Entry now = new Entry(id, old.started(), text == null ? old.text() : text, false, failed);
            recent.set(i, now);
            // Laeuft noch etwas anderes, bleibt das sichtbar; sonst das gerade Fertige
            latest.set(running.isEmpty() ? now : find(running.get(running.size() - 1)));
            return;
        }
    }

    private Entry find(long id) {
        return recent.stream().filter(e -> e.id() == id).findFirst().orElse(null);
    }

    private static void fx(Runnable r) {
        if (Platform.isFxApplicationThread()) r.run();
        else {
            try {
                Platform.runLater(r);
            } catch (IllegalStateException e) {
                r.run(); // ohne JavaFX, etwa in Tests der Kernklassen
            }
        }
    }
}
