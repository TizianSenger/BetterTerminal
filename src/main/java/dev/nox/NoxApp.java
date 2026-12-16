package dev.nox;

import dev.nox.core.AppDirs;
import dev.nox.core.Settings;
import dev.nox.ext.AppContext;
import dev.nox.ext.BuiltinExtension;
import dev.nox.ext.NoxExtension;
import dev.nox.terminal.ConsoleSignals;
import dev.nox.theme.NativeWindow;
import dev.nox.ui.MainWindow;
import dev.nox.ui.Ui;
import javafx.application.Application;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Baut die App zusammen: Dienste, Erweiterungen, Fenster. */
public class NoxApp extends Application {
    private static final Logger LOG = Logger.getLogger(NoxApp.class.getName());

    protected AppContext app;
    protected MainWindow window;

    @Override
    public void start(Stage stage) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> LOG.log(Level.SEVERE, "Unerwarteter Fehler in " + t.getName(), e));
        app = new AppContext(AppDirs.standard());
        Ui.setAnimations(app.prefs().appearance.animations);
        app.settings.onChange(s -> Ui.setAnimations(s.appearance.animations));
        ConsoleSignals.enableCtrlC();
        app.shells.detect();
        new BuiltinExtension().register(app);
        loadExtensions();

        window = new MainWindow(app, getHostServices());
        Settings.Window prefs = app.prefs().window;
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(window, Math.min(prefs.width, screen.getWidth()), Math.min(prefs.height, screen.getHeight() - 40));
        scene.setFill(Color.web(app.themes.current().bg()));
        app.themes.attach(scene);
        app.themes.currentProperty().addListener((o, a, t) -> {
            scene.setFill(Color.web(t.bg()));
            NativeWindow.applyTheme(stage, t);
        });

        stage.setTitle("Nox");
        for (int size : new int[]{32, 256}) {
            stage.getIcons().add(new Image(NoxApp.class.getResourceAsStream("/dev/nox/icon/nox-" + size + ".png")));
        }
        stage.setMinWidth(720);
        stage.setMinHeight(460);
        stage.setScene(scene);
        stage.setMaximized(prefs.maximized);
        stage.focusedProperty().addListener((o, a, focused) -> app.git.setWindowFocused(focused));
        stage.setOnCloseRequest(e -> {
            if (window.confirmExit()) rememberSize(stage, scene);
            else e.consume();
        });
        stage.show();
        NativeWindow.applyTheme(stage, app.themes.current());
        app.git.start();
        window.openInitialTabs();
    }

    private void loadExtensions() {
        for (NoxExtension extension : ServiceLoader.load(NoxExtension.class)) {
            try {
                extension.register(app);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "Erweiterung uebersprungen: " + extension.getClass().getName(), e);
            }
        }
    }

    private void rememberSize(Stage stage, Scene scene) {
        app.settings.updateQuietly(s -> {
            s.window.maximized = stage.isMaximized();
            if (stage.isMaximized()) return;
            s.window.width = scene.getWidth();
            s.window.height = scene.getHeight();
        });
    }

    @Override
    public void stop() {
        app.git.stop();
        app.history.save();
        window.shutdown();
        // Eine haengende Hintergrundaufgabe (z. B. ein Netzlaufwerk) soll das Beenden nicht blockieren.
        Thread.ofPlatform().daemon().start(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                // dann eben sofort
            }
            Runtime.getRuntime().halt(0);
        });
    }
}
