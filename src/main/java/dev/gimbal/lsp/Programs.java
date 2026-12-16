package dev.gimbal.lsp;

import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;

/** Findet Programme und JDKs auf dem Rechner. */
final class Programs {
    private Programs() {}

    static Optional<List<String>> command(String program, String... args) {
        List<String> command = new ArrayList<>();
        if (ShellRegistry.isWindows()) {
            Optional<Path> exe = ShellRegistry.findOnPath(program + ".exe");
            Optional<Path> cmd = exe.isPresent() ? Optional.empty() : ShellRegistry.findOnPath(program + ".cmd");
            if (exe.isEmpty() && cmd.isEmpty()) return Optional.empty();
            if (cmd.isPresent()) command.addAll(List.of("cmd.exe", "/c")); // npm legt Startskripte als .cmd ab
            command.add(exe.or(() -> cmd).get().toString());
        } else {
            Optional<Path> p = ShellRegistry.findOnPath(program);
            if (p.isEmpty()) return Optional.empty();
            command.add(p.get().toString());
        }
        command.addAll(List.of(args));
        return Optional.of(command);
    }

    /** Ordner eines JDK mit mindestens dieser Version. */
    static Optional<Path> jdk(int minVersion) {
        return candidates().stream().filter(p -> version(p) >= minVersion).findFirst();
    }

    /** Alle gefundenen JDKs, je Hauptversion eines. */
    static Map<Integer, Path> jdks() {
        Map<Integer, Path> found = new TreeMap<>();
        for (Path p : candidates()) {
            int v = version(p);
            if (v > 0) found.putIfAbsent(v, p);
        }
        return found;
    }

    private static List<Path> candidates() {
        List<Path> candidates = new ArrayList<>();
        addHome(candidates, System.getenv("JAVA_HOME"));
        addHome(candidates, System.getProperty("java.home"));
        ShellRegistry.findOnPath(ShellRegistry.isWindows() ? "java.exe" : "java")
                .map(Path::getParent).map(Path::getParent).ifPresent(p -> addHome(candidates, p.toString()));
        for (String base : new String[]{"C:\\Program Files\\Eclipse Adoptium", "C:\\Program Files\\Java",
                "C:\\Program Files\\Microsoft", System.getProperty("user.home") + "/.jdks", "/usr/lib/jvm"}) {
            Path dir = Path.of(base);
            if (!Files.isDirectory(dir)) continue;
            try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
                s.forEach(candidates::add);
            } catch (IOException ignored) {
                // Ordner nicht lesbar
            }
        }
        return candidates;
    }

    private static void addHome(List<Path> list, String home) {
        if (home != null && !home.isBlank()) list.add(Path.of(home));
    }

    /** Hauptversion laut release-Datei, 0 wenn es kein vollstaendiges JDK ist. */
    static int version(Path home) {
        String exe = ShellRegistry.isWindows() ? ".exe" : "";
        Path release = home.resolve("release");
        if (!Files.exists(home.resolve("bin/java" + exe)) || !Files.exists(home.resolve("bin/javac" + exe))
                || !Files.exists(release)) return 0;
        Properties p = new Properties();
        try (var in = Files.newInputStream(release)) {
            p.load(in);
            String v = p.getProperty("JAVA_VERSION", "0").replace("\"", "");
            String[] parts = v.split("[.\\-+_]");
            return Integer.parseInt("1".equals(parts[0]) && parts.length > 1 ? parts[1] : parts[0]); // "1.8.0" ist Java 8
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
    }
}
