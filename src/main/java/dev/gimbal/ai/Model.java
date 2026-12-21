package dev.gimbal.ai;

import dev.gimbal.core.Bundle;

import java.nio.file.Path;
import java.util.Optional;

/** Die mitgelieferten Modelle. Woher sie kommen und unter welcher Lizenz, steht in scripts/servers/ai.json. */
enum Model {
    /** Hochskalieren, klein und schnell. */
    ENLARGE_FAST("enlarge-fast.onnx"),
    /** Hochskalieren, gross und gruendlich; ohne Grafikkarte zu langsam. */
    ENLARGE_FINE("enlarge-fine.onnx"),
    /** Fuellt eine Luecke mit dem, was dort sein koennte. */
    FILL("fill.onnx"),
    /** Trennt das Motiv vom Hintergrund. */
    SUBJECT("subject.onnx"),
    /** Findet Gesichter samt Augen, Nase und Mund. */
    FACES("faces.onnx");

    private final String file;

    Model(String file) {
        this.file = file;
    }

    Optional<Path> find() {
        return Bundle.resolve("ai", file);
    }
}
