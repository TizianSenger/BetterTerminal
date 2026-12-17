package dev.gimbal.companion;

import dev.gimbal.core.Settings;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents;
import javafx.application.Platform;

import javax.swing.SwingUtilities;
import java.awt.Point;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Verbindet den Roboter mit Gimbal: uebersetzt die Arbeit in seine Bewegungen und haelt ihn auf dem Stand der
 * Einstellungen. Methoden laufen auf dem JavaFX-Thread, die Figur selbst lebt im Swing-Thread.
 */
public final class Companion implements WorkEvents.Listener {
    /** Ab dieser Dauer ist auch ein gewoehnlicher Befehl eine Freude wert. */
    private static final long WORTH_A_SMILE_MS = 3000;

    private final AppContext app;
    private final Runnable stopListening;
    private final Runnable stopSettings;
    /** Nur im Swing-Thread. */
    private CompanionWindow figure;
    private SystemSense sense;
    private boolean visible;
    private int running;
    private long lastTyped;

    public Companion(AppContext app) {
        this.app = app;
        stopListening = app.work.add(this);
        stopSettings = app.settings.onChange(s -> apply());
        app.themes.currentProperty().addListener((o, a, b) -> apply());
        apply();
    }

    private void with(Consumer<CompanionWindow> action) {
        if (!visible) return;
        SwingUtilities.invokeLater(() -> {
            if (figure != null) action.accept(figure);
        });
    }

    private void apply() {
        Settings.Companion s = app.prefs().companion;
        if (!s.enabled) {
            close();
            return;
        }
        if (!visible) open(s);
        var color = CompanionColors.resolve(s.color, app.themes.current().accent());
        with(f -> f.setColor(color));
        CompanionMenu.Look look = CompanionMenu.Look.of(app.themes.current());
        String chosen = s.color;
        with(f -> f.setLook(look, chosen));
        with(f -> f.setManners(s.strolls, s.talks));
        int normal = s.size;
        Map<String, Integer> sizes = Map.copyOf(s.sizes);
        with(f -> f.setSizes(normal, sizes));
        boolean listen = s.headphones || s.hideInFullScreen;
        if (!listen && sense != null) {
            sense.stop();
            sense = null;
            with(f -> f.setMusic(false, 0));
            with(f -> f.setSuspended(false));
        }
        if (listen && sense == null) sense = new SystemSense(state -> Platform.runLater(() -> sensed(state)));
    }

    private void sensed(SystemSense.State state) {
        Settings.Companion s = app.prefs().companion;
        with(f -> f.setMusic(s.headphones && state.music(), state.level()));
        with(f -> f.setSuspended(s.hideInFullScreen && state.fullScreen()));
    }

    private void open(Settings.Companion s) {
        visible = true;
        Point at = s.x == null || s.y == null ? null : new Point(s.x, s.y);
        int normal = s.size;
        Map<String, Integer> sizes = Map.copyOf(s.sizes);
        SwingUtilities.invokeLater(() -> {
            figure = new CompanionWindow(new Wishes());
            figure.setSizes(normal, sizes);
            figure.show(at);
        });
    }

    private void close() {
        if (sense != null) sense.stop();
        sense = null;
        with(f -> {
            f.dispose();
            figure = null;
        });
        visible = false;
    }

    /** Beim Beenden von Gimbal. */
    public void stop() {
        stopListening.run();
        stopSettings.run();
        close();
    }

    /** Was der Nutzer ueber das Kontextmenue der Figur will. Kommt aus dem Swing-Thread. */
    private final class Wishes implements CompanionWindow.Host {
        @Override
        public void colorChosen(String color) {
            Platform.runLater(() -> app.settings.update(s -> s.companion.color = color));
        }

        @Override
        public void openSettings() {
            Platform.runLater(() -> {
                app.workspace().bringToFront(null);
                app.commands.run("companion.settings");
            });
        }

        @Override
        public void hidden() {
            Platform.runLater(() -> app.settings.update(s -> s.companion.enabled = false));
        }

        @Override
        public void resized(String monitor, int size) {
            Platform.runLater(() -> app.settings.updateQuietly(s -> s.companion.sizes.put(monitor, size)));
        }

        @Override
        public void settled(int x, int y) {
            Platform.runLater(() -> app.settings.updateQuietly(s -> {
                s.companion.x = x;
                s.companion.y = y;
            }));
        }
    }

    // ---------------------------------------------------------------- Was in Gimbal passiert

    @Override
    public void typed() {
        long now = System.currentTimeMillis();
        if (now - lastTyped < 1000) return;
        lastTyped = now;
        with(CompanionWindow::activity);
    }

    @Override
    public void started(WorkEvents.Task task) {
        if (task == WorkEvents.Task.OTHER) return;
        running++;
        with(task == WorkEvents.Task.TEST ? CompanionWindow::testStarted : CompanionWindow::buildStarted);
    }

    @Override
    public void finished(WorkEvents.Finished f) {
        boolean task = f.task() != WorkEvents.Task.OTHER;
        if (task) running = Math.max(0, running - 1);
        boolean more = running > 0; // in einem anderen Terminal laeuft noch etwas
        if (f.away()) {
            if (task && !more) with(CompanionWindow::rest);
            with(w -> w.commandFinished(Texts.shorten(f.command(), 40), f.success() || !f.known(), () -> Platform.runLater(f.show())));
        } else if (!task || more) {
            if (f.known() && (!f.success() || f.millis() >= WORTH_A_SMILE_MS)) with(w -> w.react(f.success()));
        } else if (!f.known()) {
            with(CompanionWindow::rest);
        } else if (f.task() == WorkEvents.Task.BUILD) {
            with(w -> w.buildFinished(f.success()));
        } else if (f.passed() + f.failed() > 0 && f.success() == (f.failed() == 0)) {
            with(w -> w.testProgress(f.passed(), f.failed(), f.passed() + f.failed()));
        } else {
            with(w -> w.testFinished(f.success())); // etwa ein Fehler beim Kompilieren der Tests
        }
    }

    @Override
    public void committed() { with(CompanionWindow::commit); }

    @Override
    public void pushed() { with(CompanionWindow::push); }

    @Override
    public void conflict(boolean open) { with(w -> w.conflict(open)); }

    @Override
    public void searching(boolean on) { with(w -> w.searching(on)); }
}
