package dev.gimbal.companion;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.lang.management.ManagementFactory;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Der Gimbal-Roboter in seinem eigenen kleinen Fenster, immer im Vordergrund und auf jedem Monitor zu Hause.
 * Im Swing-Thread erzeugen; alle anderen public-Methoden duerfen aus jedem Thread kommen.
 */
final class CompanionWindow {

    /** Was er zeigt. Die ersten sechs sind Tätigkeiten und bleiben, der Rest sind kurze Gesten. */
    public enum State { IDLE, BUILD, TEST, SEARCH, DEBUG, CONFLICT, SLEEP, OK, ERROR, WAVE, COMMIT, PUSH, ROLL, DIZZY, YAWN }

    /** Was er dem Rest der App zu sagen hat. Laeuft im Swing-Thread. */
    interface Host {
        void colorChosen(String preset);

        void openSettings();

        void hidden();

        /** Mit dem Mausrad auf diesem Monitor eingestellt. */
        void resized(String monitor, int size);

        /** Er steht jetzt hier und bleibt erst einmal. */
        void settled(int x, int y);
    }

    private static final long SLEEP_AFTER_MS = 5 * 60_000;
    private static final long YAWN_EVERY_MS = 3 * 60_000;
    private static final double STROLL_MIN_S = 70;
    private static final double STROLL_MAX_S = 200;
    private static final boolean LINUX = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux");
    private static final double FAST = 1400; // px/s: ab hier wird ihm beim Werfen schwindelig

    /** onClick = null: nur Geplauder, darf von echten Meldungen verdrängt werden. */
    private record Notice(String text, Runnable onClick, boolean success) { }

    private static final int MAX_WAITING = 5;
    static final int MIN_SIZE = 80;
    static final int MAX_SIZE = 420;

    /**
     * Ein angeschlossener Monitor.
     *
     * @param key  erkennt ihn beim naechsten Mal wieder
     * @param free Flaeche ohne Taskleiste
     */
    record Monitor(String key, String name, Rectangle free) {}

