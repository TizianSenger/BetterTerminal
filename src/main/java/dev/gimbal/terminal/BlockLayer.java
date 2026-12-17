package dev.gimbal.terminal;

import dev.gimbal.terminal.CommandBlocks.Block;
import dev.gimbal.terminal.CommandBlocks.State;
import dev.gimbal.theme.Theme;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.util.List;
import java.util.Objects;

/**
 * Macht die Befehle im Terminal sichtbar: farbiger Rand, Dauer und Ergebnis, Aktionen unter der Maus und beim Scrollen
 * die Befehlszeile oben festgehalten. Zeichnet nur um den Text herum; der gehoert der Shell.
 */
final class BlockLayer {
    private static final double BAR_X = 3;
    private static final double BAR_W = 3;
    private static final double RIGHT = 16;
    /** Erfolgreiche Befehle unter dieser Dauer bekommen keine Zeitangabe, sonst flimmert der rechte Rand vor Zahlen. */
    private static final long QUIET_MS = 1000;

    /** Was man mit einem Block tun kann. */
    interface Actions {
        void again(Block b);

        void copyCommand(Block b);

        void copyOutput(Block b);

        void showErrors(Block b);
    }

    /** Ausschnitt, der gerade zu sehen ist. */
    record Viewport(long top, int rows, long cursorRow, double width) {
        long bottom() {
            return top + rows - 1;
        }
    }

    private final CommandBlocks blocks = new CommandBlocks();
    private final TerminalPainter painter;
    private final Label status = Ui.label("", "small", "block-status");
    private final Button errors;
    private final Button again;
    private final HBox bar;
    private final Label stickyCommand = Ui.label("", "block-sticky-command");
    private final Label stickyStatus = Ui.label("", "small", "block-status");
    private final HBox sticky;
    private final Timeline clock;
    private final Text measure = new Text();
    private final Font font = Font.font("Segoe UI", 12);

    private Actions actions;
    private Color ok;
    private Color failed;
    private Color running;
    private Color quiet;
    private Color line;
    private Color lift;
    private Block hovered;
    private Block selected;
    private Block stuck;
    private long runningSince;

