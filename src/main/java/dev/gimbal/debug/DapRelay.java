package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Bruecke fuer Debug-Adapter, die nur ueber stdin/stdout zuverlaessig laufen (netcoredbg stuerzt unter Windows im
 * Server-Modus ab). Laeuft im Terminal wie die Adapter der anderen Sprachen: lauscht auf einem Port, startet den
 * Adapter, reicht die Nachrichten in beide Richtungen durch und schreibt die Ausgabe des Programms ins Terminal.
 *
 * <p>Mit {@code --start} startet die Bruecke das .NET-Programm selbst, mit dem Terminal als Konsole: So liest
 * {@code Console.ReadLine} die Eingaben im Terminal, waehrend der Adapter stdin fuer die Nachrichten braucht. Ein
 * Startup-Hook haelt das Programm vor {@code Main} fest. Aus Gimbals "launch" wird ein "attach" an dieses Programm, und
 * erst wenn "configurationDone" beantwortet ist, also alle Haltepunkte stehen, laeuft es los.
 *
 * <p>Aufruf: {@code java -cp … dev.gimbal.debug.DapRelay <port> [--start <hook.dll> <programm> [argumente …] --] <adapter> [argumente …]}
 */
public final class DapRelay {
    /** So lange wartet die Bruecke auf Gimbal. */
    static final int ACCEPT_MS = 60_000;
    /** Umgebungsvariable mit der Datei, deren Erscheinen den Startup-Hook loslaesst. */
    static final String GO = "GIMBAL_DEBUG_GO";
    private static final ObjectMapper JSON = new ObjectMapper();

    private DapRelay() {}

    /** Was die Befehlszeile sagt. @param program null = der Adapter startet das Programm */
    record Call(int port, List<String> program, List<String> adapter) {}

    public static void main(String[] args) throws Exception {
        Call c = parse(args);
        if (c == null) {
            System.err.println("Usage: DapRelay <port> [--start <hook.dll> <program> [args …] --] <adapter> [args …]");
            System.exit(2);
        }
        System.exit(run(c.port(), c.program(), c.adapter(), System.out, System.err));
    }

    /** @return null bei einer unvollstaendigen Befehlszeile */
    static Call parse(String[] args) {
        List<String> all = Arrays.asList(args);
        List<String> program = null;
        int adapter = 1;
        if (all.size() > 1 && "--start".equals(all.get(1))) {
            int end = all.indexOf("--");
            if (end < 0) end = all.size();
            program = all.subList(2, end);
            adapter = end + 1;
        }
        if (args.length < 2 || adapter >= all.size() || program != null && program.size() < 2 || !args[0].matches("\\d{1,5}")) return null;
        return new Call(Integer.parseInt(args[0]), program, all.subList(adapter, all.size()));
    }

    /** @return Exit-Code des Adapters, 1 wenn Gimbal nicht kam */
    static int run(int port, List<String> adapter, PrintStream out, PrintStream err) throws IOException, InterruptedException {
        return run(port, null, adapter, out, err);
    }

    /** @param program null = der Adapter startet das Programm selbst; sonst Startup-Hook, Programm und Argumente */
    static int run(int port, List<String> program, List<String> adapter, PrintStream out, PrintStream err) throws IOException, InterruptedException {
        Socket gimbal;
        try (ServerSocket server = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(ACCEPT_MS);
            gimbal = server.accept();
        } catch (java.net.SocketTimeoutException e) {
            err.println("Gimbal did not connect to the debugger.");
            return 1;
        }
        Held held = program == null ? null : Held.start(Path.of(program.get(0)), program.subList(1, program.size()));
        Process p = new ProcessBuilder(adapter).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        Thread toAdapter = Thread.ofPlatform().daemon().name("dap-relay-in").start(() -> {
            try (InputStream in = gimbal.getInputStream(); OutputStream to = p.getOutputStream()) {
                if (held == null) copy(in, to);
                else forward(in, to, held.process.pid());
                // Gimbal hat die Verbindung geschlossen: dann endet auch der Adapter
            } catch (IOException ignored) {
                // Verbindung weg
            }
        });
        try (InputStream from = p.getInputStream(); OutputStream to = gimbal.getOutputStream()) {
            pump(from, to, out, err, held);
        } catch (IOException ignored) {
            // Gimbal oder Adapter weg
        } finally {
            gimbal.close();
            if (held != null) held.end(); // nach "attach" liefe es sonst weiter
        }
        if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
        toAdapter.interrupt();
        return p.exitValue();
    }

