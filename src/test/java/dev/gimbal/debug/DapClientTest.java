package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Der DAP-Client gegen einen Adapter, der sich daneben benimmt: Ablehnungen mit Vorlage, fremde Nachrichten, Rueckfragen. */
class DapClientTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static void send(OutputStream out, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        out.write(("Content-Length: " + b.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
    }

    @Test
    void handlesAnUnusualAdapter() throws Exception {
        List<String> events = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> closed = new CompletableFuture<>();
        DapClient.Handler handler = new DapClient.Handler() {
            @Override public void event(String event, JsonNode body) { events.add(event); }
            @Override public CompletableFuture<Object> request(String command, JsonNode arguments) {
                return "gibts".equals(command) ? CompletableFuture.completedFuture(Map.of("ok", true))
                        : CompletableFuture.failedFuture(new UnsupportedOperationException());
            }
            @Override public void closed() { closed.complete(null); }
        };
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<DapClient> client = CompletableFuture.supplyAsync(() -> {
                try {
                    return DapClient.connect(DapSession.HOST, server.getLocalPort(), 10, () -> true, handler);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            try (Socket adapter = server.accept()) {
                DapClient c = client.get(10, TimeUnit.SECONDS);
                InputStream in = adapter.getInputStream();
                OutputStream out = adapter.getOutputStream();
                CompletableFuture<JsonNode> refused = c.request("launch", Map.of());
                JsonNode asked = JSON.readTree(DapRelay.read(in));
                send(out, "{\"type\":\"response\",\"request_seq\":" + asked.path("seq").asInt() + ",\"success\":false,\"command\":\"launch\","
                        + "\"body\":{\"error\":{\"format\":\"Cannot find {file} in {dir}\",\"variables\":{\"file\":\"a.py\",\"dir\":\"/x\"}}}}");
                ExecutionException e = assertThrows(ExecutionException.class, () -> refused.get(5, TimeUnit.SECONDS));
                assertEquals("Cannot find a.py in /x", e.getCause().getMessage());
                CompletableFuture<JsonNode> plain = c.request("next", Map.of());
                asked = JSON.readTree(DapRelay.read(in));
                send(out, "{\"type\":\"response\",\"request_seq\":" + asked.path("seq").asInt() + ",\"success\":false,\"command\":\"next\"}");
                assertEquals("refused", assertThrows(ExecutionException.class, () -> plain.get(5, TimeUnit.SECONDS)).getCause().getMessage());
                // Antwort auf nichts, unbekannte Art, ein Ereignis, zwei Rueckfragen
                send(out, "{\"type\":\"response\",\"request_seq\":999,\"success\":true}");
                send(out, "{\"type\":\"seltsam\"}");
                send(out, "{\"type\":\"event\",\"event\":\"output\",\"body\":{}}");
                send(out, "{\"seq\":7,\"type\":\"request\",\"command\":\"gibts\",\"arguments\":{}}");
                send(out, "{\"seq\":8,\"type\":\"request\",\"command\":\"gibtsnicht\",\"arguments\":{}}");
                JsonNode yes = JSON.readTree(DapRelay.read(in));
                JsonNode no = JSON.readTree(DapRelay.read(in));
                assertTrue(yes.path("success").asBoolean());
                assertFalse(no.path("success").asBoolean());
                assertEquals("Not supported", no.path("message").asText());
                assertEquals(List.of("output"), events);
                // Ein kaputter Kopf beendet die Verbindung
                out.write("Content-Length: viel\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                closed.get(10, TimeUnit.SECONDS);
                assertTrue(c.isClosed());
                ExecutionException gone = assertThrows(ExecutionException.class, () -> c.request("threads", Map.of()).get(5, TimeUnit.SECONDS));
                assertTrue(gone.getCause().getMessage().contains("no longer connected"));
            }
        }
    }

    @Test
    void givesUpWhenTheProgramEnded() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        IOException e = assertThrows(IOException.class, () -> DapClient.connect(DapSession.HOST, port, 5, () -> false, null));
        assertTrue(e.getMessage().contains("ended before the debugger could connect"), e.getMessage());
        assertThrows(IOException.class, () -> DapClient.connect(DapSession.HOST, port, 1, () -> true, null));
    }
}
