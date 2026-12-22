package dev.gimbal.run;

import dev.gimbal.core.PathUtil;
import dev.gimbal.run.ProjectDetector.Project;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.terminal.ShellProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProjectDetectorTest {
    @Test
    void forgottenPomInTheTempFolderIsNotTheParent(@TempDir Path dir) throws Exception {
        String before = System.getProperty("java.io.tmpdir");
        Path project = Files.createDirectories(dir.resolve("app"));
        Files.writeString(dir.resolve("pom.xml"), "<project/>");
        Files.writeString(project.resolve("pom.xml"), "<project/>");
        System.setProperty("java.io.tmpdir", dir.toString());
        try {
            assertEquals(project, ProjectDetector.detect(project).orElseThrow().root());
        } finally {
            System.setProperty("java.io.tmpdir", before);
        }
    }

    @TempDir
    Path dir;

    private Path write(String name, String text) throws Exception {
        Path p = dir.resolve(name);
        Files.createDirectories(p.getParent());
        return Files.writeString(p, text);
    }

    private Project detect(String from) {
        return ProjectDetector.detect(dir.resolve(from)).orElseThrow();
    }

    private static String command(Project p, Kind kind) {
        return p.first(kind).map(ProjectTask::display).orElse("-");
    }

    private static ShellProfile shell(ShellProfile.Kind kind) {
        return new ShellProfile("x", "x", "fth-terminal", kind, List.of("x"), Map.of());
    }

    @Test
    void mavenUsesTheTopmostModuleAndItsWrapper() throws Exception {
        write("app/pom.xml", "<project><build><plugin>spring-boot-maven-plugin</plugin></build></project>");
        write("app/mvnw.cmd", "");
        write("app/modul/pom.xml", "<project/>");
        Files.createDirectories(dir.resolve("app/modul/src/main/java"));
        Project p = detect("app/modul/src/main/java");
        assertEquals(dir.resolve("app"), p.root());
        assertEquals("Maven", p.type());
        assertEquals("./mvnw spring-boot:run", command(p, Kind.RUN));
        assertEquals("./mvnw compile", command(p, Kind.BUILD));
        assertEquals("./mvnw test", command(p, Kind.TEST));
        ProjectTask test = p.first(Kind.TEST).orElseThrow();
        assertEquals(".\\mvnw.cmd test", test.command(shell(ShellProfile.Kind.POWERSHELL)));
        assertEquals("mvnw.cmd test", test.command(shell(ShellProfile.Kind.CMD)));
        assertEquals("./mvnw test", test.command(shell(ShellProfile.Kind.BASH)));
        assertEquals("app", p.name());
    }

    @Test
    void plainMavenHasNoRunTask() throws Exception {
        write("p/pom.xml", "<project/>");
        Project p = detect("p");
        assertEquals("-", command(p, Kind.RUN));
        assertEquals("mvn test", command(p, Kind.TEST));
        assertTrue(p.tasks().stream().anyMatch(t -> t.name().equals("clean")));
    }

    @Test
    void gradleWithApplicationPlugin() throws Exception {
        write("g/settings.gradle", "rootProject.name = 'g'");
        write("g/gradlew.bat", "");
        write("g/app/build.gradle", "plugins { id 'application' }");
        Project p = detect("g/app");
        assertEquals(dir.resolve("g"), p.root(), "settings.gradle markiert den Build");
        assertEquals("Gradle", p.type());
        assertEquals(".\\gradlew.bat test", p.first(Kind.TEST).orElseThrow().command(shell(ShellProfile.Kind.POWERSHELL)));
        assertEquals("gradlew.bat test", p.first(Kind.TEST).orElseThrow().command(shell(ShellProfile.Kind.CMD)));
        assertEquals("./gradlew test", p.first(Kind.TEST).orElseThrow().command(shell(ShellProfile.Kind.BASH)));
        Project app = ProjectDetector.at(dir.resolve("g/app")).orElseThrow();
        assertEquals("gradle run", command(app, Kind.RUN), "ohne Wrapper im Modul");
    }

    /** Eclipse RCP mit Tycho: bauen und testen mit verify, starten das zuletzt gebaute Produkt. */
    @Test
    void eclipseRcpWithTycho() throws Exception {
        write("rcp/pom.xml", "<project><build><plugins><plugin><artifactId>tycho-maven-plugin</artifactId></plugin></plugins></build></project>");
        Project p = ProjectDetector.at(dir.resolve("rcp")).orElseThrow();
        assertEquals("Eclipse RCP (Tycho)", p.type());
        assertEquals("mvn verify -DskipTests", command(p, Kind.BUILD));
        assertEquals("mvn verify", command(p, Kind.TEST));
        assertTrue(p.first(Kind.RUN).isEmpty(), "noch nichts gebaut");
        String os = dev.gimbal.terminal.ShellRegistry.isWindows() ? "win32" : System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("mac") ? "macosx" : "linux";
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? "kasse.exe" : "kasse";
        write("rcp/product/target/products/kasse.product/" + os + "/win32/x86_64/" + exe, "");
        write("rcp/product/target/products/kasse.product/" + os + "/win32/x86_64/kasse.ini", "-vm");
        Project built = ProjectDetector.at(dir.resolve("rcp")).orElseThrow();
        assertTrue(built.first(Kind.RUN).orElseThrow().tool().endsWith(exe));
        // Ohne poms in den Modulen: Tycho als Erweiterung
        write("pomless/pom.xml", "<project/>");
        write("pomless/.mvn/extensions.xml", "<extensions><extension><artifactId>tycho-build</artifactId></extension></extensions>");
        assertEquals("Eclipse RCP (Tycho)", ProjectDetector.at(dir.resolve("pomless")).orElseThrow().type());
    }

    /** "run" gibt es nur mit dem Plugin; das Wort allein, etwa im Paketnamen, braechte einen Knopf, der scheitert. */
    @Test
    void gradleRunsOnlyWithTheApplicationPlugin() throws Exception {
        for (String build : new String[]{"plugins { java }\ngroup = 'com.example.application'\n// later: application",
                "plugins { java }\ntasks.test { systemProperty('applicationName', 'x') }"}) {
            write("ohne/build.gradle", build);
            assertTrue(ProjectDetector.at(dir.resolve("ohne")).orElseThrow().first(Kind.RUN).isEmpty(), build);
        }
        for (String build : new String[]{"plugins {\n    application\n    kotlin(\"jvm\") version \"2.0\"\n}", "apply plugin: 'application'",
                "plugins { id(\"application\") }", "plugins { java; application }"}) {
            write("mit/build.gradle.kts", build);
            assertEquals("gradle run", command(ProjectDetector.at(dir.resolve("mit")).orElseThrow(), Kind.RUN), build);
        }
    }

    @Test
    void npmScriptsAndPackageManager() throws Exception {
        write("web/package.json", "{\"scripts\":{\"lint\":\"x\",\"test\":\"x\",\"build\":\"x\",\"start\":\"x\",\"dev\":\"x\"}}");
        Project p = detect("web");
        assertEquals("npm run dev", command(p, Kind.RUN), "dev geht vor start");
        assertEquals("npm run build", command(p, Kind.BUILD));
        assertEquals("npm run test", command(p, Kind.TEST));
        assertEquals("npm.cmd run test", p.first(Kind.TEST).orElseThrow().command(shell(ShellProfile.Kind.POWERSHELL)));
        assertEquals("npm run test", p.first(Kind.TEST).orElseThrow().command(shell(ShellProfile.Kind.CMD)));
        assertEquals(Kind.OTHER, p.tasks().get(p.tasks().size() - 1).kind(), "Sonstiges zuletzt");
        write("web/pnpm-lock.yaml", "");
        assertEquals("pnpm test", command(detect("web"), Kind.TEST));
        write("kaputt/package.json", "{nicht json");
        assertTrue(detect("kaputt").tasks().isEmpty());
    }

    @Test
    void otherEcosystems() throws Exception {
        write("rs/Cargo.toml", "[package]");
        assertEquals("cargo run", command(detect("rs"), Kind.RUN));
        assertEquals("cargo test", command(detect("rs"), Kind.TEST));

        write("go/go.mod", "module x");
        write("go/main.go", "package main\nfunc main() {}");
        assertEquals("go run .", command(detect("go"), Kind.RUN));
        write("golib/go.mod", "module y");
        write("golib/lib.go", "package lib");
        assertEquals("-", command(detect("golib"), Kind.RUN));
        assertEquals("go test ./...", command(detect("golib"), Kind.TEST));

        write("cs/App.csproj", "<Project/>");
        assertEquals("dotnet run", command(detect("cs"), Kind.RUN));
        write("sln/All.sln", "");
        assertEquals("-", command(detect("sln"), Kind.RUN));
        assertEquals("dotnet test", command(detect("sln"), Kind.TEST));

        write("py/requirements.txt", "pytest\n");
        write("py/main.py", "print(1)");
        assertEquals("python main.py", command(detect("py"), Kind.RUN));
        assertEquals("python -m pytest", command(detect("py"), Kind.TEST));
        write("dj/manage.py", "");
        Files.createDirectories(dir.resolve("dj/tests"));
        assertEquals("python manage.py runserver", command(detect("dj"), Kind.RUN));
        assertEquals("python -m unittest", command(detect("dj"), Kind.TEST));

        write("mk/Makefile", "all: app\napp:\n\tcc x.c\ntest:\n\t./t\nrun: app\n\t./app\nX := 1\n");
        Project make = detect("mk");
        assertEquals("make", command(make, Kind.BUILD));
        assertEquals("make test", command(make, Kind.TEST));
        assertEquals("make run", command(make, Kind.RUN));
        assertFalse(make.tasks().stream().anyMatch(t -> t.name().equals("X")), "Variablen sind keine Ziele");
    }

    @Test
    void combinesTypesInOneFolderAndFindsNothingElsewhere() throws Exception {
        write("both/pom.xml", "<project/>");
        write("both/package.json", "{\"scripts\":{\"test\":\"x\"}}");
        Project p = detect("both");
        assertEquals("Maven + npm", p.type());
        assertEquals("mvn test", command(p, Kind.TEST), "das erste Werkzeug gewinnt");
        Files.createDirectories(dir.resolve("leer"));
        assertTrue(ProjectDetector.detect(dir.resolve("leer")).isEmpty());
        assertTrue(ProjectDetector.detect(null).isEmpty());
        for (String key : new String[]{"java.io.tmpdir", "user.home"}) {
            assertTrue(PathUtil.neverAProject(Path.of(System.getProperty(key))), key);
        }
        assertTrue(PathUtil.neverAProject(dir.getRoot()));
        assertFalse(PathUtil.neverAProject(dir));
    }

    @Test
    void formatsDurations() {
        assertEquals("5 s", Runner.format(5));
        assertEquals("2 min 5 s", Runner.format(125));
        assertEquals("fth-check-circle", Runner.icon(Kind.TEST));
    }
}
