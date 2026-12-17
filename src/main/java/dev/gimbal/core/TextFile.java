package dev.gimbal.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

/**
 * Inhalt einer Textdatei samt Zeichensatz, BOM und Zeilenenden, damit Speichern nichts davon veraendert.
 *
 * @param text immer mit \n
 */
public record TextFile(String text, Charset charset, byte[] bom, boolean crlf, FileTime modified) {
    public static final long MAX_BYTES = 20_000_000;

    public static TextFile load(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES) throw new IOException("The file is too large for the editor (over 20 MB).");
        FileTime modified = Files.getLastModifiedTime(file);
        TextFile t = decode(Files.readAllBytes(file));
        return new TextFile(t.text, t.charset, t.bom, t.crlf, modified);
    }

    /** Fuer einen Entwurf, dessen Datei es nicht mehr gibt. */
    public static TextFile missing() {
        return new TextFile("", StandardCharsets.UTF_8, new byte[0], false, null);
    }

    /** Derselbe Inhalt, aber mit dem Stand, auf dem ein Entwurf beruht; hat sich die Datei seitdem geaendert, faellt das beim Speichern auf. */
    public TextFile basedOn(FileTime base) {
        return new TextFile(text, charset, bom, crlf, base);
    }

    public static TextFile decode(byte[] bytes) throws IOException {
        byte[] bom = {};
        Charset charset = null;
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            charset = StandardCharsets.UTF_8;
        } else if (startsWith(bytes, 0xFF, 0xFE)) {
            bom = new byte[]{(byte) 0xFF, (byte) 0xFE};
            charset = StandardCharsets.UTF_16LE;
        } else if (startsWith(bytes, 0xFE, 0xFF)) {
            bom = new byte[]{(byte) 0xFE, (byte) 0xFF};
            charset = StandardCharsets.UTF_16BE;
        } else {
            for (byte b : bytes) if (b == 0) throw new IOException("This is not a text file.");
        }
        ByteBuffer body = ByteBuffer.wrap(bytes, bom.length, bytes.length - bom.length);
        String text = null;
        Charset[] candidates = charset != null ? new Charset[]{charset}
                : new Charset[]{StandardCharsets.UTF_8, Charset.forName("windows-1252"), StandardCharsets.ISO_8859_1};
        for (Charset c : candidates) {
            try {
                text = c.newDecoder().decode(body.duplicate()).toString();
                charset = c;
                break;
            } catch (CharacterCodingException e) {
                // naechster Zeichensatz
            }
        }
        if (text == null) throw new IOException("The file's character encoding is broken.");
        String unix = text.replace("\r\n", "\n");
        // Gemischte Zeilenenden: Es gilt, was ueberwiegt, sonst aendert ein Speichern fast jede Zeile
        int windows = text.length() - unix.length();
        boolean crlf = windows * 2L > unix.chars().filter(c -> c == '\n').count();
        return new TextFile(unix.replace('\r', '\n'), charset, bom, crlf, null);
    }

    /** Aendert einzelne Stellen; alles andere, auch gemischte Zeilenenden, bleibt Byte fuer Byte gleich. @param changes aufsteigend */
    public static byte[] edit(byte[] bytes, List<TextChange> changes) throws IOException {
        TextFile f = decode(bytes);
        String raw = new String(bytes, f.bom.length, bytes.length - f.bom.length, f.charset);
        StringBuilder out = new StringBuilder(raw.length() + 64);
        int at = 0; // in raw
        int position = 0; // dieselbe Stelle im Text mit \n
        for (TextChange c : changes) {
            int from = at;
            for (; position < c.start(); position++) at += width(raw, at);
            out.append(raw, from, at).append(f.crlf ? c.text().replace("\n", "\r\n") : c.text());
            for (; position < c.end(); position++) at += width(raw, at);
        }
        return f.bytes(out.append(raw, at, raw.length()).toString());
    }

    private static int width(String raw, int at) {
        return raw.charAt(at) == '\r' && at + 1 < raw.length() && raw.charAt(at + 1) == '\n' ? 2 : 1;
    }

    private byte[] bytes(String raw) {
        if (!charset.newEncoder().canEncode(raw)) return raw.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(raw.length() + 8);
        bytes.writeBytes(bom);
        bytes.writeBytes(raw.getBytes(charset));
        return bytes.toByteArray();
    }

    public byte[] encode(String newText) {
        String out = crlf ? newText.replace("\n", "\r\n") : newText;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(out.length() + 8);
        bytes.writeBytes(bom);
        bytes.writeBytes(out.getBytes(charset));
        return bytes.toByteArray();
    }

    /** Speichert. Passt ein Zeichen nicht in den alten Zeichensatz, wird auf UTF-8 gewechselt statt "?" zu schreiben. */
    public TextFile save(Path file, String newText) throws IOException {
        TextFile target = charset.newEncoder().canEncode(newText) ? this
                : new TextFile(newText, StandardCharsets.UTF_8, new byte[0], crlf, modified);
        Files.write(file, target.encode(newText));
        return new TextFile(newText, target.charset, target.bom, crlf, Files.getLastModifiedTime(file));
    }

    public boolean changedOnDisk(Path file) {
        try {
            return !Files.getLastModifiedTime(file).equals(modified);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean startsWith(byte[] b, int... prefix) {
        if (b.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if ((b[i] & 0xFF) != prefix[i]) return false;
        return true;
    }
}
