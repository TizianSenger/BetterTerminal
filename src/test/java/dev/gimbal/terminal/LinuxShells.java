package dev.gimbal.terminal;

import dev.gimbal.terminal.ShellProfile.Kind;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** zsh und fish in WSL, wenn sie dort installiert sind. */
final class LinuxShells {
    private LinuxShells() {}

    /** Dieselbe Umgebung wie das Profil von Gimbal, nur mit einer anderen Shell statt der eingestellten. */
    static Stream<ShellProfile> of(List<ShellProfile> all) {
        List<ShellProfile> out = new ArrayList<>();
        for (ShellProfile wsl : all.stream().filter(p -> p.kind() == Kind.WSL).toList()) {
            for (String path : ask(wsl, "command -v zsh; command -v fish")) {
                List<String> command = new ArrayList<>(wsl.command());
                command.addAll(List.of("--", path));
                out.add(new ShellProfile(wsl.id(), path.substring(path.lastIndexOf('/') + 1) + " in " + wsl.name(), wsl.icon(), Kind.WSL, command, wsl.env()));
            }
        }
        return out.stream();
    }

    private static List<String> ask(ShellProfile wsl, String script) {
        List<String> command = new ArrayList<>(wsl.command());
        command.addAll(List.of("--", "sh", "-c", script));
        try {
            Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return said.lines().filter(l -> l.startsWith("/")).toList();
        } catch (IOException e) {
            return List.of();
        }
    }
}
