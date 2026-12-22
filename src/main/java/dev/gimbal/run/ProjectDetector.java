package dev.gimbal.run;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Json;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.run.ProjectTask.Kind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Erkennt, was fuer ein Projekt in einem Ordner liegt, und welche Befehle es zum Starten, Bauen und Testen gibt.
 * Gesucht wird vom Ordner aus nach oben; bei Maven und Gradle zaehlt das oberste Modul.
 */
public final class ProjectDetector {
    private static final Pattern MAKE_TARGET = Pattern.compile("(?m)^([A-Za-z][\\w-]*)\\s*:(?!=)");
    /**
     * Das Gradle-Plugin "application", das "run" mitbringt: {@code id 'application'}, {@code id("application")},
     * {@code apply plugin: 'application'} oder in Kotlin nur das Wort im plugins-Block. Nicht jedes "application" im
     * Text, etwa in Kommentaren, Paketnamen oder applicationDefaultJvmArgs.
     */
    private static final Pattern GRADLE_APPLICATION = Pattern.compile(
            "(?m)\\bid\\s*\\(?\\s*[\"']application[\"']|apply\\s+plugin\\s*:\\s*[\"']application[\"']|^\\s*application\\s*$|plugins\\s*\\{[^}]*?\\bapplication\\b(?![\\w.\"'(])");

    private ProjectDetector() {}

    /** @param root   Ordner mit der Projektdatei
     *  @param type   z. B. "Maven" oder "npm"; mehrere mit " + " verbunden */
    public record Project(Path root, String type, List<ProjectTask> tasks) {
        public Optional<ProjectTask> first(Kind kind) {
            return tasks.stream().filter(t -> t.kind() == kind).findFirst();
        }

        public String name() {
            Path n = root.getFileName();
            return n == null ? root.toString() : n.toString();
        }
    }

    private static final Logger LOG = Logger.getLogger(ProjectDetector.class.getName());

    public static Optional<Project> detect(Path start) {
        if (start == null) return Optional.empty();
        for (Path dir = Files.isDirectory(start) ? start : start.getParent(); dir != null; dir = dir.getParent()) {
            if (PathUtil.neverAProject(dir)) break;
            Optional<Project> p = at(topmost(dir));
            if (p.isPresent()) return p;
        }
        return Optional.empty();
    }

    /** Bei Maven- und Gradle-Modulen den uebergeordneten Build nehmen, sonst baut man nur ein Stueck. */
    private static Path topmost(Path dir) {
        Path best = dir;
        if (Files.isRegularFile(dir.resolve("pom.xml"))) {
            for (Path p = dir.getParent(); p != null && !PathUtil.neverAProject(p) && Files.isRegularFile(p.resolve("pom.xml")); p = p.getParent()) best = p;
        }
        if (gradle(dir)) {
            for (Path p = dir.getParent(); p != null && !PathUtil.neverAProject(p) && gradle(p); p = p.getParent()) best = p;
            for (Path p = best; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
                if (exists(p, "settings.gradle", "settings.gradle.kts")) return p;
            }
        }
        return best;
    }

    /** Projekt genau in diesem Ordner. */
    public static Optional<Project> at(Path dir) {
        List<ProjectTask> tasks = new ArrayList<>();
        List<String> types = new ArrayList<>();
        if (Files.isRegularFile(dir.resolve("pom.xml")) && tycho(dir)) {
            types.add("Eclipse RCP (Tycho)");
            tycho(dir, tasks);
        } else if (Files.isRegularFile(dir.resolve("pom.xml"))) {
            types.add("Maven");
            maven(dir, tasks);
        }
        if (gradle(dir)) {
            types.add("Gradle");
            gradle(dir, tasks);
        }
        if (Files.isRegularFile(dir.resolve("Cargo.toml"))) {
            types.add("Cargo");
            add(tasks, dir, "cargo", "run", "run", "build", "build", "test", "test");
        }
        if (Files.isRegularFile(dir.resolve("go.mod"))) {
            types.add("Go");
            go(dir, tasks);
        }
        if (dotnet(dir)) {
            types.add(".NET");
            dotnet(dir, tasks);
        }
        if (Files.isRegularFile(dir.resolve("package.json"))) {
            types.add("npm");
            node(dir, tasks);
        }
        if (exists(dir, "pyproject.toml", "setup.py", "requirements.txt", "pytest.ini", "manage.py")) {
            types.add("Python");
            python(dir, tasks);
        }
        if (exists(dir, "Makefile", "makefile")) {
            types.add("Make");
            make(dir, tasks);
        }
        if (types.isEmpty()) return Optional.empty();
        return Optional.of(new Project(dir, String.join(" + ", types), tasks));
    }

