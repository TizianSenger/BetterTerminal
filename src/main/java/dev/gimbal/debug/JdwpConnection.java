package dev.gimbal.debug;

import com.sun.jdi.connect.spi.ClosedConnectionException;
import com.sun.jdi.connect.spi.Connection;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Verbindung zu einem Programm, das sich selbst gemeldet hat. Der fertige Baustein im JDK merkt sich alle Wartenden in
 * einer ungeschuetzten Tabelle; kurz nacheinander gestartete Sitzungen kamen sich darin in die Quere.
 */
final class JdwpConnection extends Connection {
    private static final byte[] HELLO = "JDWP-Handshake".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER = 11;
    private static final int MAX_PACKET = 256 * 1024 * 1024;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final ReentrantLock writing = new ReentrantLock();

    private static IOException closed(IOException cause) {
        IOException e = new ClosedConnectionException("closed");
        e.initCause(cause);
        return e;
    }

    /** Begruesst das Programm; wirft und trennt, wenn am anderen Ende kein Java wartet. */
    static JdwpConnection open(Socket socket, int timeoutMillis) throws IOException {
        try {
            return new JdwpConnection(socket, timeoutMillis);
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private JdwpConnection(Socket socket, int timeoutMillis) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(timeoutMillis);
        in = new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();
        out.write(HELLO);
        out.flush();
        byte[] answer = in.readNBytes(HELLO.length);
        if (!Arrays.equals(HELLO, answer)) throw new IOException("Not a Java program");
        socket.setSoTimeout(0);
    }

    /** Ein Paket samt Kopf; leer, wenn die Gegenseite geschlossen hat. */
    @Override
    public byte[] readPacket() throws IOException {
        if (!isOpen()) throw new ClosedConnectionException("closed");
        try {
            int length = in.readInt();
            if (length < HEADER || length > MAX_PACKET) throw new IOException("Broken packet");
            byte[] packet = new byte[length];
            packet[0] = (byte) (length >>> 24);
            packet[1] = (byte) (length >>> 16);
            packet[2] = (byte) (length >>> 8);
            packet[3] = (byte) length;
            in.readFully(packet, 4, length - 4);
            return packet;
        } catch (EOFException e) {
            return new byte[0];
        } catch (IOException e) {
            throw isOpen() ? e : closed(e);
        }
    }

    @Override
    public void writePacket(byte[] packet) throws IOException {
        if (!isOpen()) throw new ClosedConnectionException("closed");
        writing.lock();
        try {
            out.write(packet);
            out.flush();
        } catch (IOException e) {
            throw isOpen() ? e : closed(e);
        } finally {
            writing.unlock();
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    @Override
    public boolean isOpen() {
        return !socket.isClosed();
    }
}
