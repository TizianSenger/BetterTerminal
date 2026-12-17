package dev.gimbal.core;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class Json {
    public static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL, true)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private Json() {}

    /** Erst daneben schreiben: Ein Absturz mittendrin darf die alte Datei nicht zerstoeren. */
    public static void write(Path file, Object value) throws IOException {
        PathUtil.createParents(file);
        Path next = Files.createTempFile(PathUtil.folderOf(file), Texts.name(file), ".tmp");
        try {
            MAPPER.writeValue(next.toFile(), value);
            Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(next);
        }
    }
}
