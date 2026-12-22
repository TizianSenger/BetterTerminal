package dev.gimbal.run;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Json;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.terminal.Installed;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Findet Tests in einer Datei und den Befehl, der genau einen davon startet: JUnit mit Maven oder Gradle, pytest und
 * unittest, Go, Vitest, Jest und node:test. Liest Projektdateien, also im Hintergrund aufrufen.
 */
public final class TestFinder {
    /** Baut den Befehl erst beim Start; dafuer muss etwa ein Python gesucht und ausprobiert werden. */
    public interface Command {
        ProjectTask get() throws IOException;
    }

    /**
     * @param line  Zeile im Editor, ab 0
     * @param name  fuer Meldungen, z. B. "RechnerTest.addiert"
     * @param group true = alle Tests der Klasse oder Datei
     */
    public record TestCase(int line, String name, boolean group, Command command) {}

    private static final Pattern JAVA_PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern JAVA_TEST = Pattern.compile("^\\s*@(?:org\\.junit\\.(?:jupiter\\.api\\.)?)?(Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b");
    private static final Pattern JAVA_METHOD = Pattern.compile("^\\s*(?:(?:public|protected|private|static|final|synchronized)\\s+)*(?:<[^>]+>\\s*)?[\\w<>\\[\\],.? ]+\\s+(\\w+)\\s*\\(");
    private static final Pattern JAVA_CLASS = Pattern.compile("^\\s*(?:(?:public|protected|private|static|final|abstract|sealed|non-sealed|strictfp)\\s+)*class\\s+(\\w+)");
    private static final Pattern PY_CLASS = Pattern.compile("^class\\s+(\\w+)\\s*[(:]");
    private static final Pattern PY_TEST = Pattern.compile("^(\\s*)(?:async\\s+)?def\\s+(test\\w*)\\s*\\(");
    private static final Pattern GO_TEST = Pattern.compile("^func\\s+(Test\\w*)\\s*\\(\\s*\\w+\\s+\\*testing\\.T\\s*\\)");
    private static final Pattern JS_TEST = Pattern.compile("^\\s*(test|it|describe)(?:\\.(?:only|skip|concurrent))?\\s*\\(\\s*(['\"`])((?:(?!\\2).)+)\\2");
    private static final int MAX_LINES = 20_000;

    private TestFinder() {}

