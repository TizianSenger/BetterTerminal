package dev.nox.core;

import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Alle Befehle samt Tastenkuerzeln. */
public final class CommandRegistry {
    private final Map<String, AppCommand> commands = new LinkedHashMap<>();
    private final SettingsStore settings;
    private List<Binding> bindings = List.of();

    private record Binding(KeyCombination combo, AppCommand command) {}

    public CommandRegistry(SettingsStore settings) {
        this.settings = settings;
        settings.onChange(s -> rebuild());
    }

    public void register(AppCommand command) {
        commands.put(command.id(), command);
        rebuild();
    }

    public Collection<AppCommand> all() {
        return commands.values();
    }

    public void run(String id) {
        AppCommand c = commands.get(id);
        if (c != null) c.action().run();
    }

    /** Aktives Kuerzel: eigene Belegung, sonst Standard; leer = keins. */
    public String shortcutOf(AppCommand c) {
        return settings.get().keybindings.getOrDefault(c.id(), c.defaultShortcut());
    }

    public Optional<AppCommand> match(KeyEvent e) {
        for (Binding b : bindings) {
            if (b.combo.match(e)) return Optional.of(b.command);
        }
        return Optional.empty();
    }

    private void rebuild() {
        List<Binding> list = new ArrayList<>();
        for (AppCommand c : commands.values()) {
            parse(shortcutOf(c)).ifPresent(combo -> list.add(new Binding(combo, c)));
        }
        bindings = list;
    }

    public static Optional<KeyCombination> parse(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        try {
            return Optional.of(KeyCombination.valueOf(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Lesbare Form fuer die Oberflaeche. */
    public static String display(String text) {
        return parse(text).map(KeyCombination::getDisplayText).orElse("")
                .replace("Ctrl", "Strg").replace("Shift", "Umschalt");
    }
}
