package dev.gimbal.editor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/**
 * Inhalt einer Textdatei samt Zeichensatz, BOM und Zeilenenden, damit Speichern nichts davon veraendert.
 *
 * @param text immer mit \n
 */
record TextFile(String text, Charset charset, byte[] bom, boolean crlf, FileTime modified) {
    static final long MAX_BYTES = 20_000_000;

    static TextFile load(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES) throw new IOException("The file is too large for the editor (over 20 MB).");
        FileTime modified = Files.getLastModifiedTime(file);
        TextFile t = decode(Files.readAllBytes(file));
        return new TextFile(t.text, t.charset, t.bom, t.crlf, modified);
    }

    static TextFile decode(byte[] bytes) throws IOException {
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

    byte[] encode(String newText) {
        String out = crlf ? newText.replace("\n", "\r\n") : newText;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(out.length() + 8);
        bytes.writeBytes(bom);
        bytes.writeBytes(out.getBytes(charset));
        return bytes.toByteArray();
    }

    /** Speichert. Passt ein Zeichen nicht in den alten Zeichensatz, wird auf UTF-8 gewechselt statt "?" zu schreiben. */
    TextFile save(Path file, String newText) throws IOException {
        TextFile target = charset.newEncoder().canEncode(newText) ? this
                : new TextFile(newText, StandardCharsets.UTF_8, new byte[0], crlf, modified);
        Files.write(file, target.encode(newText));
        return new TextFile(newText, target.charset, target.bom, crlf, Files.getLastModifiedTime(file));
    }

    boolean changedOnDisk(Path file) {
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
