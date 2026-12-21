package dev.gimbal.terminal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Skripte fuer Shells, denen man beim Start keins mitgeben kann: zsh, fish und alles in WSL. Sie liegen als Dateien im
 * Profil, und die Shells finden sie ueber Umgebungsvariablen. An den Einstellungen des Nutzers aendert sich nichts.
 */
final class ShellFolder {
    private static final Logger LOG = Logger.getLogger(ShellFolder.class.getName());
    /** Datei im Paket -> Platz im Ordner. fish sucht unter "fish/vendor_conf.d" in jedem Ordner aus XDG_DATA_DIRS. */
    private static final Map<String, String> FILES = Map.of("git.sh", "git.sh", "wsl.bash", "wsl.bash", "zsh/.zshenv", "zsh/.zshenv",
            "fish/gimbal.fish", "share/fish/vendor_conf.d/gimbal.fish");
    /** Das gilt, wenn XDG_DATA_DIRS leer ist. */
    private static final String STANDARD_DATA = "/usr/local/share:/usr/share";

    private final Path folder;

    private ShellFolder(Path folder) {
        this.folder = folder;
    }

    static ShellFolder install(Path folder) {
        FILES.forEach((from, to) -> {
            try (InputStream in = ShellFolder.class.getResourceAsStream("/dev/gimbal/shell/" + from)) {
                // Mit Umbruechen von Windows verstuende Linux die Skripte nicht
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                Path target = folder.resolve(to);
                if (Files.exists(target) && Files.readString(target).equals(text)) return;
                Files.createDirectories(target.getParent());
                Files.writeString(target, text);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Shell-Skript nicht geschrieben: " + to, e);
            }
        });
        return new ShellFolder(folder);
    }

    /** Welche Shell in der Distribution laeuft, weiss Gimbal vorher nicht; jede nimmt sich, was sie kennt. */
    Map<String, String> wsl(String shared) {
        String linux = ShellProfile.linuxPath(folder.toString());
        Map<String, String> env = new HashMap<>(zshAndFish(linux, "", ""));
        env.put("PROMPT_COMMAND", ShellScripts.WSL);
        // WSLENV sagt, welche Variablen nach Linux mitgehen; "/u" heisst: nur in diese Richtung
        env.put("WSLENV", (shared.isEmpty() ? "" : shared + ":") + "PROMPT_COMMAND/u:GIMBAL_SHELL/u:ZDOTDIR/u:XDG_DATA_DIRS/u:GIMBAL_PROMPT_PORT/u:GIMBAL_PROMPT_TOKEN/u");
        return env;
    }

    /** @param shell Name des Programms. @return leer, wenn Gimbal sie nicht kennt */
    Map<String, String> unix(String shell, Map<String, String> system) {
        if (!shell.endsWith("zsh") && !shell.endsWith("fish")) return Map.of();
        return zshAndFish(folder.toString(), system.getOrDefault("ZDOTDIR", ""), system.getOrDefault("XDG_DATA_DIRS", ""));
    }

    private static Map<String, String> zshAndFish(String folder, String ownZsh, String ownData) {
        return Map.of("GIMBAL_SHELL", folder, "GIMBAL_ZDOTDIR", ownZsh, "ZDOTDIR", folder + "/zsh",
                "XDG_DATA_DIRS", folder + "/share:" + (ownData.isEmpty() ? STANDARD_DATA : ownData));
    }
}
