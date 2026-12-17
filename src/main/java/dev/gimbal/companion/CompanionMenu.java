package dev.gimbal.companion;

import dev.gimbal.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import java.awt.AWTKeyStroke;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.MouseInfo;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Das Rechtsklick-Menue des Companions in den Farben des Themes. Ein eigenes Fenster statt eines JPopupMenu: Das saehe
 * nach Swing aus und bliebe offen, wenn man in ein anderes Programm klickt. Nur im Swing-Thread benutzen.
 */
final class CompanionMenu {
    /** Die Farben des Menues. */
    record Look(Color surface, Color hover, Color border, Color text, Color muted, Color accent) {
        static final Look PLAIN = new Look(new Color(0x1b1d22), new Color(0x2a2d34), new Color(0x363a43),
                new Color(0xe6e8ec), new Color(0x9aa0ab), new Color(0xff5a26));

        static Look of(Theme t) {
            return new Look(color(t.surface()), color(t.raised()), color(t.border()), color(t.text()), color(t.muted()), color(t.accent()));
        }

        /** Theme-Farben duerfen hinten noch eine Deckkraft haben, die hier niemand braucht. */
        private static Color color(String hex) { return Color.decode(hex.substring(0, 7)); }
    }

    /** Was das Menue anzeigt und ausloest. */
    interface Robot {
        Look look();

        /** #rrggbb oder {@link CompanionColors#THEME}. */
        String color();

        void chooseColor(String color);

        int size();

        void changeSize(int by);

        boolean quiet();

        void setQuiet(boolean on);

        /** Fuehrt die naechste Bewegung vor. @return ihr Name */
        String nextMove();

        void openSettings();

        void hide();

        void closed();
    }

    private static final int SHADOW = 12;
    private static final int PAD = 6;
    private static final int ROW_WIDTH = 236;
    private static final int ROW_HEIGHT = 30;
    private static final int INSET = 10;
    private static final int GAP = 4;
    private static final int SIZE_STEP = 20;
    private static final int PATIENCE = 8;
    private static final Font FONT = new Font("Segoe UI", Font.PLAIN, 13);

    private final Robot robot;
    private final JDialog window = new JDialog((Frame) null);
    private final JPanel body = new JPanel();
    private final Timer watch = new Timer(250, e -> closeWhenForgotten());
    private String hovered;
    private String move = "";
    private int forgotten;
    private boolean closed;

    CompanionMenu(Robot robot, boolean translucent) {
        this.robot = robot;
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(PAD, PAD, PAD, PAD));
        body.add(new Line("Color", this::colorName));
        body.add(swatches());
        body.add(sizeRow());
        body.add(new Separator());
        body.add(new Item("Do not disturb", () -> "", robot::quiet, () -> robot.setQuiet(!robot.quiet())));
        body.add(new Item("Show a move", () -> move, null, () -> move = robot.nextMove()));
        body.add(new Separator());
        body.add(new Item("Settings …", () -> "", null, () -> {
            close();
            robot.openSettings();
        }));
        body.add(new Item("Hide", () -> "", null, () -> {
            close();
            robot.hide();
        }));

