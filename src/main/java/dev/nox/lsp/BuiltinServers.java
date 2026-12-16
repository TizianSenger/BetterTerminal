package dev.nox.lsp;

import dev.nox.terminal.ShellRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Alle Sprachserver ausser Java. Die Node-basierten liegen im fertigen Paket bei (siehe scripts/servers);
 * Go, Rust, C# und C++ brauchen ohnehin ihr eigenes Werkzeug auf dem Rechner und werden nur erkannt.
 */
final class BuiltinServers {
    private final Path base;

    /** @param base Ordner fuer nachtraeglich abgelegte Server, {@code ~/.nox/lsp} */
    BuiltinServers(Path base) {
        this.base = base;
    }

    List<ServerSpec> all() {
        return List.of(
                node("python", "Python (Pyright)", Set.of("python"), "pyright", "pyright/langserver.index.js", "pyright-langserver", "--stdio")
                        .roots("pyproject.toml", "setup.py", "requirements.txt", "pyrightconfig.json")
                        .settings(BuiltinServers::python),
                node("typescript", "TypeScript / JavaScript", Set.of("typescript", "javascript"), "typescript@5 typescript-language-server",
                        "typescript-language-server/lib/cli.mjs", "typescript-language-server", "--stdio")
                        .roots("tsconfig.json", "jsconfig.json", "package.json"),
                node("html", "HTML", Set.of("html"), "vscode-langservers-extracted",
                        "vscode-langservers-extracted/bin/vscode-html-language-server", "vscode-html-language-server", "--stdio")
                        .options(r -> Map.of("provideFormatter", true, "embeddedLanguages", Map.of("css", true, "javascript", true))).readsOnly(),
                node("css", "CSS, SCSS, Less", Set.of("css"), "vscode-langservers-extracted",
                        "vscode-langservers-extracted/bin/vscode-css-language-server", "vscode-css-language-server", "--stdio")
                        .options(r -> Map.of("provideFormatter", true))
                        .settings(r -> Map.of("css", Map.of("validate", true), "scss", Map.of("validate", true), "less", Map.of("validate", true))).readsOnly(),
                node("json", "JSON", Set.of("json"), "vscode-langservers-extracted",
                        "vscode-langservers-extracted/bin/vscode-json-language-server", "vscode-json-language-server", "--stdio")
                        .options(r -> Map.of("provideFormatter", true))
                        .settings(r -> Map.of("json", Map.of("validate", Map.of("enable", true), "format", Map.of("enable", true)))).readsOnly(),
                // Ohne Schema-Verzeichnis, sonst holt der Server ungefragt Daten von schemastore.org.
                node("yaml", "YAML", Set.of("yaml"), "yaml-language-server", "yaml-language-server/bin/yaml-language-server", "yaml-language-server", "--stdio")
                        .settings(r -> Map.of("yaml", Map.of("validate", true, "hover", true, "completion", true,
                                "schemaStore", Map.of("enable", false)))).readsOnly(),
                node("bash", "Bash", Set.of("shell"), "bash-language-server", "bash-language-server/out/cli.js", "bash-language-server", "start").readsOnly(),
                ServerSpec.of("go", "Go", Set.of("go"), r -> Programs.command("gopls"))
                        .roots("go.mod", "go.work").install("go install golang.org/x/tools/gopls@latest"),
                ServerSpec.of("rust", "Rust", Set.of("rust"), r -> Programs.command("rust-analyzer"))
                        .roots("Cargo.toml").install("rustup component add rust-analyzer"),
                ServerSpec.of("csharp", "C# (braucht das .NET SDK)", Set.of("csharp"), r -> Programs.command("csharp-ls"))
                        .roots("*.sln", "*.slnx", "*.csproj").install("dotnet tool install --global csharp-ls"),
                ServerSpec.of("cpp", "C / C++", Set.of("c"), r -> Programs.command("clangd"))
                        .roots("compile_commands.json", "CMakeLists.txt").install("winget install LLVM.LLVM"));
    }

    /** Sucht zuerst im Paket, dann in {@code ~/.nox/lsp/servers}, dann auf dem PATH. */
    private ServerSpec node(String id, String name, Set<String> languages, String npm, String script, String program, String... args) {
        return ServerSpec.of(id, name, languages, root -> {
            Optional<Path> node = nodeProgram();
            for (Path dir : serverDirs()) {
                Path file = dir.resolve("node_modules").resolve(script);
                if (node.isEmpty() || !Files.isRegularFile(file)) continue;
                List<String> command = new ArrayList<>(List.of(node.get().toString(), file.toString()));
                command.addAll(List.of(args));
                return Optional.of(command);
            }
            return Programs.command(program, args);
        }).install("npm install -g " + npm);
    }

    private List<Path> serverDirs() {
        String bundle = System.getProperty("nox.bundle", "");
        List<Path> dirs = new ArrayList<>();
        if (!bundle.isEmpty()) dirs.add(Path.of(bundle, "servers"));
        dirs.add(base.resolve("servers"));
        return dirs;
    }

    private static Optional<Path> nodeProgram() {
        String exe = ShellRegistry.isWindows() ? "node.exe" : "node";
        String bundle = System.getProperty("nox.bundle", "");
        if (!bundle.isEmpty() && Files.isRegularFile(Path.of(bundle, "node", exe))) return Optional.of(Path.of(bundle, "node", exe));
        return ShellRegistry.findOnPath(exe);
    }

    /** Benutzt die virtuelle Umgebung des Projekts, falls es eine gibt; sonst fehlen deren Pakete. */
    private static Map<String, Object> python(Path root) {
        Map<String, Object> analysis = Map.of("autoSearchPaths", true, "useLibraryCodeForTypes", true,
                "diagnosticMode", "openFilesOnly", "typeCheckingMode", "standard");
        for (String env : new String[]{".venv", "venv", "env"}) {
            Path python = root.resolve(env).resolve(ShellRegistry.isWindows() ? "Scripts/python.exe" : "bin/python");
            if (Files.isRegularFile(python)) return Map.of("python", Map.of("pythonPath", python.toString(), "analysis", analysis));
        }
        return Map.of("python", Map.of("analysis", analysis));
    }
}
