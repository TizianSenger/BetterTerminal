package dev.gimbal.terminal;

import com.jediterm.terminal.TerminalColor;
import com.jediterm.terminal.TextStyle;
import dev.gimbal.core.Settings;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import javafx.animation.Timeline;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.FontSmoothingType;

import java.time.Duration;
import java.util.List;

/**
 * Beispiel fuer die Einstellungen, gezeichnet mit denselben Klassen wie das echte Terminal, aber ohne Shell dahinter.
 * Die Hoehe ist fest, damit der Regler beim Ziehen nicht wegrutscht; bei grosser Schrift bleiben die unteren Zeilen stehen.
 */
public final class TerminalPreview extends Region {
    private static final double HEIGHT = 150;
    private static final String PROMPT = "~/project> ";
    private static final int GREEN = 2;
    private static final int RED = 1;
    private static final int YELLOW = 3;

    /** Ein Stueck Text. @param color Nummer der ANSI-Farbe, negativ = normale Schriftfarbe */
    private record Part(String text, int color) {
        TextStyle style() {
            return color < 0 ? TextStyle.EMPTY : new TextStyle(TerminalColor.index(color), null);
        }
    }

    private static final List<List<Part>> LINES = List.of(
            command("npm test"),
            List.of(new Part("PASS ", GREEN), new Part("48 tests", -1)),
            command("git psuh"),
            List.of(new Part("git: 'psuh' is not a git command", RED)),
            command(""));

    private final AppContext app;
    private final Canvas canvas = new Canvas();
    private final Rectangle cursor = new Rectangle();
    private final Timeline blink = new Timeline();
    private final TerminalPainter painter = new TerminalPainter(() ->
            getScene() == null || getScene().getWindow() == null ? 1 : getScene().getWindow().getOutputScaleX());
    private final BlockLayer layer = new BlockLayer(painter, this::requestLayout, b -> { });

    public TerminalPreview(AppContext app) {
        this.app = app;
        getStyleClass().add("settings-preview");
        cursor.setManaged(false);
        getChildren().addAll(canvas, cursor);
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        setAccessibleText("Preview of the terminal");
        finished(0, "npm test", 0, Duration.ofMillis(2400));
        finished(2, "git psuh", 1, Duration.ofMillis(40));
        Ui.whileShown(this, () -> {
            apply();
            Runnable unsubscribe = app.settings.onChange(s -> apply());
            return () -> {
                unsubscribe.run();
                blink.stop();
            };
        });
    }

    private static List<Part> command(String text) {
        return List.of(new Part(PROMPT, YELLOW), new Part(text, -1));
    }

    private void finished(int row, String command, int exitCode, Duration duration) {
        layer.blocks().started(row, 0, row, PROMPT + command);
        layer.blocks().finished(row + 2, PROMPT + command, command, exitCode, true, duration);
    }

    private void apply() {
        painter.apply(app.prefs(), app.themes.current());
        layer.apply(app.themes.current());
        cursor.setFill(Color.web(app.themes.current().cursor()));
        TerminalView.blink(blink, cursor, app.prefs().terminal.cursorStyle, app.prefs().terminal.cursorBlink);
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        double inset = 1; // der Rand gehoert dem Stylesheet
        canvas.relocate(inset, inset);
        canvas.setWidth(Math.max(0, getWidth() - 2 * inset));
        canvas.setHeight(getHeight() - 2 * inset);
        paint();
    }

    private void paint() {
        Settings.Terminal prefs = app.prefs().terminal;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(painter.background());
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        g.setFontSmoothingType(FontSmoothingType.LCD);
        int rows = Math.max(1, Math.min(LINES.size(), (int) ((canvas.getHeight() - 2 * TerminalPainter.PAD) / painter.cellHeight())));
        int top = LINES.size() - rows;
        BlockLayer.Viewport port = new BlockLayer.Viewport(top, rows, LINES.size() - 1L, canvas.getWidth());
        if (prefs.blocks) layer.paintBehind(g, port);
        for (int row = 0; row < rows; row++) {
            int col = 0;
            for (Part p : LINES.get(top + row)) {
                painter.paintText(g, p.text(), p.style(), col, TerminalPainter.PAD + row * painter.cellHeight());
                col += p.text().length();
            }
        }
        if (prefs.blocks) layer.paintFront(g, port, row -> painter.x(length((int) row)));
        painter.shape(cursor, prefs.cursorStyle);
        cursor.setX(canvas.getLayoutX() + painter.x(length(LINES.size() - 1)));
        cursor.setY(canvas.getLayoutY() + painter.cursorY(rows - 1, prefs.cursorStyle));
    }

    private static int length(int row) {
        return LINES.get(row).stream().mapToInt(p -> p.text().length()).sum();
    }
}