    BlockLayer(TerminalPainter painter, Runnable repaint, java.util.function.Consumer<Block> jump) {
        this.painter = painter;
        errors = Ui.iconButton("fth-alert-triangle", "Show error locations", () -> actions.showErrors(hovered));
        again = Ui.iconButton("fth-rotate-ccw", "Run again", () -> actions.again(hovered));
        bar = new HBox(1, status, errors, again,
                Ui.iconButton("fth-clipboard", "Copy output", () -> actions.copyOutput(hovered)),
                Ui.iconButton("fth-terminal", "Copy command", () -> actions.copyCommand(hovered)));
        bar.getStyleClass().add("block-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        stickyCommand.setMinWidth(0);
        sticky = new HBox(10, stickyCommand, Ui.spacer(), stickyStatus);
        sticky.getStyleClass().add("block-sticky");
        sticky.setAlignment(Pos.CENTER_LEFT);
        sticky.setOnMouseClicked(e -> jump.accept(stuck));
        stickyStatus.setMinWidth(Label.USE_PREF_SIZE);
        for (Node n : nodes()) {
            n.setManaged(false);
            n.setVisible(false);
            n.setCursor(Cursor.HAND);
            // Klicks auf die Leisten sollen im Terminal dahinter keine Auswahl beginnen
            n.addEventHandler(MouseEvent.ANY, e -> {
                if (e.getEventType() != MouseEvent.MOUSE_MOVED) e.consume();
            });
        }
        clock = new Timeline(new KeyFrame(Duration.seconds(1), e -> repaint.run()));
        clock.setCycleCount(Animation.INDEFINITE);
        measure.setFont(font);
    }

    List<Node> nodes() {
        return List.of(sticky, bar);
    }

    CommandBlocks blocks() { return blocks; }
    Block selected() { return selected; }
    void setActions(Actions a) { actions = a; }

    void apply(Theme t) {
        ok = Color.web(t.success(), 0.5);
        failed = Color.web(t.danger());
        running = Color.web(t.accent());
        quiet = Color.web(t.muted());
        line = Color.web(t.border());
        lift = Color.web(t.raised(), 0.45);
    }

    void started() {
        runningSince = System.nanoTime();
        clock.playFromStart();
    }

    void stopClock() {
        clock.stop();
    }

    /** @return true, wenn neu gezeichnet werden muss */
    boolean hover(Block b) {
        if (Objects.equals(hovered, b)) return false;
        hovered = b;
        return true;
    }

    boolean select(Block b) {
        if (Objects.equals(selected, b)) return false;
        selected = b;
        return true;
    }

    /** Alles ausblenden, z. B. waehrend vim den Bildschirm benutzt. */
    void hide() {
        nodes().forEach(n -> n.setVisible(false));
    }

    private static double y(Viewport v, long row, double cell) {
        return TerminalPainter.PAD + (row - v.top) * cell;
    }

    private long lastRow(Block b, Viewport v) {
        return b.running() ? Math.max(b.input(), v.cursorRow) : b.last();
    }

    /** Unter dem Text: Trennlinien, Rand und die Flaeche des Blocks unter der Maus. */
    void paintBehind(GraphicsContext g, Viewport v) {
        double cell = painter.cellHeight();
        for (Block b : blocks.all()) {
            long last = lastRow(b, v);
            if (last < v.top || b.first() > v.bottom()) continue;
            double from = y(v, Math.max(b.first(), v.top), cell);
            double to = y(v, Math.min(last, v.bottom()) + 1, cell);
            boolean lifted = b.equals(selected) || b.equals(hovered);
            if (lifted) {
                g.setFill(lift);
                g.fillRect(0, from, v.width, to - from);
            }
            if (b.first() > v.top) {
                g.setFill(line);
                g.fillRect(BAR_X, Math.round(from) - 1, v.width - BAR_X - RIGHT, 1);
            }
            g.setGlobalAlpha(lifted || b.state() != State.OK ? 1 : 0.8);
            g.setFill(color(b));
            g.fillRoundRect(BAR_X, from + 2, BAR_W, Math.max(2, to - from - 4), BAR_W, BAR_W);
            g.setGlobalAlpha(1);
        }
    }

    private Color color(Block b) {
        return switch (b.state()) {
            case RUNNING -> running;
            case OK -> ok;
            case FAILED -> failed;
            case STOPPED, UNKNOWN -> line;
        };
    }

    /** Ueber dem Text: Ergebnis am rechten Rand, wenn dort Platz ist. textEnd liefert das Ende des Textes einer Zeile. */
    void paintFront(GraphicsContext g, Viewport v, java.util.function.LongToDoubleFunction textEnd) {
        g.setFont(font);
        g.setFontSmoothingType(FontSmoothingType.GRAY);
        g.setTextAlign(TextAlignment.RIGHT);
        g.setTextBaseline(VPos.CENTER);
        double cell = painter.cellHeight();
        for (Block b : blocks.all()) {
            if (b.equals(hovered) || b.state() == State.OK && b.duration().toMillis() < QUIET_MS
                    || b.state() == State.UNKNOWN && b.duration().toMillis() < QUIET_MS) continue;
            String text = CommandBlocks.describe(b, elapsed());
            measure.setText(text);
            double left = v.width - RIGHT - measure.getLayoutBounds().getWidth() - 12;
            for (long row = b.first(); row <= b.input(); row++) {
                if (row < v.top || row > v.bottom() || textEnd.applyAsDouble(row) > left) continue;
                g.setFill(b.state() == State.FAILED ? failed : b.running() ? running : quiet);
                g.fillText(text, v.width - RIGHT, y(v, row, cell) + cell / 2);
                break;
            }
        }
        g.setTextAlign(TextAlignment.LEFT);
        g.setTextBaseline(VPos.BASELINE);
    }

    private java.time.Duration elapsed() {
        return java.time.Duration.ofNanos(System.nanoTime() - runningSince);
    }

    /** Legt die Leisten an ihre Stelle. */
    void place(Viewport v) {
        if (blocks.running().isEmpty()) clock.stop();
        stuck = blocks.at(v.top).filter(b -> b.input() < v.top).orElse(null);
        sticky.setVisible(stuck != null);
        double stickyHeight = 0;
        if (stuck != null) {
            stickyCommand.setText(stuck.command());
            describe(stickyStatus, stuck);
            stickyHeight = Math.ceil(painter.cellHeight()) + 8;
            sticky.resizeRelocate(0, 0, v.width - 12, stickyHeight);
            sticky.layout();
        }
        boolean show = hovered != null && !hovered.running() && blocks.all().contains(hovered) && hovered.first() <= v.bottom();
        bar.setVisible(show);
        if (!show) return;
        describe(status, hovered);
        errors.setVisible(hovered.state() == State.FAILED || hovered.state() == State.UNKNOWN);
        errors.setManaged(errors.isVisible());
        bar.applyCss();
        double w = Math.ceil(bar.prefWidth(-1));
        double h = Math.ceil(bar.prefHeight(-1));
        double top = y(v, hovered.first(), painter.cellHeight()) + (painter.cellHeight() - h) / 2;
        bar.resizeRelocate(v.width - RIGHT - w, Math.max(stuck != null && stuck.equals(hovered) ? (stickyHeight - h) / 2 : 2, top), w, h);
        bar.layout();
        stickyStatus.setVisible(!hovered.equals(stuck));
    }

    private void describe(Label l, Block b) {
        l.setVisible(true);
        l.setText(CommandBlocks.describe(b, elapsed()));
        l.getStyleClass().removeAll("failed", "running");
        if (b.state() == State.FAILED) l.getStyleClass().add("failed");
        if (b.running()) l.getStyleClass().add("running");
    }

    void setAgainEnabled(boolean on) {
        again.setDisable(!on);
    }
}
