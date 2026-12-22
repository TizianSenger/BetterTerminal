package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Verbindet Gimbal per TCP mit einem Debug-Adapter, der nur ueber eine benannte Pipe spricht, etwa die PowerShell Editor
 * Services. Welche Pipe, schreibt der Adapter beim Start in eine Datei ({@code debugServicePipeName}); bis sie da ist,
 * wartet die Bruecke. Unter Windows ist es eine Pipe, sonst ein Unix-Socket.
 *
 * <p>Die Pipe wird mit überlappender Ein- und Ausgabe geoeffnet ({@link AsynchronousFileChannel}): Mit einem normalen
 * Datei-Handle blockierte ein wartendes Lesen jedes Schreiben, und beide Seiten warteten aufeinander.
 */
final class PipeBridge {
    private static final Logger LOG = Logger.getLogger(PipeBridge.class.getName());

    private final ServerSocket server;
    private final Path session;
    private final Duration patience;

    private PipeBridge(ServerSocket server, Path session, Duration patience) {
        this.server = server;
        this.session = session;
        this.patience = patience;
    }

    /** Lauscht sofort auf einem freien Port; die erste Verbindung wird mit der Pipe aus der Datei verbunden. */
    static PipeBridge start(Path session, Duration patience) throws IOException {
        ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        s.setSoTimeout((int) patience.toMillis());
        PipeBridge b = new PipeBridge(s, session, patience);
        Thread.ofPlatform().daemon().name("pipe-bridge").start(b::serve);
        return b;
    }

    int port() {
        return server.getLocalPort();
    }

    private void serve() {
        try (ServerSocket s = server; Socket gimbal = s.accept()) {
            String pipe = pipeName(session, patience);
            if (isWindows()) {
                try (AsynchronousFileChannel channel = AsynchronousFileChannel.open(Path.of(pipe), StandardOpenOption.READ, StandardOpenOption.WRITE)) {
                    pump(gimbal, new PipeIn(channel), new PipeOut(channel));
                }
            } else {
                try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
                    channel.connect(UnixDomainSocketAddress.of(pipe));
                    pump(gimbal, Channels.newInputStream(channel), Channels.newOutputStream(channel));
                }
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Debug-Pipe nicht verbunden", e);
        }
    }

    /** Beide Richtungen, bis eine Seite zumacht. */
    private static void pump(Socket gimbal, InputStream fromAdapter, OutputStream toAdapter) throws IOException {
        Thread up = Thread.ofPlatform().daemon().name("pipe-bridge-in").start(() -> {
            try {
                gimbal.getInputStream().transferTo(toAdapter);
            } catch (IOException ignored) {
                // eine Seite ist zu
            }
        });
        try {
            byte[] buffer = new byte[65536];
            OutputStream out = gimbal.getOutputStream();
            for (int n = fromAdapter.read(buffer); n >= 0; n = fromAdapter.read(buffer)) {
                out.write(buffer, 0, n);
                out.flush();
            }
        } finally {
            up.interrupt();
        }
    }

    /** Der Name der Pipe aus der Datei des Adapters; wartet, bis er dort steht. */
    static String pipeName(Path session, Duration patience) throws IOException {
        long end = System.nanoTime() + patience.toNanos();
        while (true) {
            if (Files.isRegularFile(session)) {
                try {
                    JsonNode n = Json.MAPPER.readTree(session.toFile());
                    String name = n.path("debugServicePipeName").asText("");
                    if (!name.isEmpty()) return name;
                    if ("failed".equals(n.path("status").asText())) throw new IOException("The debugger did not start: " + n.path("reason").asText(""));
                } catch (com.fasterxml.jackson.core.JacksonException e) {
                    // noch halb geschrieben
                }
            }
            if (System.nanoTime() > end) throw new IOException("The debugger did not say where to connect");
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Cancelled", e);
            }
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    /** Lesen aus der Pipe; die Position zaehlt bei Pipes nicht. */
    private static final class PipeIn extends InputStream {
        private final AsynchronousFileChannel channel;

        PipeIn(AsynchronousFileChannel channel) {
            this.channel = channel;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            try {
                return channel.read(ByteBuffer.wrap(b, off, len), 0).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (ExecutionException e) {
                return -1; // Pipe geschlossen
            }
        }
    }

    private static final class PipeOut extends OutputStream {
        private final AsynchronousFileChannel channel;

        PipeOut(AsynchronousFileChannel channel) {
            this.channel = channel;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            ByteBuffer buffer = ByteBuffer.wrap(b, off, len);
            try {
                while (buffer.hasRemaining()) channel.write(buffer, 0).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (ExecutionException e) {
                throw new IOException(e.getCause());
            }
        }
    }
}
