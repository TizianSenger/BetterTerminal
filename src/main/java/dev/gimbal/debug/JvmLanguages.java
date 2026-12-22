package dev.gimbal.debug;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.terminal.ShellRegistry;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Kotlin und Groovy laufen wie Java auf der JVM; der Java-Debugger von Gimbal haelt deshalb auch in ihnen an. Eine
 * Datei wird mit ihrem eigenen Compiler samt Zeilennummern uebersetzt und mit ihrer Laufzeitbibliothek gestartet.
 */
final class JvmLanguages {
    static final Set<String> KOTLIN = Set.of("kt");
    static final Set<String> GROOVY = Set.of("groovy");
    /** Weitere Ordner mit Werkzeugen, durch das Trennzeichen des Systems getrennt; fuer Tests. */
    static final String EXTRA = "gimbal.jvmTools";
    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\p{L}\\p{N}_$.]+)");
    private static final Pattern KOTLIN_MAIN = Pattern.compile("(?m)^\\s*fun\\s+main\\s*\\(");
    private static final Pattern GROOVY_MAIN = Pattern.compile("static\\s+(?:void\\s+)?main\\s*\\(");
    private static final Pattern GROOVY_CLASS = Pattern.compile("(?m)^\\s*(?:public\\s+)?class\\s+(\\w+)");

    private JvmLanguages() {}

    static boolean handles(Path file) {
        String ext = DapLaunch.extension(file);
        return KOTLIN.contains(ext) || GROOVY.contains(ext);
    }

    /** Uebersetzt die Datei und sagt, womit sie startet. */
    static JavaLaunch launch(Path file, Path target, Path project) throws IOException {
        String text = Files.readString(file);
        PathUtil.deleteTree(target);
        Files.createDirectories(target);
        boolean kotlin = KOTLIN.contains(DapLaunch.extension(file));
        Path compiler = tool(kotlin ? "kotlinc" : "groovyc", kotlin ? "KOTLIN_HOME" : "GROOVY_HOME").orElseThrow(() -> new DapLaunch.Missing(kotlin
                ? "Debugging Kotlin needs the Kotlin compiler. Install it, for example with: winget install JetBrains.Kotlin.Compiler"
                : "Debugging Groovy needs Groovy. Install it from groovy-lang.org or with: winget install Apache.Groovy.4",
                kotlin ? "winget install JetBrains.Kotlin.Compiler" : "winget install Apache.Groovy.4"));
        List<String> command = new ArrayList<>(List.of(compiler.toString()));
        if (kotlin) command.addAll(List.of(file.toString(), "-d", target.toString(), "-nowarn"));
        else command.addAll(List.of("-d", target.toString(), file.toString()));
        CompiledLaunch.run(command, PathUtil.folderOf(file), "The file does not compile");
        List<String> classpath = new ArrayList<>(List.of(target.toString()));
        classpath.addAll(runtime(compiler, kotlin));
        String main = mainClass(file, text).orElseThrow(() -> new IOException(kotlin
                ? "This Kotlin file has no fun main(), so there is nothing to start." : "This Groovy file has no main method or script code."));
        return new JavaLaunch(Path.of(System.getProperty("java.home"), "bin", "java"), classpath, main, project);
    }

    /**
     * Kotlin: Eine Datei mit {@code fun main} wird zur Klasse "NameKt". Groovy: ein Skript zur Klasse seines Namens,
     * sonst die Klasse mit main.
     */
    static Optional<String> mainClass(Path file, String text) {
        Matcher p = PACKAGE.matcher(text);
        String prefix = p.find() ? p.group(1) + "." : "";
        String stem = Texts.name(file).replaceFirst("\\.[^.]+$", "");
        if (KOTLIN.contains(DapLaunch.extension(file))) {
            if (!KOTLIN_MAIN.matcher(text).find()) return Optional.empty();
            String facade = stem.isEmpty() ? "Main" : Character.toUpperCase(stem.charAt(0)) + stem.substring(1);
            return Optional.of(prefix + facade.replaceAll("[^\\p{L}\\p{N}_$]", "_") + "Kt");
        }
        Matcher c = GROOVY_CLASS.matcher(text);
        if (GROOVY_MAIN.matcher(text).find() && c.find()) return Optional.of(prefix + c.group(1));
        return Optional.of(prefix + stem); // ein Skript
    }

    /** Die Laufzeitbibliothek neben dem Compiler: lib/kotlin-stdlib.jar oder alle lib/groovy*.jar. */
    private static List<String> runtime(Path compiler, boolean kotlin) throws IOException {
        Path lib = compiler.toAbsolutePath().getParent().getParent().resolve("lib");
        if (!Files.isDirectory(lib)) return List.of();
        try (Stream<Path> s = Files.list(lib)) {
            return s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return n.endsWith(".jar") && (kotlin ? n.equals("kotlin-stdlib.jar") : n.startsWith("groovy"));
            }).map(Path::toString).sorted().toList();
        }
    }

    /** Im PATH, unter NAME_HOME/bin oder in den Ordnern aus {@link #EXTRA}. */
    static Optional<Path> tool(String name, String home) {
        List<String> names = ShellRegistry.isWindows() ? List.of(name + ".bat", name + ".cmd", name + ".exe") : List.of(name);
        List<Path> dirs = new ArrayList<>();
        String extra = System.getProperty(EXTRA, "");
        for (String d : extra.split(File.pathSeparator)) if (!d.isBlank()) dirs.add(Path.of(d));
        String h = System.getenv(home);
        if (h != null && !h.isBlank()) dirs.add(Path.of(h, "bin"));
        for (Path d : dirs) {
            for (String n : names) if (Files.isRegularFile(d.resolve(n))) return Optional.of(d.resolve(n));
        }
        return names.stream().map(ShellRegistry::findOnPath).flatMap(Optional::stream).findFirst();
    }
}
