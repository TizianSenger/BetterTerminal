package dev.gimbal.companion;

import dev.gimbal.Fx;
import dev.gimbal.companion.CompanionWindow.Monitor;
import dev.gimbal.companion.CompanionWindow.State;
import dev.gimbal.core.AppDirs;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents.Finished;
import dev.gimbal.ext.WorkEvents.Task;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Der Roboter im eigenen Fenster: Zustaende, Groesse je Monitor, Farben, An und Aus. */
class CompanionTest {
    @Test
    void comesBackWhenItsMonitorIsGone() {
        List<CompanionWindow.Monitor> monitors = CompanionWindow.monitors();
        java.awt.Rectangle free = monitors.get(0).free();
        assertNull(CompanionWindow.visibleSpot(monitors, free.x + 10, free.y + 10, 200), "steht gut");
        java.awt.Point back = CompanionWindow.visibleSpot(monitors, 90_000, 90_000, 200);
        assertTrue(monitors.stream().anyMatch(m -> m.free().contains(back.x, back.y, 200, 200)), "ganz zu sehen: " + back);
    }

    @BeforeAll
    static void screen() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Fx.start();
    }

    private static class Quiet implements CompanionWindow.Host {
        @Override
        public void colorChosen(String color) {}

        @Override
        public void openSettings() {}

        @Override
        public void hidden() {}

        @Override
        public void resized(String monitor, int size) {}

        @Override
        public void settled(int x, int y) {}
    }

    private static CompanionWindow open() throws Exception {
        AtomicReference<CompanionWindow> w = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            w.set(new CompanionWindow(new Quiet()));
            w.get().setManners(false, true);
            w.get().setMusic(false, 0);
            w.get().show(null);
        });
        return w.get();
    }

    private static int opaque(BufferedImage image) {
        int n = 0;
        for (int y = 0; y < image.getHeight(); y += 4) {
            for (int x = 0; x < image.getWidth(); x += 4) if (image.getRGB(x, y) >>> 24 > 200) n++;
        }
        return n;
    }

    @Test
    void showsWhatHappens() throws Exception {
        CompanionWindow w = open();
        try {
            Fx.await("Bild", 10, () -> w.picture() != null && opaque(w.picture()) > 200);
            w.buildStarted();
            Fx.await("baut", 3, () -> w.shown() == State.BUILD);
            w.buildFinished(false);
            Fx.await("erschrickt", 3, () -> w.shown() == State.ERROR);
            w.testStarted();
            Fx.await("testet", 3, () -> w.shown() == State.TEST);
            w.testProgress(9, 0, 9);
            Fx.await("freut sich", 5, () -> w.shown() == State.OK);
            w.commit();
            Fx.await("stempelt", 3, () -> w.shown() == State.COMMIT);
            w.setMusic(true, 0.5);
            Fx.await("Kopfhoerer", 3, w::wearsHeadphones);
            w.setMusic(false, 0);
            Fx.await("Kopfhoerer ab", 3, () -> !w.wearsHeadphones());
        } finally {
            w.dispose();
        }
    }

    @Test
    void comesOverWhenALongCommandIsDone() throws Exception {
        CompanionWindow w = open();
        AtomicInteger clicks = new AtomicInteger();
        try {
            w.commandFinished("mvn package", true, clicks::incrementAndGet);
            Fx.await("winkt", 15, () -> w.shown() == State.WAVE);
            w.setManners(false, false);
            w.commandFinished("mvn package", false, clicks::incrementAndGet);
            Fx.await("still: nur ein kurzer Schreck", 5, () -> w.shown() == State.ERROR);
            assertEquals(0, clicks.get(), "nur ein Klick holt das Terminal");
        } finally {
            w.dispose();
        }
    }

    @Test
    void hasItsOwnSizeOnEachMonitor() throws Exception {
        CompanionWindow w = open();
        try {
            Monitor main = CompanionWindow.monitors().get(0);
            w.setSizes(150, Map.of());
            Fx.await("normale Groesse", 3, () -> w.bounds().width == 150);
            int floor = w.bounds().y + w.bounds().height;
            w.setSizes(150, Map.of(main.key(), 300));
            Fx.await("eigene Groesse", 3, () -> w.bounds().width == 300 && w.bounds().height == 300);
            assertEquals(floor, w.bounds().y + w.bounds().height, 1, "bleibt auf dem Boden");
            w.setSizes(150, Map.of(main.key(), 9999));
            Fx.await("begrenzt", 3, () -> w.bounds().width == CompanionWindow.MAX_SIZE);
        } finally {
            w.dispose();
        }
    }

    @Test
    void menuChangesColorAndSize() throws Exception {
        CompanionWindow w = open();
        try {
            Fx.await("Bild", 10, () -> w.picture() != null);
            SwingUtilities.invokeAndWait(() -> {
                w.openMenu();
                JComponent menu = w.menu().content();
                int before = w.bounds().width;
                button(menu, "Larger").doClick(0);
                assertEquals(before + 20, w.bounds().width);
                button(menu, "Do not disturb").doClick(0);
                assertTrue(w.wearsHeadphones());
                button(menu, "Do not disturb").doClick(0);
                button(menu, "Mint").doClick(0);
                button(menu, "Show a move").doClick(0);
                picture(menu);
            });
            Fx.await("fuehrt vor", 3, () -> w.shown() == State.BUILD);
            SwingUtilities.invokeAndWait(() -> {
                button(w.menu().content(), "Hide").doClick(0);
                assertNull(w.menu(), "zu");
            });
            Fx.await("hoert wieder auf", 3, () -> w.shown() == State.IDLE);
        } finally {
            w.dispose();
        }
    }

    @Test
    void menuStaysOnTheMonitor() {
        Rectangle screen = new Rectangle(0, 0, 1920, 1040);
        Dimension menu = new Dimension(272, 260);
        assertTrue(CompanionMenu.place(new Rectangle(100, 840, 200, 200), menu, screen).x >= 280, "rechts daneben");
        assertTrue(CompanionMenu.place(new Rectangle(1700, 840, 200, 200), menu, screen).getMaxX() <= 1720, "kein Platz: links");
        assertTrue(CompanionMenu.place(new Rectangle(100, 0, 80, 80), menu, screen).y >= -12, "nicht oben hinaus");
    }

    private static AbstractButton button(Container in, String name) {
        for (Component c : in.getComponents()) {
            if (c instanceof AbstractButton b && name.equals(b.getAccessibleContext().getAccessibleName())) return b;
            if (c instanceof Container inner && button(inner, name) instanceof AbstractButton b) return b;
        }
        return null;
    }

    /** Mit -Dgimbal.menu=datei.png laesst sich das Menue ansehen. */
    private static void picture(JComponent menu) {
        String file = System.getProperty("gimbal.menu");
        if (file == null) return;
        BufferedImage image = new BufferedImage(menu.getWidth() * 2, menu.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.scale(2, 2);
        menu.paint(g);
        g.dispose();
        try {
            ImageIO.write(image, "png", new File(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void knowsWhichMonitorItIsOn() {
        Monitor left = new Monitor("a", "", new Rectangle(-1920, 0, 1920, 1040));
        Monitor main = new Monitor("b", "", new Rectangle(0, 0, 2560, 1400));
        List<Monitor> all = List.of(main, left);
        assertEquals(left, CompanionWindow.nearest(all, -5, 500));
        assertEquals(main, CompanionWindow.nearest(all, 5, 500));
        assertEquals(main, CompanionWindow.nearest(all, 9999, 9999), "ausserhalb: der naechste");
    }

    @Test
    void readsColors() {
        assertEquals(new Color(0x25c79b), CompanionColors.resolve("#25c79b", "#000000"));
        assertEquals(new Color(0x4fd1a5), CompanionColors.resolve(CompanionColors.THEME, "#4fd1a5"));
        assertEquals(new Color(0xff5a26), CompanionColors.resolve("quatsch", "#4fd1a5"));
        CompanionColors.PRESETS.values().forEach(c -> assertTrue(c.matches("#[0-9a-f]{6}"), c));
    }

    @Test
    void followsTheSettingsAndTheWork(@TempDir Path dir) throws Exception {
        AppContext app = new AppContext(new AppDirs(dir).ensure());
        Companion companion = Fx.get(() -> new Companion(app));
        assertEquals(0, windows(), "ab Werk aus");
        Fx.run(() -> app.settings.update(s -> {
            s.companion.enabled = true;
            s.companion.strolls = false;
            s.companion.headphones = false;
            s.companion.hideInFullScreen = false;
        }));
        Fx.await("da", 10, () -> windows() > 0);
        Fx.run(() -> {
            app.work.tell(l -> l.started(Task.BUILD));
            app.work.tell(l -> l.finished(new Finished(Task.BUILD, "mvn compile", true, true, 900, -1, -1, false, () -> { })));
            app.settings.update(s -> s.companion.color = "#2f80d8");
            app.settings.update(s -> s.companion.enabled = false);
        });
        Fx.await("weg", 10, () -> windows() == 0);
        Fx.run(companion::stop);
    }

    private static long windows() {
        return List.of(Window.getWindows()).stream().filter(Window::isShowing).count();
    }
}
