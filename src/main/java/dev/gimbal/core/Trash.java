package dev.gimbal.core;

import com.sun.jna.platform.FileUtils;

import java.io.IOException;
import java.nio.file.Path;

/** Der Papierkorb des Systems. Geloeschtes soll sich zurueckholen lassen. */
public final class Trash {
    private Trash() {}

    /** Unter Linux gibt es ihn nicht immer. */
    public static boolean available() {
        return FileUtils.getInstance().hasTrash();
    }

    public static void move(Path file) throws IOException {
        if (!available()) throw new IOException("There is no recycle bin");
        FileUtils.getInstance().moveToTrash(file.toFile());
    }
}