    /** Nach jedem Stueck weiterreichen: stdin des Adapters ist gepuffert, sonst bliebe die Anfrage dort liegen. */
    private static void copy(InputStream in, OutputStream to) throws IOException {
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            to.write(buffer, 0, n);
            to.flush();
        }
    }

    /** Von Gimbal zum Adapter, wenn die Bruecke das Programm gestartet hat: Aus "launch" wird "attach" an dieses Programm. */
    static void forward(InputStream in, OutputStream to, long pid) throws IOException {
        while (true) {
            byte[] message;
            try {
                message = read(in);
            } catch (EOFException e) {
                return;
            }
            message = attachInstead(message, pid);
            to.write(("Content-Length: " + message.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            to.write(message);
            to.flush();
        }
    }

    /** "launch" wird "attach" an den Prozess pid; alles andere bleibt, wie es ist. */
    static byte[] attachInstead(byte[] message, long pid) throws IOException {
        JsonNode m;
        try {
            m = JSON.readTree(message);
        } catch (IOException e) {
            return message;
        }
        if (!(m instanceof ObjectNode request) || !"launch".equals(m.path("command").asText())) return message;
        ObjectNode arguments = JSON.createObjectNode();
        arguments.put("processId", pid);
        arguments.put("justMyCode", m.path("arguments").path("justMyCode").asBoolean(true));
        request.put("command", "attach");
        request.set("arguments", arguments);
        return JSON.writeValueAsBytes(request);
    }

    /** Ein .NET-Programm, das ein Startup-Hook vor {@code Main} festhaelt, bis die Datei {@link #GO} erscheint. */
    static final class Held {
        final Process process;
        private final Path go;

        Held(Process process, Path go) {
            this.process = process;
            this.go = go;
        }

        static Held start(Path hook, List<String> program) throws IOException {
            Path go = Files.createTempFile("gimbal-debug-", ".go");
            Files.delete(go); // erst ihr Erscheinen laesst das Programm los
            ProcessBuilder b = new ProcessBuilder(program).inheritIO();
            String hooks = System.getenv("DOTNET_STARTUP_HOOKS");
            b.environment().put("DOTNET_STARTUP_HOOKS", hook + (hooks == null || hooks.isBlank() ? "" : java.io.File.pathSeparator + hooks));
            b.environment().put(GO, go.toString());
            return new Held(b.start(), go);
        }

        /** Die Haltepunkte stehen: Das Programm laeuft los. */
        void release() {
            try {
                Files.writeString(go, "go");
            } catch (IOException e) {
                System.err.println("Could not start the program: " + e.getMessage());
            }
        }

        void end() {
            process.destroy();
            try {
                Files.deleteIfExists(go);
            } catch (IOException ignored) {
                // bleibt im Temp-Ordner
            }
        }
    }

    /** Wie {@link #pump(InputStream, OutputStream, PrintStream, PrintStream)}; laesst ausserdem ein festgehaltenes Programm los. */
    static void pump(InputStream from, OutputStream to, PrintStream out, PrintStream err, Held held) throws IOException {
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
            if (held != null && configured(message)) held.release();
        }
    }

    /** Die Antwort auf "configurationDone": Jetzt stehen alle Haltepunkte. */
    static boolean configured(byte[] message) {
        try {
            JsonNode m = JSON.readTree(message);
            return "response".equals(m.path("type").asText()) && "configurationDone".equals(m.path("command").asText());
        } catch (IOException e) {
            return false;
        }
    }

    /** Reicht jede Nachricht unveraendert weiter; was das Programm ausgibt, steht zusaetzlich im Terminal. */
    static void pump(InputStream from, OutputStream to, PrintStream out, PrintStream err) throws IOException {
        pump(from, to, out, err, null);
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
