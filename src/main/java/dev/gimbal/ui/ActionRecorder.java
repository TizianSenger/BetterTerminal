package dev.gimbal.ui;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Activity;
import dev.gimbal.core.Json;
import dev.gimbal.core.Settings;
import dev.gimbal.debug.Debugger;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents;
import dev.gimbal.terminal.TerminalTab;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Hoert der App zu und schreibt die Bedienschritte ins {@link dev.gimbal.core.ActionLog}. Befehle aus dem Terminal
 * stehen bewusst nur als "terminal command" darin, denn in der Zeile koennte ein Passwort stehen.
 */
final class ActionRecorder implements WorkEvents.Listener {
    private final AppContext app;
    private final Set<GimbalTab> seen = Collections.newSetFromMap(new WeakHashMap<>());
    /** Nur zum Festhalten: Sonst raeumt die GC die Ansicht samt Zuhoerer weg. */
    private final ObservableList<Activity.Entry> activity;
    private JsonNode settings;

    ActionRecorder(AppContext app, ObservableValue<GimbalTab> tab, ObservableValue<Path> project) {
        this.app = app;
        app.commands.onRun(c -> log("command: " + c.title()));
        tab.addListener((o, before, now) -> {
            if (now != null) log((seen.add(now) ? "opened " : "switched to ") + describe(now));
        });
        project.addListener((o, before, now) -> log("project " + (Spaces.HOME.equals(now) ? "Home" : now)));
        app.debug.stateProperty().addListener((o, before, now) -> debug(before, now));
        app.debug.locationProperty().addListener((o, before, now) -> {
            if (now != null) log("debugger at " + now.file() + ", line " + now.line());
        });
        app.work.add(this);
        activity = app.activity.recent();
        activity.addListener((ListChangeListener<Activity.Entry>) c -> {
            while (c.next()) {
                for (Activity.Entry e : c.getAddedSubList()) {
                    if (c.wasReplaced() && e.running()) continue; // nur ein Zwischenstand in Prozent
                    log("Gimbal: " + e.text() + (e.failed() ? " (failed)" : ""));
                }
            }
        });
        settings = tree(app.prefs());
        app.settings.onChange(s -> {
            JsonNode now = tree(s);
            Set<String> changed = changed(settings, now);
            settings = now;
            if (!changed.isEmpty()) log("settings changed: " + String.join(", ", changed));
        });
    }

    void closed(GimbalTab tab) {
        log("closed " + describe(tab));
    }

    private void log(String step) {
        app.actions.log(step);
    }

    private static String describe(GimbalTab tab) {
        if (tab instanceof FileTab f) return "file " + f.file();
        if (tab instanceof TerminalTab t) return "terminal " + t.profile().name() + t.directory().map(d -> " in " + d).orElse("");
        return "tab " + tab.titleProperty().get();
    }

    private void debug(Debugger.State before, Debugger.State now) {
        switch (now) {
            case STARTING -> log("debugger starting");
            case RUNNING -> log(before == Debugger.State.PAUSED ? "program continues" : "debugger connected, program runs");
            case PAUSED -> log("program paused");
            case IDLE -> log("debugger ended");
        }
    }

    private static String name(WorkEvents.Task task) {
        return task == WorkEvents.Task.OTHER ? "terminal command" : task.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public void started(WorkEvents.Task task) {
        log(name(task) + " started");
    }

    @Override
    public void finished(WorkEvents.Finished f) {
        log(name(f.task()) + (!f.known() ? " finished" : f.success() ? " succeeded" : " failed") + " after " + Math.round(f.millis() / 1000.0) + " s");
    }

    @Override
    public void committed() {
        log("committed");
    }

    @Override
    public void pushed() {
        log("pushed");
    }

    @Override
    public void conflict(boolean open) {
        log(open ? "merge conflict" : "merge conflicts resolved");
    }

    // ---------------------------------------------------------------- Einstellungen

    private static JsonNode tree(Settings s) {
        return Json.MAPPER.valueToTree(s);
    }

    /** Namen der geaenderten Einstellungen, etwa "editor.fontSize". Ohne Werte: Sie koennen Pfade oder Notizen sein. */
    static Set<String> changed(JsonNode before, JsonNode now) {
        Set<String> out = new LinkedHashSet<>();
        for (String group : names(before, now)) {
            JsonNode a = before.path(group);
            JsonNode b = now.path(group);
            if (a.equals(b)) continue;
            if (!a.isObject() || !b.isObject()) {
                out.add(group);
                continue;
            }
            for (String key : names(a, b)) if (!a.path(key).equals(b.path(key))) out.add(group + "." + key);
        }
        return out;
    }

    private static List<String> names(JsonNode a, JsonNode b) {
        Set<String> all = new LinkedHashSet<>();
        for (JsonNode n : List.of(a, b)) for (Iterator<String> i = n.fieldNames(); i.hasNext(); ) all.add(i.next());
        return new ArrayList<>(all);
    }
}