        Panel panel = new Panel(translucent);
        panel.add(body);
        window.setUndecorated(true);
        window.setType(Window.Type.UTILITY); // kein Eintrag in der Taskleiste
        window.setAlwaysOnTop(true);
        window.setTitle("Companion menu");
        if (translucent) window.setBackground(new Color(0, 0, 0, 0));
        window.setContentPane(panel);
        window.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, keys(KeyEvent.VK_DOWN, KeyEvent.VK_TAB));
        window.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, keys(KeyEvent.VK_UP));
        panel.registerKeyboardAction(e -> close(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        window.addWindowFocusListener(new WindowAdapter() {
            @Override public void windowLostFocus(WindowEvent e) { close(); }
        });
        window.pack();
    }

    private static Set<AWTKeyStroke> keys(int... codes) {
        Set<AWTKeyStroke> all = new java.util.HashSet<>();
        for (int c : codes) all.add(AWTKeyStroke.getAWTKeyStroke(c, 0));
        return all;
    }

    /** Neben die Figur, damit man Farbe und Groesse gleich an ihr sieht. */
    void show(Rectangle figure, Rectangle screen) {
        window.setLocation(place(figure, window.getSize(), screen).getLocation());
        window.setVisible(true);
        window.toFront();
        window.requestFocus();
        watch.start();
    }

    /** Rechts neben der Figur, ohne Platz links; immer ganz auf dem Monitor. Der Schatten darf ueberstehen. */
    static Rectangle place(Rectangle figure, Dimension menu, Rectangle screen) {
        int right = figure.x + figure.width - SHADOW;
        boolean fits = right + menu.width - SHADOW <= screen.x + screen.width;
        int x = fits ? right : figure.x - menu.width + SHADOW;
        int y = figure.y + figure.height - menu.height;
        x = Math.max(screen.x - SHADOW, Math.min(screen.x + screen.width - menu.width + SHADOW, x));
        y = Math.max(screen.y - SHADOW, Math.min(screen.y + screen.height - menu.height + SHADOW, y));
        return new Rectangle(x, y, menu.width, menu.height);
    }

    void refresh() { window.repaint(); }

    void close() {
        if (closed) return;
        closed = true;
        watch.stop();
        window.dispose();
        robot.closed();
    }

    JComponent content() { return (JComponent) window.getContentPane(); }

    /** Gibt das System dem Menue keinen Fokus, merkt es keinen Klick daneben. Dann schliesst es, wenn die Maus lange weg ist. */
    private void closeWhenForgotten() {
        PointerInfo p = MouseInfo.getPointerInfo();
        boolean inUse = window.isFocused() || p != null && window.getBounds().contains(p.getLocation());
        forgotten = inUse ? 0 : forgotten + 1;
        if (forgotten > PATIENCE) close();
    }

    private String colorName() {
        if (hovered != null) return hovered;
        if (CompanionColors.THEME.equals(robot.color())) return "Theme";
        return CompanionColors.PRESETS.entrySet().stream().filter(e -> e.getValue().equals(robot.color()))
                .map(Map.Entry::getKey).findFirst().orElse("Custom");
    }

    private JComponent swatches() {
        JPanel row = row(INSET - 3);
        CompanionColors.PRESETS.forEach((name, value) -> row.add(new Swatch(name, value)));
        row.add(new Swatch("Theme", CompanionColors.THEME));
        return row;
    }

    private JComponent sizeRow() {
        JPanel row = row(0);
        Line line = new Line("Size", () -> robot.size() + " px");
        line.setPreferredSize(new Dimension(ROW_WIDTH - 2 * Step.WIDTH - INSET + 3, ROW_HEIGHT));
        row.add(line);
        row.add(new Step("Smaller", false));
        row.add(new Step("Larger", true));
        return row;
    }

    private static JPanel row(int left) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(0, left, 0, 0));
        row.setMaximumSize(new Dimension(ROW_WIDTH, ROW_HEIGHT));
        row.setAlignmentX(0);
        return row;
    }

    private static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setFont(FONT);
        return g2;
    }

    /** Beschriftung links, Wert rechts. */
    private void texts(Graphics2D g, JComponent c, String label, String value) {
        FontMetrics m = g.getFontMetrics();
        int y = (c.getHeight() - m.getHeight()) / 2 + m.getAscent();
        g.setColor(robot.look().text());
        g.drawString(label, INSET, y);
        g.setColor(robot.look().muted());
        g.drawString(value, c.getWidth() - INSET - m.stringWidth(value), y);
    }

    /** Flaeche mit runden Ecken, feinem Rand und weichem Schatten. */
    private final class Panel extends JPanel {
        private static final long serialVersionUID = 1;
        private final boolean translucent;

        Panel(boolean translucent) {
            super(new java.awt.BorderLayout());
            this.translucent = translucent;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(SHADOW, SHADOW, SHADOW, SHADOW));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            Look look = robot.look();
            int w = getWidth() - 2 * SHADOW;
            int h = getHeight() - 2 * SHADOW;
            if (translucent) {
                g.setComposite(AlphaComposite.Clear);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setComposite(AlphaComposite.SrcOver);
                g.setColor(new Color(0, 0, 0, 5));
                for (int i = SHADOW - 2; i > 0; i--) {
                    g.fill(new RoundRectangle2D.Double(SHADOW - i, SHADOW - i + 2, w + 2 * i, h + 2 * i, 14 + 2 * i, 14 + 2 * i));
                }
            } else {
                g.setColor(look.surface());
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            g.setColor(look.surface());
            g.fill(new RoundRectangle2D.Double(SHADOW, SHADOW, w, h, 14, 14));
            g.setColor(look.border());
            g.draw(new RoundRectangle2D.Double(SHADOW + .5, SHADOW + .5, w - 1, h - 1, 14, 14));
            g.dispose();
        }
    }

    private final class Separator extends JComponent {
        private static final long serialVersionUID = 1;

        Separator() {
            setPreferredSize(new Dimension(ROW_WIDTH, 2 * GAP + 1));
            setMaximumSize(getPreferredSize());
            setAlignmentX(0);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(robot.look().border());
            g.fillRect(INSET, GAP, getWidth() - 2 * INSET, 1);
        }
    }

    /** Zeile, die nur etwas anzeigt. */
    private final class Line extends JComponent {
        private static final long serialVersionUID = 1;
        private final String label;
        private final transient Supplier<String> value;

        Line(String label, Supplier<String> value) {
            this.label = label;
            this.value = value;
            setPreferredSize(new Dimension(ROW_WIDTH, ROW_HEIGHT));
            setMaximumSize(getPreferredSize());
            setAlignmentX(0);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            texts(g, this, label, value.get());
            g.dispose();
        }
    }

    /** Gemeinsames aller Knoepfe: selbst gezeichnet, mit Maus und Tastatur bedienbar. */
    private abstract class Flat extends JButton {
        private static final long serialVersionUID = 1;

        Flat(String name, int width, int height, Runnable action) {
            getAccessibleContext().setAccessibleName(name);
            setPreferredSize(new Dimension(width, height));
            setMaximumSize(getPreferredSize());
            setAlignmentX(0);
            setBorder(BorderFactory.createEmptyBorder());
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "pressed");
            getInputMap().put(KeyStroke.getKeyStroke("released ENTER"), "released");
            addActionListener(e -> {
                action.run();
                refresh();
            });
        }

        final boolean hot() { return getModel().isRollover() || isFocusOwner(); }

        final void background(Graphics2D g) {
            if (!hot()) return;
            g.setColor(robot.look().hover());
            g.fill(new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 8, 8));
        }

        abstract void draw(Graphics2D g);

        @Override
        protected final void paintComponent(Graphics g0) {
            Graphics2D g = smooth(g0);
            draw(g);
            g.dispose();
        }
    }

    /** Ein Befehl, mit Schalter rechts, wenn er an oder aus sein kann. */
    private final class Item extends Flat {
        private static final long serialVersionUID = 1;
        private final String label;
        private final transient Supplier<String> value;
        private final transient BooleanSupplier on;

        Item(String label, Supplier<String> value, BooleanSupplier on, Runnable action) {
            super(label, ROW_WIDTH, ROW_HEIGHT, action);
            this.label = label;
            this.value = value;
            this.on = on;
        }

        @Override
        void draw(Graphics2D g) {
            background(g);
            texts(g, this, label, value.get());
            if (on == null) return;
            boolean active = on.getAsBoolean();
            double x = getWidth() - INSET - 28;
            double y = (getHeight() - 16) / 2.0;
            g.setColor(active ? robot.look().accent() : robot.look().border());
            g.fill(new RoundRectangle2D.Double(x, y, 28, 16, 16, 16));
            g.setColor(active ? Color.WHITE : robot.look().muted());
            g.fill(new Ellipse2D.Double(active ? x + 14 : x + 2, y + 2, 12, 12));
        }
    }

    private final class Swatch extends Flat {
        private static final long serialVersionUID = 1;
        private final String value;

        Swatch(String name, String value) {
            super(name, 24, 26, () -> robot.chooseColor(value));
            this.value = value;
            getModel().addChangeListener(e -> {
                if (getModel().isRollover()) hovered = name;
                else if (name.equals(hovered)) hovered = null;
                refresh();
            });
        }

        @Override
        void draw(Graphics2D g) {
            double x = getWidth() / 2.0;
            double y = getHeight() / 2.0;
            Color accent = robot.look().accent();
            g.setColor(CompanionColors.THEME.equals(value) ? accent : Color.decode(value));
            g.fill(new Ellipse2D.Double(x - 7, y - 7, 14, 14));
            boolean chosen = value.equals(robot.color());
            if (!chosen && !hot()) return;
            g.setColor(chosen ? robot.look().text() : robot.look().muted());
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new Ellipse2D.Double(x - 10, y - 10, 20, 20));
        }
    }

    /** Plus oder Minus hinter der Groesse. */
    private final class Step extends Flat {
        private static final long serialVersionUID = 1;
        private static final int WIDTH = 28;
        private final boolean up;

        Step(String name, boolean up) {
            super(name, WIDTH, ROW_HEIGHT, () -> robot.changeSize(up ? SIZE_STEP : -SIZE_STEP));
            this.up = up;
        }

        @Override
        void draw(Graphics2D g) {
            background(g);
            double x = getWidth() / 2.0;
            double y = getHeight() / 2.0;
            g.setColor(robot.look().text());
            g.setStroke(new BasicStroke(1.4f));
            g.draw(new java.awt.geom.Line2D.Double(x - 5, y, x + 5, y));
            if (up) g.draw(new java.awt.geom.Line2D.Double(x, y - 5, x, y + 5));
        }
    }
}
