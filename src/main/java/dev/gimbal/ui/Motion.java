package dev.gimbal.ui;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.collections.ListChangeListener;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.RadioButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Modality;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.lang.ref.WeakReference;

/**
 * Bewegung, die ueberall gilt, ohne dass jede Stelle sie selbst einbaut: Knoepfe geben beim Druecken nach und federn
 * zurueck, Menues, Listen zum Aufklappen und Tooltips blenden weich ein, Dialoge ebenso. Kurz und ruhig, damit es nie
 * bremst; mit "Animations" in den Einstellungen ist alles aus.
 */
public final class Motion {
    /** Schnell los, sanft am Ziel; dieselbe Kurve wie {@link Ui#reveal}. */
    static final Interpolator OUT = Interpolator.SPLINE(0.16, 1, 0.3, 1);
    /**
     * Schiesst ein wenig ueber das Ziel hinaus und kommt zurueck, wie eine Taste, die zurueckfedert. Ein eigener
     * Interpolator, denn SPLINE erlaubt nur Kontrollpunkte zwischen 0 und 1 und wirft sonst bei jedem Klick.
     */
    static final Interpolator SPRING = new Interpolator() {
        private static final double C1 = 1.70158;
        private static final double C3 = C1 + 1;

        @Override
        protected double curve(double t) {
            double u = t - 1;
            return 1 + C3 * u * u * u + C1 * u * u;
        }
    };
    /** So weit gibt ein Knopf nach; grosse Flaechen wie Karten weniger, sonst wirkt es wie ein Ruckeln. */
    private static final double PRESSED = 0.95;
    private static final double PRESSED_LARGE = 0.985;
    private static final double LARGE = 200;
    private static final double POPUP_MS = 130;
    private static final double DIALOG_MS = 150;

    private static WeakReference<Node> pressed = new WeakReference<>(null);
    private static boolean windowsWatched;

    private Motion() {}

