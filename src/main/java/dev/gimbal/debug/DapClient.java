package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.gimbal.core.Json;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Spricht das Debug Adapter Protocol: JSON-Nachrichten mit einer Kopfzeile "Content-Length". Antworten kommen als
 * Future zurueck, Ereignisse und Rueckfragen des Adapters gehen an den {@link Handler}, beides auf dem Lese-Thread.
 */
final class DapClient implements Closeable {
    private static final Logger LOG = Logger.getLogger(DapClient.class.getName());
    /** Groesser ist keine echte Nachricht; schuetzt vor einem Adapter, der Unsinn schickt. */
    private static final int MAX_MESSAGE = 64 * 1024 * 1024;
    /** Mit -Dgimbal.dap.trace=true steht jede Nachricht auf stderr; hilft, wenn ein Adapter sich anders verhaelt. */
    private static final boolean TRACE = Boolean.getBoolean("gimbal.dap.trace");

    interface Handler {
        void event(String event, JsonNode body);

        /** Rueckfrage des Adapters, etwa "startDebugging"; die Future liefert den Inhalt der Antwort. */
        CompletableFuture<Object> request(String command, JsonNode arguments);

        /** Die Verbindung ist zu, von welcher Seite auch immer. */
        void closed();
    }

    /** Der Adapter hat eine Anfrage abgelehnt. */
    static final class Refused extends Exception {
        Refused(String message) {
            super(message);
        }
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Handler handler;
    private final AtomicInteger seq = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private volatile boolean closed;

    private DapClient(Socket socket, Handler handler) throws IOException {
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream());
        this.out = socket.getOutputStream();
        this.handler = handler;
    }

    /**
     * Verbindet sich, sobald jemand auf dem Port lauscht; Adapter und Programme brauchen nach dem Start etwas Zeit.
     *
     * @param alive false = aufgeben, etwa weil das Programm schon zu Ende ist
     */
    static DapClient connect(String host, int port, int seconds, java.util.function.BooleanSupplier alive, Handler handler) throws IOException {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        IOException last = null;
        while (System.nanoTime() < end && alive.getAsBoolean()) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(host, port), 1000);
                s.setTcpNoDelay(true);
                DapClient c = new DapClient(s, handler);
                Thread.ofPlatform().daemon().name("dap-read").start(c::read);
                return c;
            } catch (IOException e) {
                last = e;
                s.close();
                try {
                    Thread.sleep(150);
                } catch (InterruptedException x) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", x);
                }
            }
        }
        throw last != null ? last : new IOException("The program ended before the debugger could connect.");
    }

    /** Schickt eine Anfrage; die Future endet mit {@link Refused}, wenn der Adapter sie ablehnt. */
    CompletableFuture<JsonNode> request(String command, Object arguments) {
        CompletableFuture<JsonNode> answer = new CompletableFuture<>();
        if (closed) {
            answer.completeExceptionally(new IOException("The debugger is no longer connected."));
            return answer;
        }
        int id = seq.incrementAndGet();
        pending.put(id, answer);
        ObjectNode m = Json.MAPPER.createObjectNode();
        m.put("seq", id);
        m.put("type", "request");
        m.put("command", command);
        if (arguments != null) m.set("arguments", Json.MAPPER.valueToTree(arguments));
        try {
            send(m);
        } catch (IOException e) {
            pending.remove(id);
            answer.completeExceptionally(e);
        }
        return answer;
    }

    private void respond(JsonNode request, boolean success, Object body, String message) {
        ObjectNode m = Json.MAPPER.createObjectNode();
        m.put("seq", seq.incrementAndGet());
        m.put("type", "response");
        m.put("request_seq", request.path("seq").asInt());
        m.put("command", request.path("command").asText());
        m.put("success", success);
        if (!success) m.put("message", message);
        if (body != null) m.set("body", Json.MAPPER.valueToTree(body));
        try {
            send(m);
        } catch (IOException e) {
            LOG.log(Level.FINE, "Antwort nicht gesendet", e);
        }
    }

    private void send(JsonNode message) throws IOException {
        byte[] body = Json.MAPPER.writeValueAsBytes(message);
        if (TRACE) System.err.println("DAP " + socket.getPort() + " -> " + message);
        byte[] head = ("Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        synchronized (out) {
            out.write(head);
            out.write(body);
            out.flush();
        }
    }

    // ---------------------------------------------------------------- Lesen

    private void read() {
        try {
            while (!closed) {
                int length = header();
                byte[] body = in.readNBytes(length);
                if (body.length < length) throw new EOFException();
                JsonNode message = Json.MAPPER.readTree(body);
                if (TRACE) System.err.println("DAP " + socket.getPort() + " <- " + message);
                dispatch(message);
            }
        } catch (IOException | RuntimeException e) {
            if (!closed) LOG.log(Level.FINE, "Verbindung zum Debug-Adapter beendet", e);
        } finally {
            close();
        }
    }

    /** Liest die Kopfzeilen bis zur Leerzeile und gibt die Laenge des Inhalts zurueck. */
    private int header() throws IOException {
        int length = -1;
        while (true) {
            String line = line();
            if (line.isEmpty()) {
                if (length >= 0) return length;
                continue; // Leerzeilen zwischen Nachrichten
            }
            int colon = line.indexOf(':');
            if (colon > 0 && "content-length".equals(line.substring(0, colon).strip().toLowerCase(Locale.ROOT))) {
                try {
                    length = Integer.parseInt(line.substring(colon + 1).strip());
                } catch (NumberFormatException e) {
                    throw new IOException("Bad header: " + line, e);
                }
                if (length < 0 || length > MAX_MESSAGE) throw new IOException("Bad length: " + length);
            }
        }
    }

    private String line() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) throw new EOFException();
            if (c != '\r') b.write(c);
            if (b.size() > 1000) throw new IOException("Header too long");
        }
        return b.toString(StandardCharsets.US_ASCII);
    }

    private void dispatch(JsonNode m) {
        switch (m.path("type").asText()) {
            case "response" -> {
                CompletableFuture<JsonNode> f = pending.remove(m.path("request_seq").asInt());
                if (f == null) return;
                if (m.path("success").asBoolean()) f.complete(m.path("body"));
                else f.completeExceptionally(new Refused(refusal(m)));
            }
            case "event" -> handler.event(m.path("event").asText(), m.path("body"));
            case "request" -> handler.request(m.path("command").asText(), m.path("arguments")).whenComplete((body, error) -> {
                if (error == null) respond(m, true, body, "");
                else respond(m, false, null, error.getMessage() == null ? "Not supported" : error.getMessage());
            });
            default -> LOG.fine("Unbekannte Nachricht: " + m);
        }
    }

    /** Die Meldung eines Adapters steht mal in "message", mal ausfuehrlicher in body.error.format. */
    private static String refusal(JsonNode m) {
        String format = m.path("body").path("error").path("format").asText("");
        if (!format.isEmpty()) {
            JsonNode vars = m.path("body").path("error").path("variables");
            for (var e : vars.properties()) {
                format = format.replace("{" + e.getKey() + "}", e.getValue().asText());
            }
            return format;
        }
        return m.path("message").asText("refused");
    }

    boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            socket.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Schon zu", e);
        }
        IOException gone = new IOException("The debugger is no longer connected.");
        pending.values().forEach(f -> f.completeExceptionally(gone));
        pending.clear();
        handler.closed();
    }
}
