package dev.gimbal.terminal;

import dev.gimbal.ext.WorkEvents.Task;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandInsightTest {
    @Test
    void recognizesBuildsAndTests() {
        for (String c : new String[]{"mvn test", "mvn -B -q verify", ".\\mvnw.cmd test", "./gradlew check", "npm test", "npm.cmd run test",
                "python -m pytest -q", "cargo test", "go test ./...", "dotnet test", "make check", "cd x; mvn test"}) {
            assertEquals(Task.TEST, CommandInsight.taskOf(c), c);
        }
        for (String c : new String[]{"mvn compile", "mvn clean package", ".\\gradlew.bat assemble", "npm run build", "npm install", "yarn build",
                "cargo build --release", "go build ./...", "dotnet build", "make", "javac A.java", "docker compose build", "pip install x"}) {
            assertEquals(Task.BUILD, CommandInsight.taskOf(c), c);
        }
        for (String c : new String[]{"git status", "ls", "mvn spring-boot:run", "npm run dev", "npm start", "./gradlew run", "cat makefile",
                "echo testen", "node index.js", "npx vitest --watch", "cd mvn"}) {
            assertEquals(Task.OTHER, CommandInsight.taskOf(c), c);
        }
    }

    @Test
    void recognizesGit() {
        assertEquals("commit", CommandInsight.gitAction("git commit -m 'push it'"));
        assertEquals("push", CommandInsight.gitAction("git push origin main"));
        assertEquals("push", CommandInsight.gitAction("git -C ../x push"));
        assertEquals("", CommandInsight.gitAction("git log --grep commit"));
        assertEquals("", CommandInsight.gitAction("git status"));
    }

    @Test
    void readsTestSummaries() {
        assertEquals(new CommandInsight.Tests(185, 2), CommandInsight.tests(List.of(
                "[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0 -- in A",
                "[ERROR] Tests run: 189, Failures: 1, Errors: 1, Skipped: 2", "[INFO] BUILD FAILURE")).orElseThrow());
        assertEquals(new CommandInsight.Tests(3, 1), CommandInsight.tests(List.of("Tests:       1 failed, 3 passed, 4 total")).orElseThrow());
        assertEquals(new CommandInsight.Tests(12, 0), CommandInsight.tests(List.of("==== 12 passed in 0.31s ====")).orElseThrow());
        assertEquals(new CommandInsight.Tests(5, 0), CommandInsight.tests(List.of("test result: ok. 5 passed; 0 failed; 0 ignored")).orElseThrow());
        assertTrue(CommandInsight.tests(List.of("hallo")).isEmpty());
    }
}
