package dev.gimbal.terminal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Beantwortet den Shells vor jedem Prompt die Frage "Was soll hinter den Pfad?". So entscheidet die App
 * ueber Inhalt und Aussehen, und der Text steht trotzdem ganz normal im Terminal.
 *
 * <p>Lauscht nur auf 127.0.0.1. Ein zufaelliges Token, das nur die eigenen Shells kennen, haelt andere
 * Programme draussen. Protokoll: eine Zeile {@code token TAB branchShown TAB ordner}, dahinter auf
 * Wunsch noch ein TAB und der Stand von Git in Base64. Antwort ist eine Zeile.
 */
public final class PromptServer {
    private static final Logger LOG = Logger.getLogger(PromptServer.class.getName());
    private static final int BUDGET_MS = 700;

    @FunctionalInterface
    public interface Source {
        /**
         * Text fuer diesen Ordner, leer wenn nichts anzuzeigen ist. Laeuft im Hintergrund.
         *
         * @param status was Git schon geantwortet hat, etwa in WSL; leer = noch nicht gefragt
         */
        String promptFor(Path directory, boolean branchShown, String status) throws IOException;
    }

    private final Source source;
    private final String token = HexFormat.of().formatHex(randomBytes());
    private ServerSocket socket;

    private static final SecureRandom RANDOM = new SecureRandom();

    private static byte[] randomBytes() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return b;
    }

    public PromptServer(Source source) {
        this.source = source;
    }

    public void start() {
        try {
            socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Git-Infos im Prompt sind nicht verfuegbar", e);
            return;
        }
        Thread.ofPlatform().daemon().name("gimbal-prompt").start(() -> {
            while (!socket.isClosed()) {
                try {
                    Socket client = socket.accept();
                    Thread.ofVirtual().start(() -> answer(client));
                } catch (IOException e) {
                    return; // geschlossen
                }
            }
        });
    }

    public void stop() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // beim Beenden egal
        }
    }

    /** Umgebungsvariablen fuer die Shells; leer, wenn der Server nicht laeuft. */
    public Map<String, String> environment() {
        return socket == null ? Map.of()
                : Map.of("GIMBAL_PROMPT_PORT", String.valueOf(socket.getLocalPort()), "GIMBAL_PROMPT_TOKEN", token);
    }

    private void answer(Socket client) {
        try (client; BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
             OutputStream out = client.getOutputStream()) {
            client.setSoTimeout(2000);
            String line = in.readLine();
            String[] parts = line == null ? new String[0] : line.split("\t", 4);
            if (parts.length < 3 || !MessageDigest.isEqual(parts[0].getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8))) return;
            out.write((compute(parts[2], "1".equals(parts[1]), parts.length > 3 ? decode(parts[3]) : "").replace('\n', ' ') + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Prompt-Anfrage abgebrochen", e);
        }
    }

    /** Die Shell kuerzt sehr lange Antworten; was dann angefangen dasteht, faellt weg. */
    private static String decode(String base64) {
        try {
            String text = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
            return text.substring(0, text.lastIndexOf('\0') + 1);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /** Lieber ein Prompt ohne Git-Infos als einer, auf den man wartet. */
    private String compute(String dir, boolean branchShown, String status) {
        CompletableFuture<String> f = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                f.complete(source.promptFor(Path.of(dir), branchShown, status));
            } catch (IOException | InvalidPathException e) {
                f.complete("");
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "Git-Infos fuer den Prompt fehlgeschlagen", e);
                f.complete("");
            }
        });
        return f.completeOnTimeout("", BUDGET_MS, TimeUnit.MILLISECONDS).join();
    }
}