    /** Fuer das Hauptfenster; Popups und Dialoge gelten danach fuer die ganze App. */
    public static void install(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            Node button = button(e.getTarget() instanceof Node n ? n : null);
            if (button != null) press(button);
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> release());
        watchWindows();
    }

    /** Auch fuer weitere Fenster, etwa Dialoge mit eigenen Knoepfen. */
    static void installButtons(Scene scene) {
        if (scene.getProperties().putIfAbsent(Motion.class, Boolean.TRUE) != null) return; // derselbe Dialog noch einmal
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            Node button = e.getButton() == MouseButton.PRIMARY ? button(e.getTarget() instanceof Node n ? n : null) : null;
            if (button != null) press(button);
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> release());
    }

    /** Der Knopf, auf den geklickt wurde; Haekchen und Auswahlpunkte bleiben, wie sie sind, ihr Text haengt daneben. */
    static Node button(Node target) {
        for (Node n = target; n != null; n = n.getParent()) {
            if (n instanceof CheckBox || n instanceof RadioButton) return null;
            if (n instanceof ButtonBase b) return b.isDisabled() ? null : b;
        }
        return null;
    }

    static void press(Node n) {
        release();
        if (!Ui.animations()) return;
        pressed = new WeakReference<>(n);
        Bounds b = n.getLayoutBounds();
        double to = b.getWidth() > LARGE || b.getHeight() > LARGE / 2 ? PRESSED_LARGE : PRESSED;
        scale(n, to, 70, Interpolator.EASE_OUT);
    }

    static void release() {
        Node n = pressed.get();
        pressed = new WeakReference<>(null);
        // Etwas ueber das Ziel hinaus und zurueck: wie eine Taste, die zurueckfedert
        if (n != null) scale(n, 1, 260, SPRING);
    }

    private static void scale(Node n, double to, double millis, Interpolator how) {
        if (n.getProperties().get(Motion.class) instanceof ScaleTransition running) running.stop();
        ScaleTransition s = new ScaleTransition(Duration.millis(millis), n);
        s.setToX(to);
        s.setToY(to);
        s.setInterpolator(how);
        s.setOnFinished(e -> n.getProperties().remove(Motion.class));
        n.getProperties().put(Motion.class, s);
        s.play();
    }

    // ---------------------------------------------------------------- Fenster

    private static void watchWindows() {
        if (windowsWatched) return;
        windowsWatched = true;
        Window.getWindows().addListener((ListChangeListener<Window>) c -> {
            while (c.next()) {
                for (Window w : c.getAddedSubList()) appear(w);
            }
        });
    }

    private static void appear(Window w) {
        // Ein Menueknopf oeffnet schon beim Druecken; das Loslassen landet dann im Menue, nicht im Fenster darunter
        if (w instanceof PopupWindow) release();
        if (!Ui.animations() || w.getScene() == null) return;
        if (w instanceof PopupWindow) {
            Parent root = w.getScene().getRoot();
            // Menues gleiten ein Stueck in ihre Richtung; Tooltips blenden nur ein
            boolean tip = w instanceof javafx.scene.control.Tooltip;
            fadeIn(root, tip ? 0 : -4, POPUP_MS);
        } else if (w instanceof Stage s && s.getOwner() != null && s.getModality() != Modality.NONE) {
            installButtons(s.getScene());
            s.setOpacity(0);
            new Timeline(new KeyFrame(Duration.millis(DIALOG_MS), new KeyValue(s.opacityProperty(), 1, OUT))).play();
            fadeIn(s.getScene().getRoot(), 6, DIALOG_MS + 60);
        }
    }

    /** Einblenden und dabei von fromY an seinen Platz gleiten. */
    static void fadeIn(Node n, double fromY, double millis) {
        n.setOpacity(0);
        n.setTranslateY(fromY);
        FadeTransition fade = new FadeTransition(Duration.millis(millis), n);
        fade.setToValue(1);
        TranslateTransition move = new TranslateTransition(Duration.millis(millis + 40), n);
        move.setToY(0);
        move.setInterpolator(OUT);
        new ParallelTransition(fade, move).play();
    }

    // ---------------------------------------------------------------- Gleitende Auswahl

    /**
     * Die Auswahl in einer Leiste von Umschaltern gleitet zum neuen Eintrag, statt zu springen. Der Hintergrund des
     * gewaehlten Knopfs kommt dann von einer eigenen Flaeche (CSS {@code .glider}); ist keiner gewaehlt, blendet sie aus.
     */
    public static void glide(javafx.scene.layout.Pane bar) {
        new Glide(bar);
    }

    private static final class Glide {
        private static final double MS = 220;
        private final javafx.scene.layout.Pane bar;
        private final javafx.scene.layout.Region glider = new javafx.scene.layout.Region();
        private final javafx.beans.property.DoubleProperty x = new javafx.beans.property.SimpleDoubleProperty();
        private final javafx.beans.property.DoubleProperty y = new javafx.beans.property.SimpleDoubleProperty();
        private final javafx.beans.property.DoubleProperty w = new javafx.beans.property.SimpleDoubleProperty();
        private final javafx.beans.property.DoubleProperty h = new javafx.beans.property.SimpleDoubleProperty();
        private final javafx.beans.value.ChangeListener<Object> moved = (o, a, b) -> place(false);
        private Runnable stop = () -> { };
        private boolean sliding;

        Glide(javafx.scene.layout.Pane bar) {
            this.bar = bar;
            glider.getStyleClass().add("glider");
            glider.setManaged(false);
            glider.setMouseTransparent(true);
            glider.setOpacity(0);
            bar.getStyleClass().add("glides");
            bar.getChildren().add(0, glider);
            javafx.beans.InvalidationListener draw = o -> glider.resizeRelocate(x.get(), y.get(), w.get(), h.get());
            for (javafx.beans.property.DoubleProperty p : new javafx.beans.property.DoubleProperty[]{x, y, w, h}) p.addListener(draw);
            bar.getChildren().forEach(this::watch);
            bar.getChildren().addListener((ListChangeListener<Node>) c -> {
                while (c.next()) c.getAddedSubList().forEach(this::watch);
            });
        }

        private void watch(Node n) {
            if (!(n instanceof javafx.scene.control.ToggleButton t)) return;
            t.selectedProperty().addListener((o, a, on) -> place(true));
            t.boundsInParentProperty().addListener(moved);
        }

        private javafx.scene.control.ToggleButton selected() {
            for (Node n : bar.getChildren()) {
                if (n instanceof javafx.scene.control.ToggleButton t && t.isSelected() && t.isVisible()) return t;
            }
            return null;
        }

        private void place(boolean animate) {
            if (sliding && !animate) return; // waehrend des Gleitens nicht dazwischenspringen
            javafx.scene.control.ToggleButton t = selected();
            stop.run();
            if (t == null || t.getWidth() <= 0) {
                sliding = false;
                glider.setOpacity(0);
                return;
            }
            Bounds b = t.getBoundsInParent();
            // Ohne Skalierung des Druckeffekts messen, sonst wird die Flaeche beim Klick kleiner
            double bw = t.getWidth();
            double bh = t.getHeight();
            double bx = b.getMinX() + (b.getWidth() - bw) / 2;
            double by = b.getMinY() + (b.getHeight() - bh) / 2;
            boolean wasShown = glider.getOpacity() > 0;
            if (animate && wasShown && Ui.animations()) {
                sliding = true;
                Runnable[] all = {
                        Ui.animate(x, bx, MS, () -> sliding = false), Ui.animate(y, by, MS, null),
                        Ui.animate(w, bw, MS, null), Ui.animate(h, bh, MS, null)};
                stop = () -> {
                    for (Runnable r : all) r.run();
                    sliding = false;
                };
            } else {
                x.set(bx);
                y.set(by);
                w.set(bw);
                h.set(bh);
                stop = () -> { };
            }
            glider.setOpacity(1);
        }
    }
}
