package dev.gimbal.lsp;

import java.util.Locale;
import dev.gimbal.core.Bundle;
import dev.gimbal.core.Http;
import dev.gimbal.core.PathUtil;
import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

/** Eclipse JDT Language Server: dieselbe Java-Engine, die auch die Java-Erweiterung von VS Code benutzt. */
public final class JavaServer {
    public static final String ID = "jdtls";
    public static final int MIN_JAVA = 21;
    /** Letzte Version, die mit JDK 21 laeuft; ab 1.62.0 verlangt der Server Java 25. */
    private static final String VERSION = "1.61.0";
    private static final URI DOWNLOAD = URI.create("https://download.eclipse.org/jdtls/milestones/" + VERSION
            + "/jdt-language-server-1.61.0-202609031315.tar.gz");
    /** Fest hinterlegt: Ein veraendertes Archiv wird nicht ausgefuehrt. Beim Versionswechsel mit anpassen. */
    private static final String SHA256 = "338e7e73d61836651ba2453919a0d34fa763eb4e7c03342092309bffb8934c64";

    private final Path base;
    private final Supplier<String> customJdk;

    /** @param customJdk vom Nutzer gewaehlter JDK-Ordner, leer = automatisch */
    public JavaServer(Path base, Supplier<String> customJdk) {
        this.base = base;
        this.customJdk = customJdk;
    }

    public ServerSpec spec() {
        return ServerSpec.of(ID, "Java (Eclipse JDT)", Set.of("java"), this::command)
                .roots("pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle")
                .install("Downloads about 50 MB from eclipse.org once and needs JDK 21 or later.").options(this::options);
    }

    /** Im fertigen Paket und beim Entwickeln liegt der Server im Bundle, sonst wird er nach ~/.gimbal/lsp geladen. */
    private Path home() {
        return Bundle.resolve("jdtls-" + VERSION).orElse(base.resolve("jdtls-" + VERSION));
    }

    /** JDK, mit dem der Server laeuft: das gewaehlte, dann JAVA_HOME, dann das mitgelieferte, dann gefundene. */
    public Optional<Path> jdk() {
        Optional<Path> custom = custom();
        return custom.isPresent() && Programs.version(custom.get()) >= MIN_JAVA ? custom : Programs.jdk(MIN_JAVA);
    }

    /** Zum Starten von Programmen: Ein neues Java fuehrt auch aelteres aus, umgekehrt nicht. */
    public Optional<Path> newestJdk() {
        return Programs.jdks().entrySet().stream().max(Map.Entry.comparingByKey()).map(Map.Entry::getValue);
    }

    private Optional<Path> custom() {
        String path = customJdk.get();
        return path.isBlank() ? Optional.empty() : Optional.of(Path.of(path));
    }

    /** Hauptversion eines JDK-Ordners, 0 wenn es keiner ist. */
    public static int versionOf(Path home) {
        return Programs.version(home);
    }

    public boolean installed() {
        return Files.isDirectory(home().resolve("plugins"));
    }

    public boolean hasJdk() {
        return jdk().isPresent();
    }

