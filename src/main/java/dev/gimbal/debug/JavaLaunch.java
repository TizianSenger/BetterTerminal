package dev.gimbal.debug;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.ShellRegistry;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Was gestartet wird: Hauptklasse, Klassenpfad und das passende Java. */
record JavaLaunch(Path java, List<String> classpath, String mainClass, Path directory) {
    private static final Pattern MAIN = Pattern.compile("\\bpublic\\s+static\\s+void\\s+main\\s*\\(|\\bstatic\\s+public\\s+void\\s+main\\s*\\(");
    private static final Pattern TYPE = Pattern.compile("(?m)^[\\w\\s@()\".,]*?\\b(?:class|record|enum|interface)\\s+([\\p{L}_$][\\p{L}\\p{N}_$]*)");
    private static final Set<String> SKIPPED = Set.of("node_modules", "target", "build", "out", "bin", "dist");
    private static final int MAX_FILES = 20_000;

    /** Name der Hauptklasse samt Paket; leer, wenn die Datei keine hat. */
    static Optional<String> mainClass(Path file, String text) {
        Matcher main = MAIN.matcher(text);
        if (!main.find()) return Optional.empty();
        String stem = Texts.name(file).replaceFirst("\\.java$", "");
        String type = null;
        Matcher m = TYPE.matcher(text);
        while (m.find() && m.start() < main.start()) {
            if (m.group(1).equals(stem)) return Optional.of(qualified(file, stem));
            if (type == null) type = m.group(1);
        }
        return Optional.ofNullable(type).map(t -> qualified(file, t));
    }

    private static String qualified(Path file, String type) {
        String source = Breakpoints.sourceOf(file);
        int slash = source.lastIndexOf('/');
        return (slash < 0 ? "" : source.substring(0, slash + 1).replace('/', '.')) + type;
    }

    /** Alle Java-Dateien unter einem Ordner, ohne Erzeugtes. */
    static List<Path> sources(Path root) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    String name = Texts.name(dir);
                    return !dir.equals(root) && (name.startsWith(".") || SKIPPED.contains(name)) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Texts.name(file).endsWith(".java")) found.add(file);
                    return found.size() < MAX_FILES ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return found;
        }
        return found;
    }

    /** Uebersetzt eine einzelne Datei ohne Projekt, mit allen Angaben fuer den Debugger. */
    static Path compile(Path file, Path target) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IOException("No Java compiler found.");
        PathUtil.deleteTree(target);
        Files.createDirectories(target);
        ByteArrayOutputStream messages = new ByteArrayOutputStream();
        int code = compiler.run(null, messages, messages, "-g", "-nowarn", "-encoding", "UTF-8", "-d", target.toString(),
                "-sourcepath", PathUtil.folderOf(file).toString(), file.toString());
        if (code != 0) {
            String first = messages.toString(StandardCharsets.UTF_8).lines().findFirst().orElse("");
            throw new IOException("The file does not compile. " + first.replace(file + ":", "Line "));
        }
        return target;
    }

    /**
     * Schreibt die Optionen in eine Datei: Ein Klassenpfad wird schnell laenger, als Windows eine Befehlszeile erlaubt.
     * Der Java-Starter liest sie im Zeichensatz des Systems.
     */
    void writeArguments(Path target, String agent) throws IOException {
        PathUtil.createParents(target);
        Charset system = Charset.forName(System.getProperty("native.encoding", "UTF-8"));
        Files.writeString(target, agent + "\n-cp\n" + quoted(String.join(File.pathSeparator, classpath)) + "\n" + mainClass + "\n", system);
    }

    static String quoted(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** PowerShell braucht vor einem Programm in Anfuehrungszeichen ein "&". */
    String command(ShellProfile shell, Path arguments) {
        return (shell.kind() == ShellProfile.Kind.POWERSHELL ? "& " : "") + shell.quote(java + (ShellRegistry.isWindows() ? ".exe" : "")) + " " + shell.quote("@" + arguments);
    }
}
