package dev.gimbal.editor;

import java.util.Locale;
import com.fasterxml.jackson.core.type.TypeReference;
import dev.gimbal.core.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Alle Sprachen des Editors. Spaeter registrierte haben Vorrang. */
public final class LanguageRegistry {
    private static final Logger LOG = Logger.getLogger(LanguageRegistry.class.getName());
    private final List<Language> languages = new ArrayList<>();

    public LanguageRegistry(Path userLanguages) {
        languages.add(Language.PLAIN);
        try (InputStream in = LanguageRegistry.class.getResourceAsStream("/dev/gimbal/languages/languages.json")) {
            languages.addAll(Json.MAPPER.readValue(in, new TypeReference<List<Language>>() {}));
        } catch (IOException e) {
            throw new IllegalStateException("languages.json is missing or broken", e);
        }
        if (userLanguages == null || !Files.isDirectory(userLanguages)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(userLanguages, "*.json")) {
            for (Path f : files) {
                try {
                    register(Json.MAPPER.readValue(f.toFile(), Language.class));
                } catch (IOException | IllegalArgumentException e) {
                    LOG.log(Level.WARNING, "Sprache uebersprungen: " + f, e);
                }
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Sprachen-Ordner nicht lesbar", e);
        }
    }

    /** Wirft {@link IllegalArgumentException}, wenn ein Muster ungueltig ist. */
    public void register(Language l) {
        if (l == null || l.id() == null || l.name() == null) throw new IllegalArgumentException("id and name are required");
        l.compile();
        languages.add(l);
    }

    public Language of(Path file) {
        for (int i = languages.size() - 1; i >= 0; i--) {
            if (languages.get(i).matches(file)) return languages.get(i);
        }
        return Language.PLAIN;
    }

    /** Sprache zu einem Namen, wie er an Markdown-Codebloecken steht: "java", "js", "sh" ... */
    public Language byName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (int i = languages.size() - 1; i >= 0 && !n.isEmpty(); i--) {
            if (languages.get(i).id().equals(n) || languages.get(i).extensions().contains(n)) return languages.get(i);
        }
        return Language.PLAIN;
    }

    public List<Language> all() {
        return List.copyOf(languages);
    }
}