    private int size = 200;
    private int normalSize = 200;
    private Map<String, Integer> sizes = Map.of();
    private final JWindow window = new JWindow();
    private final JWindow bubble = new JWindow();
    private final JLabel bubbleText = new JLabel();
    private final Timer timer = new Timer(33, e -> tick());
    private final ExecutorService painter = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gimbal-companion");
        t.setDaemon(true);
        return t;
    });

    // Ab hier nur im Swing-Thread benutzen.
    private State activity = State.IDLE;       // was gerade dauerhaft passiert
    private State gesture;                     // kurze Geste darüber, null = keine
    private double gestureLeft;                // Sekunden, bis die Geste endet
    private State shown = State.IDLE;
    private double stateTime;
    private double progress = Double.NaN;
    private double spin;
    private double cpu = .3;
    private double cpuClock;
    private int pass;
    private int fail;
    private int total;
    private boolean focusMode;
    private boolean sleepCapAlways;
    private boolean rendering;
    private final Deque<Notice> waiting = new ArrayDeque<>();
    private Notice notice;
    private double noticeLeft;
    private long lastActivity = System.currentTimeMillis();
    private long lastYawn = lastActivity;
    private boolean bedtimeSaid;
    private double lookX;
    private double lookY;
    private boolean looking;
    private long lastTick;
    private Color color = new Color(0xff5a26);
    private CompanionMenu menu;
    private CompanionMenu.Look look = CompanionMenu.Look.PLAIN;
    private String colorName = CompanionColors.STANDARD;
    private boolean music;
    private double level;
    private boolean strolls = true;
    private boolean talks = true;
    private boolean suspended;
    private double sizeClock;
    private double untilStroll = STROLL_MIN_S;
    private final Host host;
    private FigureRenderer renderer;
    private FigureRenderer.Frame frame;
    private BufferedImage image;
    // Bewegung
    private double posX;
    private double posY;
    private double velX;
    private double velY;
    private double wheel;
    private double targetX;
    private double targetY;
    private boolean flying;
    private boolean rolling;
    private boolean flungHard;
    private int dir = 1;
    private Runnable onArrive;
    private Point grab;
    private final Deque<double[]> drag = new ArrayDeque<>();

    CompanionWindow(Host host) {
        this.host = host;
        JComponent view = new JComponent() {
            @Override protected void paintComponent(Graphics g) { paintFigure((Graphics2D) g); }
        };
        window.setContentPane(view);
        overlay(window);
        window.setSize(size, size);
        view.addMouseWheelListener(e -> {
            if (flying || rolling) return;
            sizeHere(size - (int) Math.signum(e.getPreciseWheelRotation()) * 12);
            if (menu != null) menu.refresh();
        });
        buildBubble();
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                closeMenu();
                if (popup(e) || !SwingUtilities.isLeftMouseButton(e)) return;
                grab = e.getPoint();
                drag.clear();
                flying = rolling = false;
                if (gesture == State.ROLL) endGesture();
                Runnable a = onArrive; // unterwegs aufgehalten: Meldung sofort zeigen
                onArrive = null;
                if (a != null) a.run();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (grab == null) return;
                Point p = e.getLocationOnScreen();
                moveTo(p.x - grab.x, p.y - grab.y);
                drag.addLast(new double[]{System.nanoTime() / 1e9, p.x, p.y});
                while (drag.size() > 12) drag.removeFirst();
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (popup(e)) return;
                if (grab != null) fling();
                grab = null;
                if (!flying) host.settled((int) posX, (int) posY);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (notice != null) clickNotice(); else { touch(); gesture(State.OK, 2); }
            }
        };
        view.addMouseListener(m);
        view.addMouseMotionListener(m);
    }

    // ---------------------------------------------------------------- Fenster

    /** @param at letzter Platz; null oder nicht mehr auf einem Bildschirm = unten rechts auf dem Hauptbildschirm */
    public void show(Point at) {
        onEdt(() -> {
            if (window.isVisible()) return;
            List<Monitor> monitors = monitors();
            Monitor home = monitors.get(0);
            boolean known = at != null && monitors.stream().anyMatch(m -> m.free.contains(at.x + size / 2, at.y + size / 2));
            if (known) {
                moveTo(at.x, at.y);
                resize(sizeOn(monitor()));
            } else {
                resize(sizeOn(home));
                moveTo(home.free.x + home.free.width - size - 24, ground(home));
            }
            window.setVisible(!suspended);
            lastTick = System.nanoTime();
            timer.start();
        });
    }

    /** @param perMonitor Groessen einzelner Monitore, sonst gilt normal */
    public void setSizes(int normal, Map<String, Integer> perMonitor) {
        Map<String, Integer> copy = Map.copyOf(perMonitor);
        onEdt(() -> {
            normalSize = normal;
            sizes = copy;
            resize(sizeOn(monitor()));
        });
    }

    private static int clampSize(int wanted) {
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, wanted));
    }

    /** Neue Groesse fuer den Monitor, auf dem er steht. */
    private void sizeHere(int pixels) {
        Monitor here = monitor();
        int wanted = clampSize(pixels);
        Map<String, Integer> changed = new HashMap<>(sizes);
        changed.put(here.key, wanted);
        sizes = changed;
        resize(wanted);
        touch();
        host.resized(here.key, wanted);
    }

    private int sizeOn(Monitor m) {
        return clampSize(sizes.getOrDefault(m.key, normalSize));
    }

    /** Waechst und schrumpft, ohne den Boden unter den Reifen zu verlieren. */
    private void resize(int wanted) {
        if (wanted == size) return;
        if (grab != null) grab = new Point(grab.x * wanted / size, grab.y * wanted / size);
        posX += (size - wanted) / 2.0;
        posY += size - wanted;
        size = wanted;
        window.setBounds((int) Math.round(posX), (int) Math.round(posY), size, size); // in einem Schritt, sonst zuckt er
        if (bubble.isVisible()) placeBubble();
    }

    /** Solange ein Spiel oder eine Praesentation den Bildschirm fuellt, macht er sich unsichtbar. */
    public void setSuspended(boolean on) {
        onEdt(() -> {
            if (suspended == on) return;
            suspended = on;
            if (on) bubble.setVisible(false);
            if (on) closeMenu();
            if (!timer.isRunning()) return;
            window.setVisible(!on);
            if (!on && notice != null) bubble.setVisible(true);
        });
    }

    public void hide() {
        onEdt(() -> { timer.stop(); closeMenu(); bubble.setVisible(false); window.setVisible(false); });
    }

    /** Beim Beenden der IDE aufrufen. */
    public void dispose() {
        onEdt(() -> { timer.stop(); closeMenu(); bubble.dispose(); window.dispose(); painter.shutdown(); });
    }

    // ---------------------------------------------------------------- Ereignisse aus der IDE

    /** Bei jedem Tastendruck in Editor oder Terminal aufrufen: hält ihn wach. */
    public void activity() { onEdt(this::touch); }

    public void testStarted() {
        onEdt(() -> {
            pass = 0;
            fail = 0;
            total = 0;
            begin(State.TEST);
        });
    }

    public void testFinished(boolean success) { onEdt(() -> finish(State.TEST, success)); }

    /** Nichts mehr zu tun, ohne Freude oder Schreck. */
    public void rest() {
        onEdt(() -> {
            if (activity == State.BUILD || activity == State.TEST) activity = State.IDLE;
        });
    }

    public void buildStarted() { onEdt(() -> { progress = Double.NaN; spin = 0; begin(State.BUILD); }); }

    /** Echter Fortschritt, 0 bis 1. Ohne Aufruf läuft der Balken als Schleife. */
    public void buildProgress(double p) { onEdt(() -> progress = Math.max(0, Math.min(1, p))); }

    public void buildFinished(boolean success) { onEdt(() -> finish(State.BUILD, success)); }

    /** Der Reifen füllt sich grün für bestandene und rot für fehlgeschlagene Tests. Endet von selbst. */
    public void testProgress(int passed, int failed, int all) {
        onEdt(() -> {
            pass = passed; fail = failed; total = all;
            if (activity != State.TEST) begin(State.TEST);
            if (all > 0 && passed + failed >= all) {
                Timer t = new Timer(1800, e -> finish(State.TEST, fail == 0)); // Ergebnis kurz stehen lassen
                t.setRepeats(false);
                t.start();
            }
        });
    }

    public void commit() { onEdt(() -> { touch(); gesture(State.COMMIT, 2); }); }
    public void push() { onEdt(() -> { touch(); gesture(State.PUSH, 1.7); }); }
    public void conflict(boolean active) { toggle(State.CONFLICT, active); }
    public void searching(boolean active) { toggle(State.SEARCH, active); }
    public void debugging(boolean active) { toggle(State.DEBUG, active); }

    /** Ein langer Befehl ist fertig, und niemand schaut hin: Er rollt zur Maus und winkt. Ein Klick fuehrt onClick aus. */
    public void commandFinished(String label, boolean success, Runnable onClick) {
        onEdt(() -> {
            Notice n = new Notice(label + (success ? " is done" : " failed"), onClick, success);
            boolean busy = onArrive != null || notice != null && notice.onClick != null;
            if (focusMode || busy || suspended) { // im Vollbild saehe sie niemand
                if (waiting.size() >= MAX_WAITING) waiting.removeFirst();
                waiting.addLast(n);
            } else if (talks) {
                hideBubble();
                announce(n);
            } else {
                react(success);
            }
        });
    }

    /** Kurze Freude oder kurzer Schreck, ohne Meldung. */
    public void react(boolean success) {
        onEdt(() -> {
            touch();
            gesture(success ? State.OK : State.ERROR, 2);
        });
    }

    /** Sprechblase mit eigenem Text. Im Fokusmodus wartet sie, bis er endet. */
    public void say(String text) {
        onEdt(() -> {
            if (!talks) return;
            Notice n = new Notice(text, null, true);
            if (focusMode || notice != null) waiting.addLast(n); else showBubble(n, 8);
        });
    }

    /** Kopfhörer auf: keine Sprechblasen, kein Rollen. Meldungen kommen danach. */
    public void setFocusMode(boolean on) {
        onEdt(() -> {
            focusMode = on;
            if (on && notice != null) { waiting.addFirst(notice); hideBubble(); }
            if (!on && onArrive == null) nextNotice();
        });
    }

    public void setColor(Color c) { Objects.requireNonNull(c); onEdt(() -> color = c); }

    /** Farben des Menues. @param chosen gewaehlte Gehaeusefarbe, wie sie in den Einstellungen steht */
    public void setLook(CompanionMenu.Look colors, String chosen) {
        onEdt(() -> {
            look = colors;
            colorName = chosen;
            if (menu != null) menu.refresh();
        });
    }

    /** Kopfhoerer auf und mitwippen. @param loudness 0 bis 1 */
    public void setMusic(boolean on, double loudness) {
        onEdt(() -> {
            if (on && !music) touch();
            music = on;
            level += (loudness - level) * .5;
        });
    }

    /** Ob er ab und zu spazieren rollt und ob er spricht. */
    public void setManners(boolean stroll, boolean talk) {
        onEdt(() -> {
            strolls = stroll;
            talks = talk;
            if (!talk) waiting.clear();
            if (!talk && notice != null) hideBubble();
        });
    }

    State shown() { return shown; }
    boolean wearsHeadphones() { return focusMode || music; }
    Rectangle bounds() { return window.getBounds(); }
    BufferedImage picture() { return image; }

    /** Schlafmütze auch tagsüber. Nachts (23 bis 5 Uhr) trägt er sie immer. */
    public void setSleepCap(boolean on) { onEdt(() -> sleepCapAlways = on); }

    /** Zeigt einen Zustand direkt, zum Ausprobieren. */
    public void setState(State s) {
        onEdt(() -> {
            lastActivity = System.currentTimeMillis();
            switch (s) {
                case IDLE -> { gesture = null; activity = State.IDLE; }
                case BUILD -> { progress = Double.NaN; begin(s); }
                case TEST -> { pass = 30; fail = 4; total = 48; begin(s); }
                case SEARCH, DEBUG, CONFLICT -> begin(s);
                case SLEEP -> { gesture = null; activity = s; }
                case ROLL -> stroll();
                default -> gesture(s, s == State.OK || s == State.ERROR ? 4 : loopOf(s));
            }
        });
    }

    // ---------------------------------------------------------------- Verhalten

    private void begin(State s) { touch(); gesture = null; activity = s; }

    private void toggle(State s, boolean on) {
        onEdt(() -> { if (on) begin(s); else if (activity == s) { touch(); activity = State.IDLE; } });
    }

    private void finish(State s, boolean success) {
        if (activity != s) return;
        touch();
        activity = State.IDLE;
        gesture(success ? State.OK : State.ERROR, 4);
    }

    private void gesture(State s, double seconds) {
        if (gesture == s) stateTime = 0;
        gesture = s;
        gestureLeft = seconds;
    }

    private void endGesture() { gesture = null; }

    private void touch() {
        lastActivity = System.currentTimeMillis();
        if (activity == State.SLEEP) activity = State.IDLE;
    }

    private static double loopOf(State s) { return FigurePose.State.valueOf(s.name()).loop; }

    /** Rollt an eine zufaellige Stelle, bei mehreren Monitoren auch auf einen anderen. */
    private void stroll() {
        List<Monitor> all = monitors();
        Monitor m = all.get(ThreadLocalRandom.current().nextInt(all.size()));
        rollTo(m.free.x + ThreadLocalRandom.current().nextDouble() * Math.max(1, m.free.width - sizeOn(m)), ground(m), null);
    }

    private static boolean night() { int h = LocalTime.now().getHour(); return h >= 23 || h < 5; }

    private void announce(Notice n) {
        touch();
        Point mouse = mouse();
        Monitor here = monitor();
        Monitor there = mouse == null ? here : nearest(monitors(), mouse.x, mouse.y);
        Runnable arrived = () -> {
            showBubble(n, 30);
            gesture(n.success ? State.WAVE : State.ERROR, 30);
        };
        double x = mouse == null ? posX : Math.max(there.free.x, Math.min(there.free.x + there.free.width - size, mouse.x - size / 2.0));
        double y = there.equals(here) ? posY : ground(there);
        if (Math.abs(x - posX) > size) rollTo(x, y, arrived);
        else arrived.run();
    }

    private void nextNotice() {
        if (!focusMode && !suspended && notice == null && !waiting.isEmpty()) {
            Notice n = waiting.removeFirst();
            if (n.onClick == null) showBubble(n, 8);
            else announce(n);
        }
    }

    private void clickNotice() {
        Runnable r = notice.onClick;
        hideBubble();
        touch();
        gesture(State.OK, 2);
        if (r != null) r.run();
    }

    // ---------------------------------------------------------------- Takt

    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(.1, (now - lastTick) / 1e9);
        lastTick = now;
        long ms = System.currentTimeMillis();

        if (gesture != null && gesture != State.ROLL && (gestureLeft -= dt) <= 0) endGesture();
        if (notice != null && (noticeLeft -= dt) <= 0) { hideBubble(); if (gesture == State.WAVE) endGesture(); }
        if (notice == null && onArrive == null && !waiting.isEmpty() && gesture == null) nextNotice();
        if (activity == State.IDLE && gesture == null && grab == null && menu == null && !focusMode && !music) {
            if (strolls && notice == null && !suspended && (untilStroll -= dt) <= 0) {
                untilStroll = STROLL_MIN_S + ThreadLocalRandom.current().nextDouble() * (STROLL_MAX_S - STROLL_MIN_S);
                // Wer irgendwo abgesetzt wurde, bleibt dort; nur am Boden wird spaziert
                if (posY >= ground(monitor()) - 4) stroll();
            } else if (ms - lastActivity > SLEEP_AFTER_MS) {
                activity = State.SLEEP;
            } else if (night()) {
                if (ms - lastYawn > YAWN_EVERY_MS) { lastYawn = ms; gesture(State.YAWN, 4); }
                if (!bedtimeSaid && talks && notice == null && LocalTime.now().getHour() < 5) {
                    bedtimeSaid = true;
                    int h = LocalTime.now().getHour();
                    showBubble(new Notice(h == 0 ? "Past midnight. Time for bed?" : "It's " + h + " a.m. Time for bed?", null, true), 10);
                }
            } else {
                bedtimeSaid = false;
            }
        }
        move(dt);
        if ((sizeClock += dt) > .2) {
            sizeClock = 0;
            resize(sizeOn(monitor())); // auf einem anderen Monitor gilt vielleicht eine andere Groesse
            if (grab == null && !flying && !rolling) comeBack();
        }

        State s = gesture != null ? gesture : activity;
        if (s != shown) { shown = s; stateTime = 0; } else stateTime += dt;
        if (s == State.BUILD) {
            if ((cpuClock += dt) > 1) { cpuClock = 0; readCpu(); }
            spin += dt * Math.PI * (.35 + 1.5 * cpu); // mehr Last, schnellere Ringe
        }
        lookAtMouse(dt);
        timer.setDelay(flying || rolling || grab != null ? 16 : s == State.SLEEP ? 125 : s == State.IDLE ? (looking || music ? 50 : 100) : 40);
        if (!suspended) draw(dt);
    }

    private void readCpu() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            double load = os.getCpuLoad();
            if (load >= 0) cpu = cpu * .4 + load * .6;
        }
    }

    private static Point mouse() {
        PointerInfo p = MouseInfo.getPointerInfo();
        return p == null ? null : p.getLocation();
    }

    private void lookAtMouse(double dt) {
        Point m = mouse();
        double tx = 0;
        double ty = 0;
        if (m != null && shown != State.SLEEP) {
            tx = Math.max(-1, Math.min(1, (m.x - posX - size / 2.0) / 450));
            ty = Math.max(-1, Math.min(1, (m.y - posY - size / 2.0) / 350));
        }
        looking = Math.abs(tx - lookX) + Math.abs(ty - lookY) > .02;
        double k = 1 - Math.exp(-dt * 7);
        lookX += (tx - lookX) * k;
        lookY += (ty - lookY) * k;
    }

    private void draw(double dt) {
        if (rendering) return;
        double zoom = window.getGraphicsConfiguration().getDefaultTransform().getScaleX();
        int px = Math.min(640, (int) Math.round(size * zoom));
        if (renderer == null || renderer.size() != px) renderer = new FigureRenderer(px);

        FigurePose.Input in = new FigurePose.Input();
        in.state = FigurePose.State.valueOf(shown.name());
        in.t = stateTime;
        in.lookX = lookX;
        in.lookY = lookY;
        in.hat = sleepCapAlways || night();
        in.phones = focusMode || music;
        in.music = music;
        in.level = Math.min(1, level);
        if (in.phones) in.hat = false;
        in.progress = progress;
        in.spin = spin;
        in.wheel = wheel;
        in.dir = dir;
        in.pass = pass;
        in.fail = fail;
        in.total = total;
        frame = FigureRenderer.Frame.next(frame, FigurePose.of(in), dt);

        FigureRenderer r = renderer;
        FigureRenderer.Frame f = frame;
        int rgb = color.getRGB();
        boolean notes = music && shown != State.SLEEP;
        double at = System.nanoTime() / 1e9 % 1e5;
        rendering = true;
        painter.execute(() -> {
            BufferedImage out = null;
            try {
                r.setShell(rgb);
                out = r.render(f);
                if (notes) MusicNotes.draw(out, at);
            } finally {
                BufferedImage done = out;
                SwingUtilities.invokeLater(() -> {
                    rendering = false;
                    if (done != null) { image = done; present(); }
                });
            }
        });
    }

    /**
     * Swing löscht durchsichtige Fenster unter Linux vor jedem Neuzeichnen, das flackert.
     * Dort wird das Bild deshalb in einem Schritt direkt ins Fenster kopiert.
     */
    private void present() {
        Graphics2D g = LINUX && window.isVisible() ? (Graphics2D) window.getContentPane().getGraphics() : null;
        if (g == null) { window.repaint(); return; }
        paintFigure(g);
        g.dispose();
    }

    private void paintFigure(Graphics2D g) {
        if (image == null) return;
        if (translucent()) {
            g.setComposite(AlphaComposite.Src);
        } else {
            g.setColor(window.getBackground());
            g.fillRect(0, 0, size, size);
        }
        g.drawImage(image, 0, 0, size, size, null);
        Toolkit.getDefaultToolkit().sync(); // sonst ruckelt es unter Linux
    }

    // ---------------------------------------------------------------- Rollen und Werfen

    private void moveTo(double x, double y) {
        posX = x;
        posY = y;
        window.setLocation((int) Math.round(x), (int) Math.round(y));
        if (bubble.isVisible()) placeBubble();
    }

    /** Wurde sein Monitor abgesteckt, kommt er auf den naechsten. */
    private void comeBack() {
        List<Monitor> all = monitors();
        Point at = visibleSpot(all, posX, posY, size);
        if (at == null) return;
        moveTo(at.x, at.y);
        host.settled(at.x, at.y);
    }

    /** Null, wenn die Mitte der Figur schon auf einem Monitor liegt. */
    static Point visibleSpot(List<Monitor> monitors, double x, double y, int size) {
        double middleX = x + size / 2.0;
        double middleY = y + size / 2.0;
        for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            if (d.getDefaultConfiguration().getBounds().contains(middleX, middleY)) return null; // auch ueber der Taskleiste
        }
        Rectangle r = nearest(monitors, middleX, middleY).free;
        return new Point((int) Math.max(r.x, Math.min(r.x + r.width - size, x)), (int) Math.max(r.y, Math.min(r.y + r.height - size, y)));
    }

    private void rollTo(double x, double y, Runnable arrived) {
        targetX = x;
        targetY = y;
        onArrive = arrived;
        rolling = true;
        flying = false;
        velX = 0;
        dir = x >= posX ? 1 : -1;
        gesture(State.ROLL, 0);
    }

    private void fling() {
        double now = System.nanoTime() / 1e9;
        double[] last = drag.peekLast();
        double[] first = null;
        for (double[] d : drag) if (now - d[0] < .12) { first = d; break; }
        if (first == null || last == null || last[0] - first[0] < .01) return;
        velX = (last[1] - first[1]) / (last[0] - first[0]);
        velY = (last[2] - first[2]) / (last[0] - first[0]);
        double v = Math.hypot(velX, velY);
        if (v < 350) return;
        if (v > 4500) { velX *= 4500 / v; velY *= 4500 / v; }
        touch();
        hideBubble();
        flungHard = v > FAST;
        flying = true;
        rolling = false;
        gesture(State.ROLL, 0);
    }

    private void move(double dt) {
        if (!flying && !rolling) return;
        double radius = size * .39;
        double before = posX;
        Rectangle r = workArea();
        if (rolling) {
            double left = targetX - posX;
            double max = size * 2.6;
            double want = Math.signum(left) * Math.min(max, Math.sqrt(2 * size * 5 * Math.abs(left)) + 12);
            velX += (want - velX) * Math.min(1, dt * 8);
            double step = velX * dt;
            if (Math.abs(left) <= Math.abs(step) + .5) {
                rolling = false;
                moveTo(targetX, targetY);
                host.settled((int) posX, (int) posY);
                endGesture();
                Runnable a = onArrive;
                onArrive = null;
                if (a != null) a.run();
            } else {
                // Anderer Monitor, andere Hoehe: gleichmaessig auf dem Weg dorthin
                moveTo(posX + step, posY + (targetY - posY) * Math.min(1, Math.abs(step / left)));
            }
        } else {
            double x = posX + velX * dt;
            double y = posY + velY * dt;
            double x1 = r.x + r.width - size;
            double y1 = r.y + r.height - size;
            // Grenzt dort ein weiterer Monitor an, fliegt er hinueber statt abzuprallen
            if (x < r.x && opens(r, r.x - 10, y)) r.x = Integer.MIN_VALUE / 2;
            if (x > x1 && opens(r, r.x + r.width + 10, y)) x1 = Integer.MAX_VALUE;
            if (x < r.x) { x = r.x; velX = Math.abs(velX) * .78; } else if (x > x1) { x = x1; velX = -Math.abs(velX) * .78; }
            if (y < r.y) { y = r.y; velY = Math.abs(velY) * .78; } else if (y > y1) { y = y1; velY = -Math.abs(velY) * .78; }
            double drag = Math.exp(-dt * 1.5);
            velX *= drag;
            velY *= drag;
            if (Math.abs(velX) > 30) dir = velX > 0 ? 1 : -1;
            moveTo(x, y);
            if (Math.hypot(velX, velY) < 45) {
                flying = false;
                endGesture();
                host.settled((int) posX, (int) posY);
                if (flungHard) gesture(State.DIZZY, 4);
            }
        }
        wheel -= (posX - before) / radius;
    }

    private boolean opens(Rectangle from, double x, double y) {
        return monitors().stream().anyMatch(m -> !m.free.equals(from) && m.free.contains(x, y + size / 2.0));
    }

    private double ground(Monitor m) {
        return m.free.y + m.free.height - sizeOn(m);
    }

    /** Der Monitor, auf dem er gerade steht. */
    private Monitor monitor() {
        return nearest(monitors(), posX + size / 2.0, posY + size / 2.0);
    }

    private Rectangle workArea() {
        return new Rectangle(monitor().free);
    }

    /** Alle Monitore, der Hauptmonitor zuerst. */
    static List<Monitor> monitors() {
        GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsDevice main = env.getDefaultScreenDevice();
        List<Monitor> all = new ArrayList<>();
        for (GraphicsDevice d : env.getScreenDevices()) {
            GraphicsConfiguration gc = d.getDefaultConfiguration();
            Rectangle r = gc.getBounds();
            Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            double scale = gc.getDefaultTransform().getScaleX();
            String name = Math.round(r.width * scale) + " × " + Math.round(r.height * scale) + (d.equals(main) ? ", main" : "");
            all.add(d.equals(main) ? 0 : all.size(), new Monitor(r.width + "x" + r.height + "@" + r.x + "," + r.y, name,
                    new Rectangle(r.x + in.left, r.y + in.top, r.width - in.left - in.right, r.height - in.top - in.bottom)));
        }
        return all;
    }

    /** Der Monitor an dieser Stelle, sonst der naechste. */
    static Monitor nearest(List<Monitor> monitors, double x, double y) {
        Monitor best = monitors.get(0);
        double distance = Double.MAX_VALUE;
        for (Monitor m : monitors) {
            Rectangle r = m.free;
            double dx = Math.max(0, Math.max(r.x - x, x - (r.x + r.width)));
            double dy = Math.max(0, Math.max(r.y - y, y - (r.y + r.height)));
            if (dx * dx + dy * dy < distance) {
                distance = dx * dx + dy * dy;
                best = m;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- Sprechblase

    private static final int TAIL = 8;

    private void buildBubble() {
        JPanel p = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (translucent()) { g.setComposite(AlphaComposite.Clear); g.fillRect(0, 0, getWidth(), getHeight()); g.setComposite(AlphaComposite.SrcOver); }
                g.setColor(new Color(0xfff4e4));
                g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight() - TAIL, 18, 18));
                int c = Math.max(18, Math.min(getWidth() - 18, (int) (posX + size / 2.0) - bubble.getX()));
                int y = getHeight() - TAIL - 1;
                g.fillPolygon(new int[]{c - 8, c + 8, c}, new int[]{y, y, y + TAIL}, 3);
                g.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(9, 14, 9 + TAIL, 14));
        bubbleText.putClientProperty("html.disable", Boolean.TRUE); // Befehle sind Text, nie HTML
        bubbleText.setForeground(new Color(0x12343a));
        bubbleText.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        p.add(bubbleText);
        bubble.setContentPane(p);
        overlay(bubble);
        p.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (notice != null) clickNotice(); }
        });
    }

    private void showBubble(Notice n, double seconds) {
        notice = n;
        noticeLeft = seconds;
        String t = n.text.strip().replaceAll("\\s+", " ");
        bubbleText.setText(t.length() > 64 ? t.substring(0, 61) + "…" : t);
        bubble.pack();
        placeBubble();
        bubble.setVisible(window.isVisible() && !suspended);
    }

    private void hideBubble() { notice = null; bubble.setVisible(false); }

    private void placeBubble() {
        Rectangle r = workArea();
        int w = bubble.getWidth();
        int x = (int) (posX + (size - w) / 2.0);
        int y = (int) posY - bubble.getHeight() + size / 16;
        bubble.setLocation(Math.max(r.x + 4, Math.min(r.x + r.width - w - 4, x)), Math.max(r.y + 4, y));
        bubble.repaint();
    }

    // ---------------------------------------------------------------- Menü und Hilfen

    private boolean popup(MouseEvent e) {
        if (!e.isPopupTrigger()) return false;
        openMenu();
        return true;
    }

    void openMenu() {
        closeMenu();
        touch();
        flying = rolling = false;
        onArrive = null;
        if (gesture == State.ROLL) endGesture();
        menu = new CompanionMenu(new MenuRobot(), translucent());
        menu.show(window.getBounds(), workArea());
    }

    private void closeMenu() {
        if (menu != null) menu.close();
    }

    CompanionMenu menu() { return menu; }

    /** Verbindet das Menue mit der Figur. */
    private final class MenuRobot implements CompanionMenu.Robot {
        private final State before = activity;
        private State demo;

        @Override public CompanionMenu.Look look() { return look; }
        @Override public String color() { return colorName; }
        @Override public void chooseColor(String chosen) { host.colorChosen(chosen); }
        @Override public int size() { return size; }
        @Override public void changeSize(int by) { sizeHere(size + by); }
        @Override public boolean quiet() { return focusMode; }
        @Override public void setQuiet(boolean on) { setFocusMode(on); }
        @Override public void openSettings() { host.openSettings(); }
        @Override public void hide() { host.hidden(); }

        @Override
        public String nextMove() {
            State[] all = State.values();
            do {
                demo = all[demo == null ? 0 : (demo.ordinal() + 1) % all.length];
            } while (demo == State.IDLE || demo == State.ROLL); // beim Rollen liefe er dem Menue davon
            gesture = null;
            setState(demo);
            return switch (demo) {
                case OK -> "Happy";
                case ERROR -> "Startled";
                default -> demo.name().charAt(0) + demo.name().substring(1).toLowerCase(Locale.ROOT);
            };
        }

        /** Eine vorgefuehrte Taetigkeit endet mit dem Menue, sonst schraubte er ewig weiter. */
        @Override
        public void closed() {
            menu = null;
            if (demo != null && activity == demo) activity = before;
        }
    }

    private static void overlay(JWindow w) {
        w.setAlwaysOnTop(true);
        w.setFocusableWindowState(false); // nimmt der IDE nie den Fokus weg
        if (translucent()) w.setBackground(new Color(0, 0, 0, 0));
    }

    private static boolean translucent() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
    }

    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
    }
}
