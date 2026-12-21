package dev.gimbal.core;

import dev.gimbal.core.AppCommand.Scope;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Alle Befehle samt Tastenkuerzeln. */
public final class CommandRegistry {
    private final Map<String, AppCommand> commands = new LinkedHashMap<>();
    private final SettingsStore settings;
    private final List<Consumer<AppCommand>> listeners = new ArrayList<>();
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

    public Optional<AppCommand> get(String id) {
        return Optional.ofNullable(commands.get(id));
    }

    public void run(String id) {
        AppCommand c = commands.get(id);
        if (c != null) run(c);
    }

    /** Fuehrt den Befehl aus und sagt es vorher den Zuhoerern. Alle Wege zu einem Befehl gehen hier durch. */
    public void run(AppCommand c) {
        listeners.forEach(l -> l.accept(c));
        c.action().run();
    }

    public void onRun(Consumer<AppCommand> listener) {
        listeners.add(listener);
    }

    /** Aktives Kuerzel: eigene Belegung, sonst Standard; leer = keins. */
    public String shortcutOf(AppCommand c) {
        return settings.get().keybindings.getOrDefault(c.id(), c.defaultShortcut());
    }

    /** Lesbares Kuerzel eines Befehls, leer, wenn er keins hat oder es ihn nicht gibt. */
    public String displayShortcut(String id) {
        return get(id).map(c -> display(shortcutOf(c))).orElse("");
    }

    /**
     * Befehl zur Taste. Steht der Fokus im Editor oder Terminal, gewinnen dessen Befehle,
     * damit z. B. Strg+Umschalt+F im Terminal dort sucht und sonst im Projekt.
     *
     * @param context wo der Fokus steht; null = weder Editor noch Terminal
     */
    public Optional<AppCommand> match(KeyEvent e, Scope context) {
        AppCommand global = null;
        for (Binding b : bindings) {
            if (!b.combo.match(e)) continue;
            if (b.command.scope() == context && context != Scope.GLOBAL) return Optional.of(b.command);
            if (b.command.scope() == Scope.GLOBAL && global == null) global = b.command;
        }
        return Optional.ofNullable(global);
    }

    /** Befehl im selben Bereich, der dieses Kuerzel schon hat. */
    public Optional<AppCommand> conflict(AppCommand c, KeyCombination combo) {
        return commands.values().stream()
                .filter(o -> o != c && o.scope() == c.scope())
                .filter(o -> Objects.equals(parse(shortcutOf(o)).orElse(null), combo))
                .findFirst();
    }

    /** Befehl in einem anderen Bereich mit demselben Kuerzel; dort hat einer von beiden Vorrang. */
    public Optional<AppCommand> shadowed(AppCommand c, KeyCombination combo) {
        return commands.values().stream()
                .filter(o -> o != c && o.scope() != c.scope() && (o.scope() == Scope.GLOBAL || c.scope() == Scope.GLOBAL))
                .filter(o -> Objects.equals(parse(shortcutOf(o)).orElse(null), combo))
                .findFirst();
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
        return parse(text).map(KeyCombination::getDisplayText).orElse("");
    }
}
