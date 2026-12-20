package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Bruecke fuer Debug-Adapter, die nur ueber stdin/stdout zuverlaessig laufen (netcoredbg stuerzt unter Windows im
 * Server-Modus ab). Laeuft im Terminal wie die Adapter der anderen Sprachen: lauscht auf einem Port, startet den
 * Adapter, reicht die Nachrichten in beide Richtungen durch und schreibt die Ausgabe des Programms ins Terminal.
 * Eingaben ins Programm gehen so nicht, stdin gehoert dem Adapter.
 *
 * <p>Aufruf: {@code java -cp … dev.gimbal.debug.DapRelay <port> <adapter> [argumente …]}
 */
public final class DapRelay {
    /** So lange wartet die Bruecke auf Gimbal. */
    static final int ACCEPT_MS = 60_000;
    private static final ObjectMapper JSON = new ObjectMapper();

    private DapRelay() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: DapRelay <port> <adapter> [args …]");
            System.exit(2);
        }
        System.exit(run(Integer.parseInt(args[0]), Arrays.asList(args).subList(1, args.length), System.out, System.err));
    }

    /** @return Exit-Code des Adapters, 1 wenn Gimbal nicht kam */
    static int run(int port, List<String> adapter, PrintStream out, PrintStream err) throws IOException, InterruptedException {
        Socket gimbal;
        try (ServerSocket server = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(ACCEPT_MS);
            gimbal = server.accept();
        } catch (java.net.SocketTimeoutException e) {
            err.println("Gimbal did not connect to the debugger.");
            return 1;
        }
        Process p = new ProcessBuilder(adapter).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        Thread toAdapter = Thread.ofPlatform().daemon().name("dap-relay-in").start(() -> {
            try (InputStream in = gimbal.getInputStream(); OutputStream to = p.getOutputStream()) {
                // Nach jedem Stueck weiterreichen: stdin des Adapters ist gepuffert, sonst bliebe die Anfrage dort liegen
                byte[] buffer = new byte[8192];
                for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                    to.write(buffer, 0, n);
                    to.flush();
                }
                // Gimbal hat die Verbindung geschlossen: dann endet auch der Adapter
            } catch (IOException ignored) {
                // Verbindung weg
            }
        });
        try (InputStream from = p.getInputStream(); OutputStream to = gimbal.getOutputStream()) {
            pump(from, to, out, err);
        } catch (IOException ignored) {
            // Gimbal oder Adapter weg
        } finally {
            gimbal.close();
        }
        if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
        toAdapter.interrupt();
        return p.exitValue();
    }

    /** Reicht jede Nachricht unveraendert weiter; was das Programm ausgibt, steht zusaetzlich im Terminal. */
    static void pump(InputStream from, OutputStream to, PrintStream out, PrintStream err) throws IOException {
        while (true) {
            byte[] message;
            try {
                message = read(from);
            } catch (EOFException e) {
                return;
            }
            to.write(("Content-Length: " + message.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            to.write(message);
            to.flush();
            show(message, out, err);
        }
    }

    static void show(byte[] message, PrintStream out, PrintStream err) {
        JsonNode m;
        try {
            m = JSON.readTree(message);
        } catch (IOException e) {
            return;
        }
        if (!"event".equals(m.path("type").asText()) || !"output".equals(m.path("event").asText())) return;
        String category = m.path("body").path("category").asText("console").toLowerCase(Locale.ROOT);
        String text = m.path("body").path("output").asText("");
        if ("stdout".equals(category)) {
            out.print(text);
            out.flush();
        } else if ("stderr".equals(category)) {
            err.print(text);
            err.flush();
        }
    }

    /** Eine DAP-Nachricht: Kopfzeilen bis zur Leerzeile, dann so viele Bytes, wie "Content-Length" sagt. */
    static byte[] read(InputStream in) throws IOException {
        int length = -1;
        while (true) {
            String line = line(in);
            if (line.isEmpty()) {
                if (length >= 0) break;
                continue;
            }
            int colon = line.indexOf(':');
            if (colon > 0 && "content-length".equalsIgnoreCase(line.substring(0, colon).strip())) {
                length = Integer.parseInt(line.substring(colon + 1).strip());
            }
        }
        byte[] body = in.readNBytes(length);
        if (body.length < length) throw new EOFException();
        return body;
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) throw new EOFException();
            if (c != '\r') b.write(c);
            if (b.size() > 1000) throw new IOException("Header too long");
        }
        return b.toString(StandardCharsets.US_ASCII);
    }
}
