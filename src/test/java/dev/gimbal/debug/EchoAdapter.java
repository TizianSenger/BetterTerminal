package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Ein Debug-Adapter fuer Tests der Bruecke: beantwortet jede Anfrage mit Erfolg und schreibt den Befehl samt
 * Argumenten zurueck. Auf "launch" oder "attach" folgt ein "output"-Ereignis, auf "disconnect" endet er.
 */
public final class EchoAdapter {
    private EchoAdapter() {}

    public static void main(String[] args) throws Exception {
        ObjectMapper json = new ObjectMapper();
        InputStream in = System.in;
        OutputStream out = System.out;
        int seq = 1;
        while (true) {
            byte[] message;
            try {
                message = DapRelay.read(in);
            } catch (java.io.EOFException e) {
                return;
            }
            JsonNode m = json.readTree(message);
            String command = m.path("command").asText();
            var response = json.createObjectNode();
            response.put("seq", seq++).put("type", "response").put("request_seq", m.path("seq").asInt()).put("command", command).put("success", true);
            response.set("body", m.path("arguments"));
            write(out, json.writeValueAsBytes(response));
            if (command.equals("launch") || command.equals("attach")) {
                write(out, ("{\"seq\":" + seq++ + ",\"type\":\"event\",\"event\":\"output\",\"body\":{\"category\":\"stdout\",\"output\":\"vom Adapter\\n\"}}")
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (command.equals("disconnect")) return;
        }
    }

    private static void write(OutputStream out, byte[] body) throws java.io.IOException {
        out.write(("Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }
}