    /** @param languageId aus languages.json; leer, wenn die Datei keine Tests enthaelt oder kein Testwerkzeug erkennbar ist */
    public static List<TestCase> find(Path file, String languageId, String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length > MAX_LINES) return List.of();
        try {
            return switch (languageId) {
                case "java" -> java(file, lines);
                case "python" -> python(file, text, lines);
                case "go" -> Texts.name(file).endsWith("_test.go") ? go(file, lines) : List.of();
                case "javascript", "typescript" -> script(file, text, lines);
                default -> List.of();
            };
        } catch (IOException | RuntimeException e) {
            return List.of(); // etwa ein Projekt ohne lesbare package.json; dann eben ohne Knoepfe
        }
    }

    // ---------------------------------------------------------------- Java

    private static List<TestCase> java(Path file, String[] lines) {
        String pkg = "";
        String stem = Texts.name(file).replaceFirst("\\.java$", "");
        int classLine = -1;
        List<int[]> methods = new ArrayList<>();
        List<String> names = new ArrayList<>();
        /** Klasse, in der die Methode steht, etwa "RechnerTest$Teilen" bei {@code @Nested} */
        List<String> owners = new ArrayList<>();
        java.util.Deque<Nest> classes = new java.util.ArrayDeque<>();
        int[] depth = {0};
        for (int i = 0; i < lines.length; i++) {
            Matcher p = JAVA_PACKAGE.matcher(lines[i]);
            if (pkg.isEmpty() && p.find()) pkg = p.group(1) + ".";
            Matcher c = JAVA_CLASS.matcher(lines[i]);
            if (c.find()) {
                classes.push(new Nest(c.group(1), depth[0]));
                if (classLine < 0 && c.group(1).equals(stem)) classLine = i;
            }
            if (JAVA_TEST.matcher(lines[i]).find()) {
                // Die Methode steht nach weiteren Annotationen, oft in der naechsten Zeile
                for (int j = i; j < Math.min(lines.length, i + 8); j++) {
                    Matcher m = JAVA_METHOD.matcher(withoutAnnotations(lines[j]));
                    if (!m.find()) continue;
                    methods.add(new int[]{j});
                    names.add(m.group(1));
                    List<String> chain = new ArrayList<>(classes.stream().map(Nest::name).toList());
                    java.util.Collections.reverse(chain);
                    owners.add(chain.isEmpty() ? stem : String.join("$", chain));
                    for (int k = i; k < j; k++) count(lines[k], classes, depth);
                    i = j;
                    break;
                }
            }
            count(lines[i], classes, depth);
        }
        if (methods.isEmpty()) return List.of();
        Optional<Path> pom = upwards(file, "pom.xml");
        Optional<Path> gradle = upwards(file, "build.gradle", "build.gradle.kts");
        if (pom.isEmpty() && gradle.isEmpty()) return List.of();
        String prefix = pkg;
        boolean maven = pom.isPresent() && (gradle.isEmpty() || pom.get().getNameCount() >= gradle.get().getNameCount());
        java.util.function.BiFunction<String, String, ProjectTask> task = maven ? maven(pom.get().getParent()) : gradle(gradle.get().getParent());
        List<TestCase> found = new ArrayList<>();
        if (classLine >= 0) found.add(new TestCase(classLine, stem, true, () -> task.apply(prefix + stem, null)));
        for (int k = 0; k < methods.size(); k++) {
            String method = names.get(k);
            String owner = owners.get(k);
            found.add(new TestCase(methods.get(k)[0], owner.replace('$', '.') + "." + method, false, () -> task.apply(prefix + owner, method)));
        }
        return found;
    }

    /** Eine Klasse, deren Rumpf bei dieser Klammertiefe beginnt; opened, sobald ihre Klammer offen ist. */
    private static final class Nest {
        private final String name;
        private final int depth;
        private boolean opened;

        Nest(String name, int depth) {
            this.name = name;
            this.depth = depth;
        }

        String name() {
            return name;
        }
    }

    /** Zaehlt die Klammern einer Zeile, ohne die in Texten und Kommentaren, und schliesst Klassen, deren Rumpf endet. */
    private static void count(String line, java.util.Deque<Nest> classes, int[] depth) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quote != 0) {
                if (ch == '\\') i++;
                else if (ch == quote) quote = 0;
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if (ch == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
                break;
            } else if (ch == '{') {
                depth[0]++;
                for (Nest n : classes) if (depth[0] > n.depth) n.opened = true;
            } else if (ch == '}') {
                depth[0]--;
                while (!classes.isEmpty() && classes.peek().opened && depth[0] <= classes.peek().depth) classes.pop();
            }
        }
    }

    /**
     * Ersetzt Annotationen samt Argumenten durch Leerzeichen, auch {@code @DisplayName("a (b)")}: Klammern in Texten
     * zaehlen nicht, verschachtelte schon.
     */
    static String withoutAnnotations(String line) {
        StringBuilder out = new StringBuilder(line.length());
        int i = 0;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c != '@' || i + 1 >= line.length() || !Character.isJavaIdentifierStart(line.charAt(i + 1))) {
                out.append(c);
                i++;
                continue;
            }
            i++;
            while (i < line.length() && (Character.isJavaIdentifierPart(line.charAt(i)) || line.charAt(i) == '.')) i++;
            int j = i;
            while (j < line.length() && line.charAt(j) == ' ') j++;
            if (j < line.length() && line.charAt(j) == '(') i = afterBrackets(line, j);
            out.append(' ');
        }
        return out.toString();
    }

    /** Stelle hinter der Klammer, die bei {@code open} beginnt; Texte in Anfuehrungszeichen werden uebersprungen. */
    private static int afterBrackets(String line, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return i + 1;
            }
        }
        return line.length(); // geht in der naechsten Zeile weiter
    }

    /** "RechnerTest.addiert" aus "demo.RechnerTest" und "addiert"; Geschachteltes mit Punkt statt $. */
    private static String title(String type, String method) {
        String name = type.substring(type.lastIndexOf('.') + 1).replace('$', '.');
        return method == null ? name : name + "." + method;
    }

    /** Im Modul der Datei; bei mehreren Modulen vom obersten aus, damit die anderen Module mitgebaut werden. */
    /** @return baut aus voller Klasse (geschachtelte mit $) und Methode, null = alle, den Befehl */
    private static java.util.function.BiFunction<String, String, ProjectTask> maven(Path module) {
        Path top = module;
        for (Path p = module.getParent(); p != null && !PathUtil.neverAProject(p) && Files.isRegularFile(p.resolve("pom.xml")); p = p.getParent()) top = p;
        Path root = top;
        String tool = Files.isRegularFile(root.resolve("mvnw")) || Files.isRegularFile(root.resolve("mvnw.cmd")) ? "./mvnw" : "mvn";
        String select = module.equals(root) ? "" : root.relativize(module).toString().replace('\\', '/');
        return (type, method) -> {
            List<String> words = new ArrayList<>();
            if (!select.isEmpty()) words.addAll(List.of("-pl", select, "-am"));
            words.addAll(List.of("test", "-Dtest=" + type + (method == null ? "" : "#" + method), "-Dsurefire.failIfNoSpecifiedTests=false"));
            return new ProjectTask(title(type, method), Kind.TEST, tool, "", root, words);
        };
    }

    private static java.util.function.BiFunction<String, String, ProjectTask> gradle(Path module) {
        Path root = module;
        for (Path p = module; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("settings.gradle")) || Files.isRegularFile(p.resolve("settings.gradle.kts"))) {
                root = p;
                break;
            }
        }
        Path top = root;
        String tool = Files.isRegularFile(top.resolve("gradlew")) || Files.isRegularFile(top.resolve("gradlew.bat")) ? "./gradlew" : "gradle";
        String project = module.equals(top) ? "" : ":" + top.relativize(module).toString().replace('\\', '/').replace('/', ':');
        return (type, method) -> new ProjectTask(title(type, method), Kind.TEST, tool, "", top,
                List.of(project + (project.isEmpty() ? "test" : ":test"), "--tests", type + (method == null ? "" : "." + method)));
    }

    // ---------------------------------------------------------------- Python

    private static List<TestCase> python(Path file, String text, String[] lines) throws IOException {
        String stem = Texts.name(file).replaceFirst("\\.pyw?$", "");
        boolean testFile = stem.startsWith("test_") || stem.endsWith("_test") || text.contains("import unittest") || text.contains("import pytest");
        if (!testFile) return List.of();
        Path root = ProjectDetector.detect(file).map(ProjectDetector.Project::root).orElse(PathUtil.folderOf(file));
        boolean pytest = !text.contains("unittest") || text.contains("pytest") || Files.isRegularFile(root.resolve("pytest.ini"))
                || Files.isRegularFile(root.resolve("conftest.py")) || read(root.resolve("pyproject.toml")).contains("pytest");
        Path folder = PathUtil.folderOf(file);
        String relative = root.relativize(file).toString().replace('\\', '/');
        String module = relative.replaceFirst("\\.pyw?$", "").replace('/', '.');
        List<TestCase> found = new ArrayList<>();
        String inClass = null;
        int body = -1; // Einrueckung der Methoden in der Klasse
        for (int i = 0; i < lines.length; i++) {
            Matcher c = PY_CLASS.matcher(lines[i]);
            if (c.find()) {
                inClass = c.group(1);
                body = -1;
                if (inClass.startsWith("Test") || inClass.endsWith("Test") || inClass.endsWith("Tests")) {
                    String id = pytest ? relative + "::" + inClass : module + "." + inClass;
                    String group = inClass;
                    found.add(new TestCase(i, group, true, () -> pythonTask(folder, pytest, root, group, id)));
                }
                continue;
            }
            if (!lines[i].isBlank() && !Character.isWhitespace(lines[i].charAt(0)) && !lines[i].startsWith("#") && !lines[i].startsWith("@")) inClass = null;
            if (inClass != null && body < 0 && !lines[i].isBlank() && Character.isWhitespace(lines[i].charAt(0))) {
                body = lines[i].length() - lines[i].stripLeading().length();
            }
            Matcher t = PY_TEST.matcher(lines[i]);
            if (!t.find()) continue;
            boolean method = !t.group(1).isEmpty();
            // Eine Funktion in einer Funktion ist kein Test
            if (method && (inClass == null || t.group(1).length() != body)) continue;
            String name = method ? inClass + "." + t.group(2) : t.group(2);
            if (!pytest && !method) continue; // unittest kennt nur Methoden in Klassen
            String id = pytest ? relative + "::" + (method ? inClass + "::" : "") + t.group(2) : module + "." + name;
            found.add(new TestCase(i, name, false, () -> pythonTask(folder, pytest, root, name, id)));
        }
        return found;
    }

    private static ProjectTask pythonTask(Path folder, boolean pytest, Path root, String name, String id) throws IOException {
        List<String> python = Installed.python(folder);
        List<String> words = new ArrayList<>(python.subList(1, python.size()));
        words.addAll(pytest ? List.of("-m", "pytest", id) : List.of("-m", "unittest", id));
        return new ProjectTask(name, Kind.TEST, python.get(0), "", root, words);
    }

    // ---------------------------------------------------------------- Go

    private static List<TestCase> go(Path file, String[] lines) {
        List<TestCase> found = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            Matcher m = GO_TEST.matcher(lines[i]);
            if (m.find()) {
                ProjectTask task = new ProjectTask(m.group(1), Kind.TEST, "go", "test", PathUtil.folderOf(file), List.of("-run", "^" + m.group(1) + "$", "."));
                found.add(new TestCase(i, m.group(1), false, () -> task));
            }
        }
        return found;
    }

    // ---------------------------------------------------------------- JavaScript und TypeScript

    private static List<TestCase> script(Path file, String text, String[] lines) throws IOException {
        if (java.util.Arrays.stream(lines).noneMatch(l -> JS_TEST.matcher(l).find())) return List.of();
        Path root = upwards(file, "package.json").map(Path::getParent).orElse(PathUtil.folderOf(file));
        JsonNode pkg = Files.isRegularFile(root.resolve("package.json")) ? Json.MAPPER.readTree(root.resolve("package.json").toFile()) : Json.MAPPER.createObjectNode();
        String runner = has(pkg, "vitest") || text.contains("from 'vitest'") || text.contains("from \"vitest\"") ? "vitest"
                : has(pkg, "jest") ? "jest"
                : text.contains("node:test") ? "node" : "";
        if (runner.isEmpty()) return List.of();
        String relative = root.relativize(file).toString().replace('\\', '/');
        List<TestCase> found = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            Matcher m = JS_TEST.matcher(lines[i]);
            if (!m.find()) continue;
            boolean group = "describe".equals(m.group(1));
            String name = m.group(3);
            String pattern = escape(name);
            List<String> words = switch (runner) {
                case "vitest" -> List.of("vitest", "run", relative, "-t", pattern);
                case "jest" -> List.of("jest", relative, "-t", pattern);
                default -> List.of("--test", "--test-name-pattern=" + pattern, relative);
            };
            String tool = "node".equals(runner) ? "node" : "npx";
            ProjectTask task = new ProjectTask(name, Kind.TEST, tool, "", root, words);
            found.add(new TestCase(i, name, group, () -> task));
        }
        return found;
    }

    private static boolean has(JsonNode pkg, String name) {
        return pkg.path("devDependencies").has(name) || pkg.path("dependencies").has(name);
    }

    /** Testnamen sind fuer die Werkzeuge regulaere Ausdruecke. */
    static String escape(String name) {
        return name.replaceAll("[\\\\^$.|?*+()\\[\\]{}]", "\\\\$0");
    }

    // ---------------------------------------------------------------- Hilfen

    /** Naechster Ordner mit einer dieser Dateien, von der Datei aus nach oben; liefert die Datei. */
    private static Optional<Path> upwards(Path file, String... names) {
        for (Path p = PathUtil.folderOf(file); p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            for (String n : names) if (Files.isRegularFile(p.resolve(n))) return Optional.of(p.resolve(n));
        }
        return Optional.empty();
    }

    private static String read(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readString(file) : "";
        } catch (IOException e) {
            return "";
        }
    }
}
