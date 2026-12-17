package dev.gimbal;

import dev.gimbal.theme.NativeWindow;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Je Profil laeuft nur ein Gimbal; zwei wuerden sich Einstellungen, Tabs und Entwuerfe ueberschreiben. Ein zweiter Start
 * holt das vorhandene Fenster nach vorn. Die Sperre gibt das Betriebssystem auch nach einem Absturz frei.
 */
final class SingleInstance {
    private static final Logger LOG = Logger.getLogger(SingleInstance.class.getName());
    private static final int SHOWN = 'G';
    private static SingleInstance current;

    private final FileChannel channel;
    private final ServerSocket server;
    /** Holt das Fenster nach vorn und ruft danach auf, was es bekommt. Erst da, wenn das Fenster steht. */
    private final CompletableFuture<Consumer<Runnable>> window = new CompletableFuture<>();

    private SingleInstance(FileChannel channel, Path folder) throws IOException {
        this.channel = channel;
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Files.writeString(folder.resolve("instance.port"), String.valueOf(server.getLocalPort()));
        Thread.ofPlatform().daemon().name("single-instance").start(this::listen);
    }

    /**
     * Leer, wenn schon ein Gimbal laeuft und sich gezeigt hat. Antwortet das andere nicht, etwa weil es haengt, startet
     * nach der Wartezeit trotzdem ein neues.
     */
    static Optional<SingleInstance> claim(Path folder, Duration patience) throws IOException {
        long end = System.nanoTime() + patience.toNanos();
        FileChannel channel = FileChannel.open(folder.resolve("instance.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        while (!lock(channel) && System.nanoTime() < end) {
            if (show(folder, (int) Math.max(1, (end - System.nanoTime()) / 1_000_000))) {
                channel.close();
                return Optional.empty();
            }
            try {
                Thread.sleep(150); // beendet sich vielleicht gerade
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return Optional.of(new SingleInstance(channel, folder));
    }

    private static boolean lock(FileChannel channel) throws IOException {
        try {
            FileLock lock = channel.tryLock();
            return lock != null;
        } catch (OverlappingFileLockException e) {
            return false; // im selben Prozess, nur in Tests
        }
    }

    private static boolean show(Path folder, int timeout) {
        try (Socket s = new Socket()) {
            int port = Integer.parseInt(Files.readString(folder.resolve("instance.port")).strip());
            NativeWindow.allowOthersToFront();
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), Math.min(1000, timeout));
            s.setSoTimeout(timeout);
            return s.getInputStream().read() == SHOWN;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    @SuppressWarnings("PMD.CloseResource") // schliesst sich mit der Antwort
    private void listen() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                window.thenAccept(w -> w.accept(() -> answer(s)));
            } catch (IOException e) {
                if (!server.isClosed()) LOG.log(Level.FINE, "Zweiter Start nicht beantwortet", e);
            }
        }
    }

    private static void answer(Socket socket) {
        try (socket) {
            socket.getOutputStream().write(SHOWN);
        } catch (IOException e) {
            LOG.log(Level.FINE, "Zweiter Start wartet nicht mehr", e);
        }
    }

    /** Ab jetzt kann sich das Fenster zeigen. */
    void ready(Consumer<Runnable> show) {
        window.complete(show);
    }

    /** Beim Beenden zuerst: Ab jetzt wartet ein zweiter Start, bis die Sperre frei ist. */
    void stopListening() {
        try {
            server.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Anschluss nicht geschlossen", e);
        }
    }

    /** Zuletzt, wenn alles gespeichert ist. */
    void release() {
        stopListening();
        try {
            channel.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Sperre nicht freigegeben", e);
        }
    }

    /** Die Sperre dieses Prozesses; leer in Tests und beim Start ohne Launcher. */
    static Optional<SingleInstance> current() {
        return Optional.ofNullable(current);
    }

    static void setCurrent(SingleInstance instance) {
        current = instance;
    }
}
