package dev.gimbal.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Ein Projekt aus mehreren Ordnern, etwa ein Repository fuer das Frontend und eines fuer das Backend. Steht in einer
 * kleinen Datei {@code name.gimbal.json}, die man mit ins Repository legen oder weitergeben kann:
 *
 * <pre>{ "name": "Shop", "folders": ["frontend", "backend"] }</pre>
 *
 * Ordner stehen relativ zur Datei, damit sie auf jedem Rechner passt; absolute Pfade gehen auch.
 *
 * @param file    die Datei; sie ist zugleich der Schluessel des Space
 * @param folders vollstaendige Pfade, in der Reihenfolge der Datei
 */
public record ProjectGroup(String name, Path file, List<Path> folders) {
    public static final String ENDING = ".gimbal.json";

    public ProjectGroup {
        folders = List.copyOf(folders);
    }

    public static boolean isGroupFile(Path p) {
        return p != null && Texts.name(p).toLowerCase(Locale.ROOT).endsWith(ENDING);
    }

    public static ProjectGroup load(Path file) throws IOException {
        JsonNode json = Json.MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
        Path base = PathUtil.folderOf(file.toAbsolutePath());
        List<Path> folders = new ArrayList<>();
        for (JsonNode f : json.path("folders")) {
            String text = f.isTextual() ? f.asText() : f.path("path").asText("");
            if (text.isBlank()) continue;
            try {
                Path p = base.resolve(text).normalize();
                if (!folders.contains(p)) folders.add(p);
            } catch (InvalidPathException e) {
                throw new IOException("Invalid folder in " + Texts.name(file) + ": " + text, e);
            }
        }
        if (folders.isEmpty()) throw new IOException(Texts.name(file) + " lists no folders.");
        String name = json.path("name").asText("");
        return new ProjectGroup(name.isBlank() ? defaultName(file) : name.strip(), file.toAbsolutePath().normalize(), folders);
    }

    /** "shop.gimbal.json" heisst "shop". */
    static String defaultName(Path file) {
        String n = Texts.name(file);
        return n.substring(0, n.length() - ENDING.length());
    }

    /** Schreibt die Datei; Ordner relativ zu ihr, wo das geht. */
    public void save() throws IOException {
        ObjectNode json = Json.MAPPER.createObjectNode();
        json.put("name", name);
        ArrayNode list = json.putArray("folders");
        Path base = PathUtil.folderOf(file);
        for (Path f : folders) list.add(relative(base, f));
        PathUtil.createParents(file);
        Files.writeString(file, Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(json) + "\n", StandardCharsets.UTF_8);
    }

    private static String relative(Path base, Path folder) {
        try {
            if (base.getRoot() != null && base.getRoot().equals(folder.getRoot())) return base.relativize(folder).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            // anderes Laufwerk
        }
        return folder.toString();
    }

    public ProjectGroup with(Path folder) {
        List<Path> more = new ArrayList<>(folders);
        Path f = folder.toAbsolutePath().normalize();
        if (!more.contains(f)) more.add(f);
        return new ProjectGroup(name, file, more);
    }

    /** Der Ordner der Gruppe, in dem dieser Pfad liegt. */
    public Optional<Path> folderOf(Path p) {
        if (p == null) return Optional.empty();
        Path n = p.toAbsolutePath().normalize();
        // Der laengste passende Ordner gewinnt, falls einer im anderen liegt
        return folders.stream().filter(f -> PathUtil.startsWith(n, f)).max((a, b) -> a.getNameCount() - b.getNameCount());
    }

    public boolean contains(Path p) {
        return folderOf(p).isPresent();
    }

    /** Gemeinsamer Elternordner aller Ordner, fuer kurze Pfade in Listen; null bei verschiedenen Laufwerken. */
    public Path commonParent() {
        Path common = folders.get(0).getParent();
        for (Path f : folders) {
            while (common != null && !PathUtil.startsWith(f, common)) common = common.getParent();
        }
        return common;
    }
}
