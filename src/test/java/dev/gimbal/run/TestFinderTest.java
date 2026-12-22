package dev.gimbal.run;

import dev.gimbal.run.TestFinder.TestCase;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.ShellProfile.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TestFinderTest {
    @TempDir
    Path dir;

    private static final String JUNIT = """
            package demo;

            import org.junit.jupiter.api.Test;

            class RechnerTest {
                @Test
                void addiert() {
                }

                @org.junit.jupiter.api.Test
                @DisplayName("mit Namen")
                public void zieht_ab() throws Exception {
                }

                @ParameterizedTest
                @ValueSource(ints = {1, 2})
                void viele(int x) {
                }

                void keinTest() {
                }
            }
            """;

    private Path write(String path, String text) throws Exception {
        Path p = dir.resolve(path);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
        return p;
    }

    private static List<TestCase> find(Path file, String language) throws Exception {
        return TestFinder.find(file, language, Files.readString(file));
    }

    private static TestCase named(List<TestCase> all, String name) {
        return all.stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow(() -> new AssertionError(name + " fehlt in " + all));
    }

    private static int line(Path file, String part) throws Exception {
        String text = Files.readString(file);
        return (int) text.substring(0, text.indexOf(part)).chars().filter(c -> c == '\n').count();
    }

    @Test
    void junitWithMaven() throws Exception {
        write("pom.xml", "<project/>");
        Path f = write("src/test/java/demo/RechnerTest.java", JUNIT);
        List<TestCase> all = find(f, "java");
        assertEquals(4, all.size(), all.toString());
        TestCase klasse = named(all, "RechnerTest");
        assertTrue(klasse.group());
        assertEquals(line(f, "class RechnerTest"), klasse.line());
        assertEquals(List.of("test", "-Dtest=demo.RechnerTest", "-Dsurefire.failIfNoSpecifiedTests=false"), klasse.command().get().words());
        TestCase add = named(all, "RechnerTest.addiert");
        assertEquals(line(f, "void addiert"), add.line(), "Knopf an der Methode, nicht an der Annotation");
        ProjectTask task = add.command().get();
        assertEquals("mvn", task.tool());
        assertEquals(dir, task.dir());
        assertEquals(List.of("test", "-Dtest=demo.RechnerTest#addiert", "-Dsurefire.failIfNoSpecifiedTests=false"), task.words());
        assertEquals(line(f, "public void zieht_ab"), named(all, "RechnerTest.zieht_ab").line());
        assertEquals(line(f, "void viele"), named(all, "RechnerTest.viele").line());
        assertTrue(all.stream().noneMatch(t -> t.name().contains("keinTest")));
    }

    /** Tests in @Nested-Klassen: Maven und Gradle finden sie nur als Aussen$Innen, sonst liefe still gar nichts. */
    @Test
    void nestedTestClasses() throws Exception {
        write("pom.xml", "<project/>");
        Path f = write("src/test/java/demo/KontoTest.java", """
                package demo;

                class KontoTest {
                    @Test
                    void eroeffnet() {
                        String s = "{ keine Klammer }";
                        char c = '}';
                    }

                    @Nested
                    class Abheben {
                        @Test
                        void mitDeckung() {
                            if (true) { }
                        }

                        @Nested
                        static class Ueberzogen {
                            @Test void lehntAb() { }
                        }

                        @Test
                        void ohneDeckung() {
                        }
                    }

                    @Test
                    void schliesst() {
                    }
                }
                """);
        List<TestCase> all = find(f, "java");
        assertEquals("-Dtest=demo.KontoTest#eroeffnet", named(all, "KontoTest.eroeffnet").command().get().words().get(1));
        assertEquals("-Dtest=demo.KontoTest$Abheben#mitDeckung", named(all, "KontoTest.Abheben.mitDeckung").command().get().words().get(1));
        assertEquals("-Dtest=demo.KontoTest$Abheben$Ueberzogen#lehntAb", named(all, "KontoTest.Abheben.Ueberzogen.lehntAb").command().get().words().get(1));
        assertEquals("-Dtest=demo.KontoTest$Abheben#ohneDeckung", named(all, "KontoTest.Abheben.ohneDeckung").command().get().words().get(1));
        assertEquals("-Dtest=demo.KontoTest#schliesst", named(all, "KontoTest.schliesst").command().get().words().get(1), "nach der inneren Klasse wieder aussen");
        assertEquals("'-Dtest=demo.KontoTest$Abheben#mitDeckung'", named(all, "KontoTest.Abheben.mitDeckung").command().get().command(new ShellProfile("b", "Bash", "", Kind.BASH, List.of("bash"), Map.of()))
                .split(" ")[2], "das $ bleibt in der Shell, was es ist");
    }

    @Test
    void annotationsWithBracketsOnTheSameLine() throws Exception {
        write("pom.xml", "<project/>");
        Path f = write("src/test/java/demo/KlammerTest.java", """
                package demo;

                class KlammerTest {
                    @Test @DisplayName("teilt (durch null)") void teilt() {
                    }

                    @Test
                    @DisplayName("Klammer zu ) im Text") @Tag("schnell") public void zweite() {
                    }

                    @Test @Timeout(value = 5, unit = java.util.concurrent.TimeUnit.SECONDS) void dritte() {
                    }
                }
                """);
        List<TestCase> all = find(f, "java");
        assertEquals(line(f, "void teilt"), named(all, "KlammerTest.teilt").line());
        assertEquals(line(f, "public void zweite"), named(all, "KlammerTest.zweite").line());
        assertEquals(line(f, "void dritte"), named(all, "KlammerTest.dritte").line());
        assertEquals(4, all.size(), all.toString());
    }
    @Test
    void mavenModuleBuildsWhatItNeeds() throws Exception {
        write("pom.xml", "<project/>");
        write("mvnw.cmd", "");
        write("kern/pom.xml", "<project/>");
        Path f = write("kern/src/test/java/demo/RechnerTest.java", JUNIT);
        ProjectTask task = named(find(f, "java"), "RechnerTest.addiert").command().get();
        assertEquals("./mvnw", task.tool());
        assertEquals(dir, task.dir());
        assertEquals(List.of("-pl", "kern", "-am", "test", "-Dtest=demo.RechnerTest#addiert", "-Dsurefire.failIfNoSpecifiedTests=false"), task.words());
    }

    @Test
    void junitWithGradle() throws Exception {
        write("settings.gradle", "");
        write("app/build.gradle", "");
        Path f = write("app/src/test/java/demo/RechnerTest.java", JUNIT);
        ProjectTask task = named(find(f, "java"), "RechnerTest.addiert").command().get();
        assertEquals("gradle", task.tool());
        assertEquals(dir, task.dir());
        assertEquals(List.of(":app:test", "--tests", "demo.RechnerTest.addiert"), task.words());
    }

    @Test
    void javaWithoutBuildHasNoButtons() throws Exception {
        assertTrue(find(write("RechnerTest.java", JUNIT), "java").isEmpty(), "ohne Maven oder Gradle kein Testlauf");
    }

    @Test
    void pytest() throws Exception {
        write("pyproject.toml", "[tool.pytest.ini_options]\n");
        Path venv = write(".venv/" + (dev.gimbal.terminal.ShellRegistry.isWindows() ? "Scripts/python.exe" : "bin/python"), "");
        Path f = write("tests/test_rechner.py", """
                import pytest

                def test_addiert():
                    assert 1 + 1 == 2

                class TestKlasse:
                    def test_in_klasse(self):
                        def test_innen():
                            pass

                def hilfe():
                    pass
                """);
        List<TestCase> all = find(f, "python");
        assertEquals(List.of("test_addiert", "TestKlasse", "TestKlasse.test_in_klasse"), all.stream().map(TestCase::name).toList());
        ProjectTask task = named(all, "TestKlasse.test_in_klasse").command().get();
        assertEquals(venv.toString(), task.tool(), "Python der virtuellen Umgebung");
        assertEquals(List.of("-m", "pytest", "tests/test_rechner.py::TestKlasse::test_in_klasse"), task.words());
        assertEquals(List.of("-m", "pytest", "tests/test_rechner.py::TestKlasse"), named(all, "TestKlasse").command().get().words());
    }

    @Test
    void unittest() throws Exception {
        write("requirements.txt", "");
        write(".venv/" + (dev.gimbal.terminal.ShellRegistry.isWindows() ? "Scripts/python.exe" : "bin/python"), "");
        Path f = write("pkg/test_rechner.py", """
                import unittest

                class RechnerTest(unittest.TestCase):
                    def test_eins(self):
                        pass

                def test_frei():
                    pass
                """);
        List<TestCase> all = find(f, "python");
        assertEquals(List.of("RechnerTest", "RechnerTest.test_eins"), all.stream().map(TestCase::name).toList(), "unittest kennt nur Methoden");
        assertEquals(List.of("-m", "unittest", "pkg.test_rechner.RechnerTest.test_eins"), all.get(1).command().get().words());
    }

    @Test
    void ordinaryPythonHasNoButtons() throws Exception {
        assertTrue(find(write("skript.py", "def test_like():\n    pass\n"), "python").isEmpty());
    }

    @Test
    void go() throws Exception {
        Path f = write("rechner/rechner_test.go", """
                package rechner

                import "testing"

                func TestAddiert(t *testing.T) {
                }

                func hilfe(t *testing.T) {
                }
                """);
        List<TestCase> all = find(f, "go");
        assertEquals(1, all.size());
        ProjectTask task = all.get(0).command().get();
        assertEquals(dir.resolve("rechner"), task.dir());
        assertEquals("test", task.args());
        assertEquals(List.of("-run", "^TestAddiert$", "."), task.words());
        assertTrue(find(write("rechner/rechner.go", Files.readString(f)), "go").isEmpty(), "nur in _test.go");
    }

    @Test
    void vitestAndJestTakeTheNameAsPattern() throws Exception {
        write("package.json", "{\"devDependencies\":{\"vitest\":\"3\"}}");
        Path f = write("src/summe.test.ts", """
                import { describe, it, test } from 'vitest';

                describe('Summe', () => {
                  it('rechnet 1 + 2 (richtig)', () => {});
                  test.skip("überspringt", () => {});
                });
                """);
        List<TestCase> all = find(f, "typescript");
        assertEquals(List.of("Summe", "rechnet 1 + 2 (richtig)", "überspringt"), all.stream().map(TestCase::name).toList());
        assertTrue(all.get(0).group());
        assertEquals(List.of("vitest", "run", "src/summe.test.ts", "-t", "rechnet 1 \\+ 2 \\(richtig\\)"), all.get(1).command().get().words());
        assertEquals("npx", all.get(1).command().get().tool());

        write("package.json", "{\"devDependencies\":{\"jest\":\"30\"}}");
        Path j = write("summe.test.js", "test('a', () => {});\n");
        assertEquals(List.of("jest", "summe.test.js", "-t", "a"), find(j, "javascript").get(0).command().get().words());
    }

    @Test
    void nodeTest() throws Exception {
        Path f = write("rechner.test.mjs", "import test from 'node:test';\ntest('addiert', () => {});\n");
        ProjectTask task = find(f, "javascript").get(0).command().get();
        assertEquals("node", task.tool());
        assertEquals(List.of("--test", "--test-name-pattern=addiert", "rechner.test.mjs"), task.words());
        assertTrue(find(write("kein.test.js", "test('x', () => {});\n"), "javascript").isEmpty(), "ohne Testwerkzeug kein Knopf");
    }

    @Test
    void namesAreQuotedForEachShell() {
        ProjectTask t = new ProjectTask("x", ProjectTask.Kind.TEST, "npx", "", dir, List.of("jest", "-t", "a b's"));
        ShellProfile ps = new ShellProfile("ps", "PowerShell", "", Kind.POWERSHELL, List.of("pwsh"), Map.of());
        ShellProfile bash = new ShellProfile("b", "Bash", "", Kind.BASH, List.of("bash"), Map.of());
        assertEquals("npx.cmd jest -t 'a b''s'", t.command(ps));
        assertEquals("npx jest -t 'a b'\\''s'", t.command(bash));
        ProjectTask maven = new ProjectTask("x", ProjectTask.Kind.TEST, "mvn", "", dir, List.of("-Dtest=demo.A#b"));
        assertEquals("mvn '-Dtest=demo.A#b'", maven.command(ps), "PowerShell trennt -Dname=wert sonst am Punkt");
        ProjectTask venv = new ProjectTask("x", ProjectTask.Kind.TEST, "C:\\Mein Projekt\\.venv\\Scripts\\python.exe", "", dir, List.of("-m", "pytest"));
        assertEquals("& 'C:\\Mein Projekt\\.venv\\Scripts\\python.exe' -m pytest", venv.command(ps));
    }
}
