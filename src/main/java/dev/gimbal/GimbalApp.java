package dev.gimbal;

import dev.gimbal.companion.Companion;
import dev.gimbal.core.AppDirs;
import dev.gimbal.core.Http;
import dev.gimbal.core.Settings;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.GimbalExtension;
import dev.gimbal.terminal.ConsoleSignals;
import dev.gimbal.theme.NativeWindow;
import dev.gimbal.ui.MainWindow;
import dev.gimbal.ui.Ui;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Baut die App zusammen: Dienste, Erweiterungen, Fenster. */
public class GimbalApp extends Application {
    private static final Logger LOG = Logger.getLogger(GimbalApp.class.getName());

    protected AppContext app;
    protected MainWindow window;
    Companion companion;
    private FreezeWatch freezeWatch;

    @Override
    public void start(Stage stage) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> LOG.log(Level.SEVERE, "Unerwarteter Fehler in " + t.getName(), e));
        Http.useSystemProxy();
        for (String style : new String[]{"Regular", "Bold", "Italic", "BoldItalic"}) {
            Font.loadFont(GimbalApp.class.getResourceAsStream("/dev/gimbal/fonts/CascadiaMono-" + style + ".ttf"), 14);
        }
        app = new AppContext(AppDirs.standard());
        app.actions.log("started Gimbal");
        Ui.setAnimations(app.prefs().appearance.animations);
        app.settings.onChange(s -> Ui.setAnimations(s.appearance.animations));
        ConsoleSignals.enableCtrlC();
        app.shells.detect(app.dirs.root().resolve("shell"));
        new BuiltinExtension().register(app);
        loadExtensions();

        app.prompt.start();
        window = new MainWindow(app, getHostServices());
        Settings.Window prefs = app.prefs().window;
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(window, Math.min(prefs.width, screen.getWidth()), Math.min(prefs.height, screen.getHeight() - 40));
        scene.setFill(Color.web(app.themes.current().bg()));
        app.themes.attach(scene);
        dev.gimbal.ui.Motion.install(scene);
        app.themes.currentProperty().addListener((o, a, t) -> {
            scene.setFill(Color.web(t.bg()));
            NativeWindow.applyTheme(stage, t);
        });

        stage.setTitle("Gimbal");
        for (int size : new int[]{16, 24, 32, 48, 64, 256}) {
            stage.getIcons().add(new Image(GimbalApp.class.getResourceAsStream("/dev/gimbal/icon/gimbal-" + size + ".png")));
        }
        stage.setMinWidth(480);
        stage.setMinHeight(360);
        stage.setScene(scene);
        stage.setMaximized(prefs.maximized);
        stage.focusedProperty().addListener((o, a, focused) -> {
            app.git.setWindowFocused(focused);
            if (focused) window.refreshShown();
        });
        stage.setOnCloseRequest(e -> {
            if (window.confirmExit()) rememberSize(stage, scene);
            else e.consume();
        });
        stage.show();
        NativeWindow.applyTheme(stage, app.themes.current());
        window.titleBar(stage);
        app.git.start();
        window.openInitialTabs();
        // Offen sagen, wie lange der Start gedauert hat; mit AppCDS ab dem zweiten Start spuerbar kuerzer
        long millis = System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime();
        app.activity.note(String.format(java.util.Locale.ROOT, "Started in %.1f s", millis / 1000.0));
        companion = new Companion(app);
        // Haengt das Fenster, schreibt der Waechter auf, woran; danach steht es in der Leiste unten
        freezeWatch = new FreezeWatch(app.dirs.logs(), app.actions::recent, app.activity::note);
        freezeWatch.start();
        SingleInstance.current().ifPresent(i -> i.ready(shown -> Platform.runLater(() -> {
            window.bringToFront(null);
            shown.run();
        })));
    }

    private void loadExtensions() {
        List<ServiceLoader.Provider<GimbalExtension>> found = List.of();
        try {
            found = ServiceLoader.load(GimbalExtension.class).stream().toList();
        } catch (ServiceConfigurationError e) {
            LOG.log(Level.WARNING, "Erweiterungen nicht lesbar", e);
        }
        for (ServiceLoader.Provider<GimbalExtension> extension : found) {
            try {
                extension.get().register(app);
            } catch (RuntimeException | ServiceConfigurationError | LinkageError e) { // etwa fuer eine aeltere Version gebaut
                LOG.log(Level.WARNING, "Erweiterung uebersprungen: " + extension.type().getName(), e);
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
    @SuppressWarnings("PMD.DoNotTerminateVM") // bewusst: haengende Hintergrundarbeit darf das Beenden nicht blockieren
    public void stop() {
        if (freezeWatch != null) freezeWatch.stop();
        SingleInstance.current().ifPresent(SingleInstance::stopListening);
        companion.stop();
        app.git.stop();
        app.history.save();
        app.recentFiles.save();
        window.shutdown();
        app.lsp.shutdown();
        app.prompt.stop();
        app.settings.flush();
        app.actions.log("quit Gimbal");
        app.actions.close();
        SingleInstance.current().ifPresent(SingleInstance::release);
        // Eine haengende Hintergrundaufgabe (z. B. ein Netzlaufwerk) soll das Beenden nicht blockieren.
        Thread.ofPlatform().daemon().start(() -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                // dann eben sofort
            }
            Runtime.getRuntime().halt(0);
        });
    }
}