    /** Laedt, prueft und entpackt. Blockiert. */
    public void install(DoubleConsumer progress) throws IOException, InterruptedException {
        if (installed()) return;
        Files.createDirectories(base);
        Path archive = Files.createTempFile(base, "jdtls", ".tar.gz");
        Path unpacked = Files.createTempDirectory(base, "unpack");
        try {
            download(archive, progress);
            unpack(archive, unpacked);
            Files.move(unpacked, home(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(archive);
            PathUtil.deleteTree(unpacked); // nur noch da, wenn etwas schiefging
        }
    }

    private static void download(Path target, DoubleConsumer progress) throws IOException, InterruptedException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (HttpClient http = Http.client()) {
            HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(DOWNLOAD).build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() != 200) throw new IOException("eclipse.org answered with HTTP " + r.statusCode());
            long total = r.headers().firstValueAsLong("Content-Length").orElse(-1);
            try (InputStream in = new DigestInputStream(r.body(), digest); var out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[1 << 16];
                long done = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    done += n;
                    if (total > 0) progress.accept((double) done / total);
                }
            }
        }
        if (!SHA256.equals(HexFormat.of().formatHex(digest.digest()))) {
            throw new IOException("The checksum does not match, the download was discarded.");
        }
    }

    /** tar gehoert seit Windows 10 zum System. */
    private static void unpack(Path archive, Path target) throws IOException, InterruptedException {
        String tar = ShellRegistry.isWindows()
                ? Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", "tar.exe").toString() : "tar";
        Process p = new ProcessBuilder(tar, "-xzf", archive.toString(), "-C", target.toString())
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!p.waitFor(120, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("Unpacking failed: " + out.strip());
    }

    private Optional<List<String>> command(Path root) {
        Optional<Path> jdk = jdk();
        if (!installed() || jdk.isEmpty()) return Optional.empty();
        try {
            Path data = base.resolve("workspaces").resolve(root.getFileName() + "-" + Integer.toHexString(root.toString().toLowerCase(Locale.ROOT).hashCode()));
            // Jeder Arbeitsbereich bekommt eine eigene Konfiguration, damit mehrere Projekte gleichzeitig laufen koennen.
            Path config = data.resolve("config");
            Files.createDirectories(config);
            String os = ShellRegistry.isWindows() ? "win" : System.getProperty("os.name").startsWith("Mac") ? "mac" : "linux";
            Files.copy(home().resolve("config_" + os + "/config.ini"), config.resolve("config.ini"), StandardCopyOption.REPLACE_EXISTING);
            List<String> c = new ArrayList<>(List.of(jdk.get().resolve("bin/java").toString(),
                    "-Declipse.application=org.eclipse.jdt.ls.core.id1",
                    "-Dosgi.bundles.defaultStartLevel=4",
                    "-Declipse.product=org.eclipse.jdt.ls.core.product",
                    "-Dfile.encoding=UTF-8",
                    "-Xmx1G",
                    "--add-modules=ALL-SYSTEM",
                    "--add-opens", "java.base/java.util=ALL-UNNAMED",
                    "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                    "-jar", launcherJar().toString(),
                    "-configuration", config.toString(),
                    "-data", data.resolve("data").toString()));
            c.addAll(1, TrustStore.arguments(jdk.get(), base.resolve("truststore.p12")));
            return Optional.of(c);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Path launcherJar() throws IOException {
        try (DirectoryStream<Path> s = Files.newDirectoryStream(home().resolve("plugins"), "org.eclipse.equinox.launcher_*.jar")) {
            for (Path jar : s) return jar;
            throw new IOException("The Java language server is incomplete");
        }
    }

    /**
     * Alle installierten JDKs. Der Server waehlt daraus das zur Java-Version des Projekts passende; die Version
     * selbst kommt aus pom.xml oder build.gradle.
     */
    private List<Map<String, Object>> runtimes() {
        List<Map<String, Object>> list = new ArrayList<>();
        Map<Integer, Path> jdks = Programs.jdks();
        custom().ifPresent(p -> {
            if (Programs.version(p) > 0) jdks.put(Programs.version(p), p);
        });
        jdks.forEach((version, home) -> list.add(Map.of(
                "name", version == 8 ? "JavaSE-1.8" : "JavaSE-" + version, "path", home.toString())));
        return list;
    }

    private Map<String, Object> options(Path root) {
        Map<String, Object> java = Map.of(
                "configuration", Map.of("updateBuildConfiguration", "automatic", "runtimes", runtimes()),
                "signatureHelp", Map.of("enabled", true),
                "maven", Map.of("downloadSources", true),
                "completion", Map.of("guessMethodArguments", "off", "maxResults", 60),
                "compile", Map.of("nullAnalysis", Map.of("mode", "disabled")));
        return Map.of(
                "workspaceFolders", List.of(root.toUri().toString()),
                "settings", Map.of("java", java),
                "extendedClientCapabilities", Map.of(
                        "classFileContentsSupport", true,
                        "resolveAdditionalTextEditsSupport", true,
                        "shouldLanguageServerExitOnShutdown", true));
    }
}