    /**
     * Eclipse RCP mit Maven Tycho: das Plugin in der pom.xml oder, ohne poms in den Modulen, als Erweiterung in
     * .mvn/extensions.xml. Eclipse ist Open Source; Tycho baut dieselben Projekte ohne die Eclipse-IDE.
     */
    static boolean tycho(Path dir) {
        return text(dir.resolve("pom.xml")).contains("tycho-maven-plugin") || text(dir.resolve(".mvn/extensions.xml")).contains("tycho");
    }

    /**
     * Gebaut wird mit verify, denn erst dort loest Tycho die Zielplattform auf; die Tests laufen bei Tycho in der Phase
     * integration-test, also ebenfalls mit verify. Starten laesst sich das Produkt, das der letzte Build erzeugt hat.
     */
    private static void tycho(Path dir, List<ProjectTask> tasks) {
        String tool = Files.isRegularFile(dir.resolve("mvnw")) || Files.isRegularFile(dir.resolve("mvnw.cmd")) ? "./mvnw" : "mvn";
        productLauncher(dir).ifPresent(exe -> tasks.add(new ProjectTask("start product", Kind.RUN, exe.toString(), "", exe.getParent())));
        tasks.add(new ProjectTask("verify -DskipTests", Kind.BUILD, tool, "verify -DskipTests", dir));
        tasks.add(new ProjectTask("verify", Kind.TEST, tool, "verify", dir));
        tasks.add(new ProjectTask("clean verify", Kind.OTHER, tool, "clean verify", dir));
        tasks.add(new ProjectTask("clean", Kind.OTHER, tool, "clean", dir));
    }

