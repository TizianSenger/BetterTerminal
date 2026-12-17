package dev.gimbal.terminal;

import dev.gimbal.ext.WorkEvents.Task;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Versteht genug von Befehlen und ihrer Ausgabe, um Builds, Tests und deren Ergebnis zu erkennen. */
final class CommandInsight {
    /** Nur am Anfang eines Befehls: "cd mvn" ist kein Build. */
    private static final String START = "(?:^|[;&|]\\s*)(?:npx\\s+)?(?:\\S*[\\\\/])?";
    private static final String JAVA = START + "(?:mvnw?|gradlew?)(?:\\.cmd|\\.bat)?\\s";
    private static final String NODE = START + "(?:npm|pnpm|yarn|bun)(?:\\.cmd)?\\s+(?:run\\s+)?";
    /** Startet ein Programm, das weiterlaeuft; kein Build, auch wenn mvn davorsteht. */
    private static final Pattern SERVER = Pattern.compile("spring-boot:run|quarkus:dev|javafx:run|exec:java|bootRun|--watch|"
            + START + "gradlew?(?:\\.bat)?\\s+run\\b|" + NODE + "(?:dev|start|serve|watch)\\b");
    private static final Pattern TEST = Pattern.compile(JAVA + ".*\\b(?:test|verify|check)\\b|" + NODE + "test\\b|"
            + START + "(?:pytest|vitest|jest)\\b|" + START + "python3?\\s+-m\\s+(?:pytest|unittest)\\b|"
            + START + "(?:cargo|go|dotnet)\\s+test\\b|" + START + "make\\s+(?:test|check)\\b");
    private static final Pattern BUILD = Pattern.compile(JAVA + "|" + NODE + "(?:build|install|ci|i)\\b|"
            + START + "(?:cargo\\s+(?:build|check|clippy)|go\\s+(?:build|vet)|dotnet\\s+(?:build|restore|publish|pack)|"
            + "make|ninja|msbuild|javac|tsc|cmake|docker\\s+(?:compose\\s+)?build|pip3?\\s+install)\\b");

    private static final Pattern GIT = Pattern.compile("(?:^|[\\s&;])git\\s+(?:-\\S+\\s+(?:\\S+\\s+)?)*(commit|push)\\b");

    /** Zeilen wie "Tests run: 189, Failures: 0, Errors: 1, Skipped: 2" (Maven, JUnit, Gradle-Berichte). */
    private static final Pattern MAVEN = Pattern.compile("Tests run: (\\d+), Failures: (\\d+), Errors: (\\d+), Skipped: (\\d+)");
    private static final Pattern PASSED = Pattern.compile("(\\d+) (?:passed|passing)\\b");
    private static final Pattern FAILED = Pattern.compile("(\\d+) (?:failed|failing)\\b");

    private CommandInsight() {}

    /** @param failed auch mit Fehlern abgebrochene */
    record Tests(int passed, int failed) {}

    static Task taskOf(String command) {
        String c = command.strip() + " ";
        if (SERVER.matcher(c).find()) return Task.OTHER;
        if (TEST.matcher(c).find()) return Task.TEST;
        return BUILD.matcher(c).find() ? Task.BUILD : Task.OTHER;
    }

    /** "commit" oder "push", sonst leer. */
    static String gitAction(String command) {
        Matcher m = GIT.matcher(command);
        return m.find() ? m.group(1) : "";
    }

    /** Ergebnis aus der Zusammenfassung am Ende; die letzte passende Zeile zaehlt. */
    static Optional<Tests> tests(List<String> output) {
        for (int i = output.size() - 1; i >= 0; i--) {
            String line = output.get(i);
            Matcher maven = MAVEN.matcher(line);
            if (maven.find()) {
                int failed = number(maven, 2) + number(maven, 3);
                return Optional.of(new Tests(Math.max(0, number(maven, 1) - failed - number(maven, 4)), failed));
            }
            Matcher passed = PASSED.matcher(line);
            Matcher failed = FAILED.matcher(line);
            boolean p = passed.find();
            boolean f = failed.find();
            if (p || f) return Optional.of(new Tests(p ? number(passed, 1) : 0, f ? number(failed, 1) : 0));
        }
        return Optional.empty();
    }

    private static int number(Matcher m, int group) {
        String s = m.group(group);
        return s.length() > 8 ? Integer.MAX_VALUE / 4 : Integer.parseInt(s);
    }
}
