package dev.gimbal;

import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.terminal.TerminalView;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BooleanSupplier;

/** Grundlage fuer automatische Rundgaenge durch die echte App: Schritte, Pruefungen, Tastatur, Bilder. */
abstract class Tour extends GimbalApp {
    private record Step(double seconds, BooleanSupplier until, String name, Runnable action) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private final Path out = Path.of(System.getProperty("tour.out"));
    protected Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        super.start(stage);
    }

    /** Aktion ausfuehren, feste Zeit warten, Bild machen. */
    protected void step(double seconds, String shot, Runnable action) {
        steps.add(new Step(seconds, null, shot, action));
    }

    /** Aktion ausfuehren und warten, bis die Bedingung gilt; sonst FEHLER. */
    protected void await(double maxSeconds, String what, BooleanSupplier until, Runnable action) {
        steps.add(new Step(maxSeconds, until, what, action));
    }

    protected void next() {
        Step s = steps.poll();
        if (s == null) {
            window.shutdown();
            Platform.exit();
            return;
        }
        try {
            s.action.run();
        } catch (RuntimeException e) {
            check(s.name + ": " + e, false);
            e.printStackTrace();
        }
        if (s.until != null) poll(s, System.nanoTime());
        else after(s.seconds, () -> {
            shoot(s.name);
            Platform.runLater(this::next);
        });
    }

    private void poll(Step s, long start) {
        double elapsed = (System.nanoTime() - start) / 1e9;
        boolean ok = s.until.getAsBoolean();
        if (!ok && elapsed < s.seconds) {
            after(0.1, () -> poll(s, start));
            return;
        }
        check(s.name + String.format(" (%.1f s)", elapsed), ok);
        shoot(s.name.replaceAll("[^\\p{L}\\p{N}]+", "-"));
        Platform.runLater(this::next);
    }

    protected static void after(double seconds, Runnable action) {
        PauseTransition wait = new PauseTransition(Duration.seconds(seconds));
        wait.setOnFinished(e -> action.run());
        wait.play();
    }

    private void shoot(String name) {
        try {
            Files.createDirectories(out);
            ImageIO.write(SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png", out.resolve(name + ".png").toFile());
            // Popups sind eigene Fenster
            for (Window w : Window.getWindows()) {
                if (w == stage || !w.isShowing() || w.getScene() == null || w.getWidth() < 30) continue;
                ImageIO.write(SwingFXUtils.fromFXImage(w.getScene().snapshot(null), null), "png", out.resolve(name + "-popup.png").toFile());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    protected static void check(String what, boolean ok) {
        System.out.println((ok ? "OK      " : "FEHLER  ") + what);
    }

    protected CodeArea area() {
        return (CodeArea) window.activeTabProperty().get().content().lookup(".code-area");
    }

    protected TerminalView view() {
        return ((TerminalTab) window.activeTabProperty().get()).view();
    }

    private Node target() {
        return window.activeTabProperty().get() instanceof TerminalTab ? view() : area();
    }

    protected void keys(String text) {
        for (char c : text.toCharArray()) {
            target().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
        }
    }

    protected void altGr(String c) {
        target().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Q, false, true, true, false));
        target().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, c, "", KeyCode.UNDEFINED, false, true, true, false));
    }

    protected void press(KeyCode code, boolean ctrl) {
        press(code, false, ctrl, false);
    }

    protected void press(KeyCode code, boolean shift, boolean ctrl, boolean alt) {
        target().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, ctrl, alt, false));
    }
}