    /**
     * Das Startprogramm eines gebauten Produkts unter .../target/products/&lt;id&gt;/&lt;os&gt;/&lt;ws&gt;/&lt;arch&gt;; zu erkennen an
     * der gleichnamigen .ini daneben. Fuer dieses System, sonst keins.
     */
    static Optional<Path> productLauncher(Path dir) {
        String os = dev.gimbal.terminal.ShellRegistry.isWindows() ? "win32" : System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("mac") ? "macosx" : "linux";
        try (Stream<Path> s = Files.walk(dir, 9)) {
            return s.filter(p -> p.toString().replace('\\', '/').contains("/target/products/") && p.toString().replace('\\', '/').contains("/" + os + "/"))
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        String stem = n.endsWith(".exe") ? n.substring(0, n.length() - 4) : n;
                        return (n.endsWith(".exe") || !n.contains(".")) && Files.isRegularFile(p.resolveSibling(stem + ".ini"));
                    })
                    .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()));
        } catch (IOException | java.io.UncheckedIOException e) {
            return Optional.empty();
        }
    }

    private static void maven(Path dir, List<ProjectTask> tasks) {
        String tool = Files.isRegularFile(dir.resolve("mvnw")) || Files.isRegularFile(dir.resolve("mvnw.cmd")) ? "./mvnw" : "mvn";
        String pom = text(dir.resolve("pom.xml"));
        String run = pom.contains("spring-boot-maven-plugin") ? "spring-boot:run"
                : pom.contains("quarkus-maven-plugin") ? "quarkus:dev"
                : pom.contains("javafx-maven-plugin") ? "javafx:run"
                : pom.contains("exec-maven-plugin") ? "exec:java" : null;
        if (run != null) tasks.add(new ProjectTask(run, Kind.RUN, tool, run, dir));
        tasks.add(new ProjectTask("compile", Kind.BUILD, tool, "compile", dir));
        tasks.add(new ProjectTask("test", Kind.TEST, tool, "test", dir));
        tasks.add(new ProjectTask("package", Kind.OTHER, tool, "package", dir));
        tasks.add(new ProjectTask("verify", Kind.OTHER, tool, "verify", dir));
        tasks.add(new ProjectTask("clean", Kind.OTHER, tool, "clean", dir));
    }

    private static boolean gradle(Path dir) {
        return exists(dir, "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts");
    }

    private static void gradle(Path dir, List<ProjectTask> tasks) {
        String tool = Files.isRegularFile(dir.resolve("gradlew")) || Files.isRegularFile(dir.resolve("gradlew.bat")) ? "./gradlew" : "gradle";
        String build = text(dir.resolve("build.gradle")) + text(dir.resolve("build.gradle.kts"));
        String run = build.contains("org.springframework.boot") ? "bootRun"
                : GRADLE_APPLICATION.matcher(build).find() ? "run" : null;
        if (run != null) tasks.add(new ProjectTask(run, Kind.RUN, tool, run, dir));
        tasks.add(new ProjectTask("assemble", Kind.BUILD, tool, "assemble", dir));
        tasks.add(new ProjectTask("test", Kind.TEST, tool, "test", dir));
        tasks.add(new ProjectTask("build", Kind.OTHER, tool, "build", dir));
        tasks.add(new ProjectTask("clean", Kind.OTHER, tool, "clean", dir));
    }

    private static void go(Path dir, List<ProjectTask> tasks) {
        if (hasMainPackage(dir)) tasks.add(new ProjectTask("run", Kind.RUN, "go", "run .", dir));
        tasks.add(new ProjectTask("build", Kind.BUILD, "go", "build ./...", dir));
        tasks.add(new ProjectTask("test", Kind.TEST, "go", "test ./...", dir));
        tasks.add(new ProjectTask("vet", Kind.OTHER, "go", "vet ./...", dir));
    }

    private static boolean hasMainPackage(Path dir) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.toString().endsWith(".go")).anyMatch(p -> text(p).contains("package main"));
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean dotnet(Path dir) {
        return !files(dir, ".sln", ".slnx", ".csproj", ".fsproj").isEmpty();
    }

    private static void dotnet(Path dir, List<ProjectTask> tasks) {
        if (files(dir, ".csproj", ".fsproj").size() == 1) tasks.add(new ProjectTask("run", Kind.RUN, "dotnet", "run", dir));
        tasks.add(new ProjectTask("build", Kind.BUILD, "dotnet", "build", dir));
        tasks.add(new ProjectTask("test", Kind.TEST, "dotnet", "test", dir));
        tasks.add(new ProjectTask("clean", Kind.OTHER, "dotnet", "clean", dir));
    }

    /** Die Skripte aus package.json; start oder dev starten, build baut, test testet. */
    private static void node(Path dir, List<ProjectTask> tasks) {
        String tool = Files.isRegularFile(dir.resolve("pnpm-lock.yaml")) ? "pnpm"
                : Files.isRegularFile(dir.resolve("yarn.lock")) ? "yarn"
                : Files.isRegularFile(dir.resolve("bun.lockb")) || Files.isRegularFile(dir.resolve("bun.lock")) ? "bun" : "npm";
        JsonNode scripts;
        try {
            scripts = Json.MAPPER.readTree(dir.resolve("package.json").toFile()).path("scripts");
        } catch (IOException e) {
            LOG.log(Level.FINE, "package.json nicht lesbar", e);
            return;
        }
        List<String> names = new ArrayList<>();
        for (Iterator<String> it = scripts.fieldNames(); it.hasNext(); ) names.add(it.next());
        String run = names.contains("dev") ? "dev" : names.contains("start") ? "start" : null;
        List<ProjectTask> own = new ArrayList<>();
        for (String name : names) {
            Kind kind = name.equals(run) ? Kind.RUN : "build".equals(name) ? Kind.BUILD : "test".equals(name) ? Kind.TEST : Kind.OTHER;
            if (!name.matches("[^\"'`$%&|<>;^!\\p{Cntrl}]+")) continue; // laesst sich nicht in jeder Shell gleich schreiben
            String word = name.matches("[\\w:.@/+-]+") ? name : '"' + name + '"';
            String args = "npm".equals(tool) || "bun".equals(tool) ? "run " + word : word;
            own.add(new ProjectTask(name, kind, tool, args, dir));
        }
        own.sort((a, b) -> a.kind().compareTo(b.kind()));
        tasks.addAll(own);
    }

    private static void python(Path dir, List<ProjectTask> tasks) {
        if (Files.isRegularFile(dir.resolve("manage.py"))) {
            tasks.add(new ProjectTask("runserver", Kind.RUN, "python", "manage.py runserver", dir));
        } else {
            for (String main : new String[]{"main.py", "app.py", "run.py"}) {
                if (Files.isRegularFile(dir.resolve(main))) {
                    tasks.add(new ProjectTask(main, Kind.RUN, "python", main, dir));
                    break;
                }
            }
        }
        boolean pytest = exists(dir, "pytest.ini", "conftest.py") || text(dir.resolve("pyproject.toml")).contains("pytest")
                || text(dir.resolve("requirements.txt")).contains("pytest");
        if (pytest) tasks.add(new ProjectTask("pytest", Kind.TEST, "python", "-m pytest", dir));
        else if (Files.isDirectory(dir.resolve("tests"))) tasks.add(new ProjectTask("unittest", Kind.TEST, "python", "-m unittest", dir));
    }

    private static void make(Path dir, List<ProjectTask> tasks) {
        String file = text(dir.resolve("Makefile")) + text(dir.resolve("makefile"));
        tasks.add(new ProjectTask("make", Kind.BUILD, "make", "", dir));
        var m = MAKE_TARGET.matcher(file);
        List<String> seen = new ArrayList<>();
        while (m.find()) {
            String t = m.group(1);
            if (seen.contains(t) || "all".equals(t)) continue;
            seen.add(t);
            Kind kind = "test".equals(t) || "check".equals(t) ? Kind.TEST : "run".equals(t) ? Kind.RUN : Kind.OTHER;
            tasks.add(new ProjectTask(t, kind, "make", t, dir));
        }
    }

    /** Aufgaben mit festen Namen: Paare aus Name und Argumenten, in der Reihenfolge RUN, BUILD, TEST. */
    private static void add(List<ProjectTask> tasks, Path dir, String tool, String... pairs) {
        Kind[] kinds = {Kind.RUN, Kind.BUILD, Kind.TEST};
        for (int i = 0; i < pairs.length; i += 2) {
            tasks.add(new ProjectTask(pairs[i], kinds[i / 2], tool, pairs[i + 1], dir));
        }
    }

    private static boolean exists(Path dir, String... names) {
        for (String n : names) {
            if (Files.exists(dir.resolve(n))) return true;
        }
        return false;
    }

    private static List<Path> files(Path dir, String... endings) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> {
                String n = Texts.name(p);
                for (String e : endings) {
                    if (n.endsWith(e)) return true;
                }
                return false;
            }).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static String text(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) < 2_000_000 ? Files.readString(file) : "";
        } catch (IOException e) {
            return ""; // z. B. kein UTF-8; dann eben ohne Hinweise aus der Datei
        }
    }
}
