package dev.gimbal.terminal;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Der Suchpfad fuer Programme. Unter Windows liest er nach, was seit dem Start dazugekommen ist, etwa durch
 * {@code npm install -g}. Sonst waere ein frisch installierter Sprachserver erst nach einem Neustart zu finden.
 */
public final class SearchPath {
    private static final Pattern VARIABLE = Pattern.compile("%([^%]+)%");
    private static final String SYSTEM_KEY = "SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment";

    private SearchPath() {}

    /** Alle Ordner, ohne Doppelte, in der Reihenfolge Start-PATH, System, Benutzer. */
    public static List<String> dirs() {
        Set<String> dirs = new LinkedHashSet<>();
        add(dirs, System.getenv().getOrDefault(pathKey(System.getenv()), ""));
        if (ShellRegistry.isWindows()) {
            add(dirs, registry(WinReg.HKEY_LOCAL_MACHINE, SYSTEM_KEY));
            add(dirs, registry(WinReg.HKEY_CURRENT_USER, "Environment"));
        }
        return new ArrayList<>(dirs);
    }

    public static String value() {
        return String.join(File.pathSeparator, dirs());
    }

    /** Setzt den aktuellen Suchpfad in eine Umgebung fuer einen neuen Prozess. */
    public static void update(Map<String, String> env) {
        env.put(pathKey(env), value());
    }

    /** Unter Windows heisst die Variable meist "Path"; ein zweiter Eintrag "PATH" wuerde sie verdecken. */
    static String pathKey(Map<String, String> env) {
        return env.keySet().stream().filter("PATH"::equalsIgnoreCase).findFirst().orElse("PATH");
    }

    private static void add(Set<String> dirs, String path) {
        for (String d : path.split(File.pathSeparator)) {
            String clean = d.replace("\"", "").strip();
            if (!clean.isEmpty()) dirs.add(clean);
        }
    }

    private static String registry(WinReg.HKEY root, String key) {
        try {
            if (!Advapi32Util.registryValueExists(root, key, "Path")) return "";
            return expand(Advapi32Util.registryGetStringValue(root, key, "Path"));
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** %USERPROFILE%\x wird zu C:\Users\...\x. Unbekannte Variablen bleiben stehen. */
    static String expand(String value) {
        Matcher m = VARIABLE.matcher(value);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = System.getenv(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? m.group() : v));
        }
        return m.appendTail(out).toString();
    }
}
