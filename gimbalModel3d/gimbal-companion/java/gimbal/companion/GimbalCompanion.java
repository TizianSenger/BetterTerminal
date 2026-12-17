package gimbal.companion;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * Desktop-Companion für Gimbal: rahmenloses, transparentes Fenster mit animierter Figur.
 * Alle public-Methoden dürfen aus jedem Thread aufgerufen werden.
 */
public final class GimbalCompanion {

    public enum State {
        IDLE(80), BUILD(40), OK(40), ERROR(40), ROLL(40), SLEEP(80);
        final int frames;
        State(int frames) { this.frames = frames; }
    }

    private static final int FRAME_MS = 50;
    private static final long REACTION_MS = 4_000;
    private static final long SLEEP_AFTER_MS = 5 * 60_000;

    private final int size;
    private final JWindow window = new JWindow();
    private final Timer timer = new Timer(FRAME_MS, e -> tick());
    private final Map<State, BufferedImage[]> cache = new EnumMap<>(State.class);

    private State state = State.IDLE;
    private long stateSince = System.currentTimeMillis();
    private long lastActivity = stateSince;
    private int targetX;
    private double exactX;
    private Point grab;

    /** Nur im Swing-Thread (EDT) erzeugen. size = Kantenlänge in Pixeln, z. B. 160. */
    public GimbalCompanion(int size) {
        this.size = size;
        JComponent view = new JComponent() {
            @Override protected void paintComponent(Graphics g) { paintFigure((Graphics2D) g); }
        };
        view.setPreferredSize(new Dimension(size, size));
        window.setContentPane(view);
        window.setAlwaysOnTop(true);
        window.setFocusableWindowState(false); // klaut der IDE nie den Fokus
        if (isTranslucencySupported()) {
            window.setBackground(new Color(0, 0, 0, 0));
        }
        window.pack();

        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (popup(e)) return;
                if (SwingUtilities.isLeftMouseButton(e)) {
                    grab = e.getPoint();
                    if (state == State.ROLL) apply(State.IDLE);
                }
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (grab == null) return;
                Point p = e.getLocationOnScreen();
                window.setLocation(p.x - grab.x, p.y - grab.y);
            }
            @Override public void mouseReleased(MouseEvent e) { grab = null; popup(e); }
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) setState(State.OK);
            }
        };
        view.addMouseListener(mouse);
        view.addMouseMotionListener(mouse);
    }

    public void show() {
        onEdt(() -> {
            Rectangle r = workArea();
            window.setLocation(r.x + r.width - size - 24, r.y + r.height - size);
            window.setVisible(true);
            timer.start();
        });
    }

    public void hide() {
        onEdt(() -> { timer.stop(); window.setVisible(false); });
    }

    /** OK und ERROR springen nach einigen Sekunden von selbst auf IDLE zurück. */
    public void setState(State s) {
        onEdt(() -> {
            lastActivity = System.currentTimeMillis();
            if (s == State.ROLL) rollSomewhere(); else apply(s);
        });
    }

    /** Bei jedem Tastendruck im Editor oder Terminal aufrufen: hält ihn wach. */
    public void activity() {
        onEdt(() -> {
            lastActivity = System.currentTimeMillis();
            if (state == State.SLEEP) apply(State.IDLE);
        });
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long inState = now - stateSince;
        if ((state == State.OK || state == State.ERROR) && inState > REACTION_MS) {
            apply(State.IDLE);
        } else if (state == State.IDLE && now - lastActivity > SLEEP_AFTER_MS) {
            apply(State.SLEEP);
        } else if (state == State.ROLL) {
            // Reifenumfang pro Umdrehung (2 s), damit der Reifen nicht rutscht.
            double step = size * 0.78 * Math.PI / State.ROLL.frames;
            double left = targetX - exactX;
            if (Math.abs(left) <= step) {
                window.setLocation(targetX, window.getY());
                apply(State.IDLE);
            } else {
                exactX += Math.signum(left) * step;
                window.setLocation((int) Math.round(exactX), window.getY());
            }
        }
        window.repaint();
    }

    private void rollSomewhere() {
        Rectangle r = workArea();
        int free = Math.max(1, r.width - size);
        targetX = r.x + (int) (Math.random() * free);
        exactX = window.getX();
        apply(State.ROLL);
    }

    private void apply(State s) {
        if (s != state) {
            state = s;
            stateSince = System.currentTimeMillis();
        } else if (s == State.OK || s == State.ERROR) {
            stateSince = System.currentTimeMillis();
        }
        window.repaint();
    }

    private void paintFigure(Graphics2D g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            if (isTranslucencySupported()) {
                g.setComposite(AlphaComposite.Clear);
                g.fillRect(0, 0, size, size);
                g.setComposite(AlphaComposite.SrcOver);
            }
            BufferedImage[] f = cache.computeIfAbsent(state, GimbalCompanion::load);
            int i = (int) ((System.currentTimeMillis() - stateSince) / FRAME_MS % f.length);
            if (state == State.ROLL && targetX < exactX) { // nach links: spiegeln
                g.translate(size, 0);
                g.scale(-1, 1);
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(f[i], 0, 0, size, size, null);
        } finally {
            g.dispose();
        }
        Toolkit.getDefaultToolkit().sync(); // sonst ruckelt es unter Linux
    }

    private static BufferedImage[] load(State s) {
        BufferedImage[] out = new BufferedImage[s.frames];
        for (int i = 0; i < out.length; i++) {
            String path = "frames/" + s.name().toLowerCase(java.util.Locale.ROOT) + String.format("/%03d.png", i);
            try (InputStream in = GimbalCompanion.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Bild fehlt im Classpath: " + path);
                out[i] = ImageIO.read(in);
            } catch (IOException e) {
                throw new IllegalStateException("Bild nicht lesbar: " + path, e);
            }
        }
        return out;
    }

    private boolean popup(MouseEvent e) {
        if (!e.isPopupTrigger()) return false;
        JPopupMenu m = new JPopupMenu();
        String[] names = {"Warten", "Bauen", "Freuen", "Fehler", "Rollen", "Schlafen"};
        for (State s : State.values()) m.add(names[s.ordinal()]).addActionListener(a -> setState(s));
        m.addSeparator();
        m.add("Ausblenden").addActionListener(a -> hide());
        m.show(e.getComponent(), e.getX(), e.getY());
        return true;
    }

    /** Bildschirmfläche ohne Taskleiste, auf dem Monitor, auf dem er gerade steht. */
    private Rectangle workArea() {
        GraphicsConfiguration gc = window.getGraphicsConfiguration();
        Rectangle r = new Rectangle(gc.getBounds());
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(r.x + in.left, r.y + in.top, r.width - in.left - in.right, r.height - in.top - in.bottom);
    }

    private static boolean isTranslucencySupported() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
    }

    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r);
    }

    /** Zum Ausprobieren. */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            GimbalCompanion c = new GimbalCompanion(200);
            c.show();
        });
    }
}
