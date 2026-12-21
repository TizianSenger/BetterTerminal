package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.debug.Values.Variable;
import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Ein Programm unter einem Debug-Adapter (debugpy, js-debug, Delve …). Gimbal startet das Programm selbst im Terminal
 * und verbindet sich dann; wie, steht in {@link DapLaunch}. Was den Zustand aendert, laeuft nacheinander auf einem
 * eigenen Thread; die Meldungen an den {@link Listener} kommen von dort.
 */
final class DapSession implements Backend {
    private static final Logger LOG = Logger.getLogger(DapSession.class.getName());
    static final String HOST = DebugSession.LOCAL;
    private static final int MAX_FRAMES = 200;
    private static final int MAX_CHILDREN = 200;

    private final DapLaunch launch;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("dap").factory());
    private final Process adapter;
    private Channel main;
    /** Wo das Programm wirklich laeuft. Bei js-debug eine zweite Verbindung, die der Adapter selbst anfordert. */
    private volatile Channel target;
    private Map<Path, Map<Integer, String>> points;
    private volatile boolean paused;
    /** Absturz in nativem Code unter Windows: lldb fuehrt die Anweisung beim Weiterlaufen nur erneut aus, also endet das Programm. */
    private volatile boolean fatal;
    static final String FATAL_HINT = " Continuing ends the program.";
    private volatile List<Integer> frameIds = List.of();
    private int thread;
    private boolean connected;
    private volatile boolean over;

    /** Eine Verbindung zum Adapter mit dem, was er ueber sich gesagt hat. */
    private final class Channel implements DapClient.Handler {
        private DapClient client;
        private JsonNode capabilities = com.fasterxml.jackson.databind.node.MissingNode.getInstance();
        private final Set<Path> sent = new HashSet<>();
        private boolean configured;

        @Override
        public void event(String event, JsonNode body) {
            run(() -> onEvent(this, event, body));
        }

        @Override
        public CompletableFuture<Object> request(String command, JsonNode arguments) {
            CompletableFuture<Object> answer = new CompletableFuture<>();
            if ("startDebugging".equals(command)) {
                run(() -> child(arguments, answer));
            } else {
                answer.completeExceptionally(new UnsupportedOperationException(command + " is not supported"));
            }
            return answer;
        }

        @Override
        public void closed() {
            run(() -> {
                if (this == main || this == target) end("");
            });
        }
    }

    private DapSession(DapLaunch launch, Listener listener, Map<Path, Map<Integer, String>> points, Process adapter) {
        this.launch = launch;
        this.listener = listener;
        this.points = points;
        this.adapter = adapter;
    }

    /**
     * Startet, falls noetig, den Adapter und verbindet sich. Blockiert, bis die Verbindung steht. Los geht es erst mit
     * {@link #begin()}, damit keine Meldung ankommt, bevor jemand die Sitzung kennt.
     *
     * @param alive false = nicht weiter warten, etwa weil das Programm im Terminal schon zu Ende ist
     */
    static DapSession connect(DapLaunch launch, Listener listener, Map<Path, Map<Integer, String>> points, BooleanSupplier alive) throws IOException {
        Process adapter = null;
        if (!launch.adapter().isEmpty()) {
            adapter = new ProcessBuilder(launch.adapter()).directory(launch.directory().toFile())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        }
        DapSession s = new DapSession(launch, listener, points, adapter);
        Process started = adapter;
        BooleanSupplier going = () -> alive.getAsBoolean() && (started == null || started.isAlive());
        s.main = s.new Channel();
        try {
            s.main.client = DapClient.connect(HOST, launch.connectPort(), launch.connectSeconds(), going, s.main);
        } catch (IOException e) {
            if (adapter != null) kill(adapter);
            throw e;
        }
        s.target = s.main;
        return s;
    }

    void begin() {
        run(() -> handshake(main, launch.attach()));
    }

    // ---------------------------------------------------------------- Verbinden

    private void handshake(Channel c, Map<String, Object> attach) {
        Map<String, Object> init = new LinkedHashMap<>();
        init.put("clientID", "gimbal");
        init.put("clientName", "Gimbal");
        init.put("adapterID", launch.adapterId());
        init.put("locale", "en");
        init.put("pathFormat", "path");
        init.put("linesStartAt1", true);
        init.put("columnsStartAt1", true);
        init.put("supportsVariableType", true);
        init.put("supportsStartDebuggingRequest", true);
        init.put("supportsRunInTerminalRequest", false);
        c.client.request("initialize", init).whenComplete((caps, error) -> run(() -> {
            if (error != null) {
                end("The debugger did not start: " + message(error));
                return;
            }
            c.capabilities = caps;
            // Manche Adapter antworten auf attach erst nach configurationDone; also nicht darauf warten
            c.client.request(String.valueOf(attach.getOrDefault("request", "attach")), attach).whenComplete((ok, refused) -> {
                if (refused != null) run(() -> end("The debugger could not attach: " + message(refused)));
            });
        }));
    }

    /** js-debug startet fuer das eigentliche Programm eine zweite Sitzung ueber denselben Port. */
    private void child(JsonNode arguments, CompletableFuture<Object> answer) {
        try {
            Channel c = new Channel();
            c.client = DapClient.connect(HOST, launch.connectPort(), 10, () -> !over, c);
            target = c;
            answer.complete(Map.of());
            @SuppressWarnings("unchecked")
            Map<String, Object> config = new LinkedHashMap<>(dev.gimbal.core.Json.MAPPER.convertValue(arguments.path("configuration"), Map.class));
            config.put("request", arguments.path("request").asText("attach"));
            handshake(c, config);
        } catch (IOException e) {
            answer.completeExceptionally(e);
            end("The debugger could not reach the program: " + e.getMessage());
        }
    }

    /** Nach "initialized": Haltepunkte setzen, dann darf das Programm loslaufen. */
    private void configure(Channel c) {
        // js-debug meldet sich nach attach ein zweites Mal; noch einmal gesetzt, gingen die Haltepunkte verloren
        if (c.configured) return;
        c.configured = true;
        List<CompletableFuture<JsonNode>> all = sendBreakpoints(c);
        List<String> filters = new ArrayList<>();
        for (JsonNode f : c.capabilities.path("exceptionBreakpointFilters")) {
            if ("uncaught".equals(f.path("filter").asText())) filters.add("uncaught");
        }
        if (c.capabilities.has("exceptionBreakpointFilters")) all.add(c.client.request("setExceptionBreakpoints", Map.of("filters", filters)));
        if (!launch.stopAt().isEmpty() && c.capabilities.path("supportsFunctionBreakpoints").asBoolean()) {
            all.add(c.client.request("setFunctionBreakpoints", Map.of("breakpoints", launch.stopAt().stream().map(n -> Map.of("name", n)).toList())));
        }
        CompletableFuture.allOf(all.stream().map(f -> f.exceptionally(e -> null)).toArray(CompletableFuture[]::new)).thenRun(() -> {
            CompletableFuture<JsonNode> done = c.capabilities.path("supportsConfigurationDoneRequest").asBoolean()
                    ? c.client.request("configurationDone", Map.of()) : CompletableFuture.completedFuture(null);
            done.whenComplete((ok, error) -> run(() -> {
                if (error != null) LOG.log(Level.FINE, "configurationDone", error);
                if (connected || over) return;
                connected = true;
                listener.connected();
            }));
        });
    }

    // ---------------------------------------------------------------- Ereignisse

    private void onEvent(Channel c, String event, JsonNode body) {
        switch (event) {
            case "initialized" -> configure(c);
            case "stopped" -> {
                if (c != target) return;
                thread = body.path("threadId").asInt(thread);
                paused = true;
                fatal = "exception".equals(body.path("reason").asText()) && "lldb-dap".equals(launch.adapterId()) && ShellRegistry.isWindows();
                if ("exception".equals(body.path("reason").asText()) && c.capabilities.path("supportsExceptionInfoRequest").asBoolean()) {
                    c.client.request("exceptionInfo", Map.of("threadId", thread)).whenComplete((info, error) -> run(() -> {
                        if (paused) stopped(info == null ? reason(body) : exception(info, reason(body)));
                    }));
                } else {
                    stopped(reason(body));
                }
            }
            case "continued" -> {
                if (c != target || !paused) return;
                paused = false;
                frameIds = List.of();
                listener.resumed();
            }
            case "terminated" -> {
                if (c == main || c == target) end("");
            }
            default -> {
                // output, thread, module, process …: braucht Gimbal nicht, die Ausgabe steht im Terminal
            }
        }
    }

    private static String reason(JsonNode body) {
        String reason = body.path("reason").asText("");
        String text = body.path("text").asText("");
        String description = body.path("description").asText("");
        return switch (reason) {
            case "breakpoint", "function breakpoint", "data breakpoint", "instruction breakpoint" -> "Breakpoint";
            case "step", "goto" -> Stop.STEP;
            case "pause" -> "Paused";
            case "entry" -> "Entry";
            case "exception" -> {
                if (!text.isEmpty() && !description.isEmpty() && !description.contains(text)) yield text + ": " + description;
                yield !description.isEmpty() ? description : !text.isEmpty() ? text : "Exception";
            }
            default -> reason.isEmpty() ? "Paused" : Character.toUpperCase(reason.charAt(0)) + reason.substring(1);
        };
    }

    /** "ValueError: absichtlich"; js-debug schickt in der Beschreibung den ganzen Stack mit. */
    private static String exception(JsonNode info, String fallback) {
        String id = info.path("exceptionId").asText("");
        String text = info.path("description").asText("").lines().findFirst().orElse("").strip();
        if (text.isEmpty()) return id.isEmpty() ? fallback : id;
        return id.isEmpty() || text.startsWith(id) ? text : id + ": " + text;
    }

    private void stopped(String raw) {
        String reason = fatal ? raw + FATAL_HINT : raw;
        Channel c = target;
        int id = thread;
        CompletableFuture<JsonNode> threads = c.client.request("threads", null).exceptionally(e -> null);
        c.client.request("stackTrace", Map.of("threadId", id, "startFrame", 0, "levels", MAX_FRAMES)).whenComplete((trace, error) -> threads.thenAccept(names -> run(() -> {
            if (!paused || id != thread) return; // inzwischen weiter
            List<Frame> frames = new ArrayList<>();
            List<Integer> ids = new ArrayList<>();
            if (trace != null) {
                for (JsonNode f : trace.path("stackFrames")) {
                    JsonNode source = f.path("source");
                    String path = source.path("path").asText("");
                    // Ohne Pfad (etwa Code von Node selbst) laesst sich die Stelle nicht im Editor zeigen
                    if (source.path("sourceReference").asInt() > 0 && !path.contains("/") && !path.contains("\\")) path = "";
                    frames.add(new Frame(frames.size(), f.path("name").asText("?"), path.replace('\\', '/'), f.path("line").asInt()));
                    ids.add(f.path("id").asInt());
                }
            }
            frameIds = List.copyOf(ids);
            String thread = threadName(names, id);
            if (frames.isEmpty() || !stopsAt(launch.stopAt(), frames.get(0).name())) {
                listener.stopped(new Stop(thread, reason, frames));
                return;
            }
            // Go: Halt in runtime.fatalpanic; der Wert des panic steht als "e" eine Ebene tiefer in runtime.gopanic
            CompletableFuture<JsonNode> value = ids.size() < 2 ? CompletableFuture.completedFuture(null)
                    : c.client.request("evaluate", Map.of("expression", "e", "frameId", ids.get(1), "context", "hover")).exceptionally(e -> null);
            value.thenAccept(v -> run(() -> {
                if (paused && id == this.thread) listener.stopped(new Stop(thread, panic(v), frames));
            }));
        })));
    }

    /** lldb nennt Funktionen mit Pfad, etwa "std::panicking::rust_panic" fuer "rust_panic". */
    static boolean stopsAt(List<String> names, String frame) {
        for (String n : names) if (frame.equals(n) || frame.endsWith("::" + n)) return true;
        return false;
    }

    /** "panic: absichtlich" aus einem Wert wie {@code error(*errors.errorString) *{s: "absichtlich"}}. */
    static String panic(JsonNode value) {
        String text = value == null ? "" : value.path("result").asText("");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
        return m.find() ? "panic: " + m.group(1) : "panic";
    }

    private static String threadName(JsonNode threads, int id) {
        if (threads != null) {
            for (JsonNode t : threads.path("threads")) if (t.path("id").asInt() == id) return t.path("name").asText(String.valueOf(id));
        }
        return String.valueOf(id);
    }

    // ---------------------------------------------------------------- Haltepunkte

    @Override
    public void updateBreakpoints(Map<Path, Map<Integer, String>> now) {
        run(() -> {
            points = now;
            for (Channel c : channels()) if (c.configured) sendBreakpoints(c);
        });
    }

    /** Schickt die Haltepunkte jeder Datei dieser Sprache; Dateien ohne mehr bekommen eine leere Liste. */
    private List<CompletableFuture<JsonNode>> sendBreakpoints(Channel c) {
        List<CompletableFuture<JsonNode>> all = new ArrayList<>();
        Set<Path> now = new HashSet<>();
        points.forEach((file, lines) -> {
            if (launch.handles(file) && !lines.isEmpty()) now.add(file);
        });
        Set<Path> files = new HashSet<>(now);
        files.addAll(c.sent);
        for (Path file : files) {
            Map<Integer, String> own = now.contains(file) ? points.get(file) : Map.of();
            List<Integer> lines = own.keySet().stream().sorted().toList();
            Map<String, Object> args = Map.of("source", Map.of("path", file.toString(), "name", file.getFileName().toString()),
                    "breakpoints", lines.stream().map(l -> own.get(l).isEmpty() ? Map.of("line", l) : Map.of("line", l, "condition", own.get(l))).toList(),
                    "lines", lines, "sourceModified", false);
            all.add(c.client.request("setBreakpoints", args));
        }
        c.sent.clear();
        c.sent.addAll(now);
        return all;
    }

    // ---------------------------------------------------------------- Steuern

    @Override
    public void resume() {
        run(() -> go("continue"));
    }

    @Override
    public void step(Step step) {
        run(() -> go(switch (step) {
            case OVER -> "next";
            case INTO -> "stepIn";
            case OUT -> "stepOut";
        }));
    }

    private void go(String command) {
        if (!paused) return;
        if (fatal) {
            stop();
            return;
        }
        paused = false;
        frameIds = List.of();
        listener.resumed();
        target.client.request(command, Map.of("threadId", thread)).whenComplete((ok, error) -> {
            if (error != null) LOG.log(Level.FINE, command, error);
        });
    }

    @Override
    public void pause() {
        run(() -> {
            if (paused) return;
            Channel c = target;
            c.client.request("threads", null).thenAccept(t -> {
                int id = t.path("threads").path(0).path("id").asInt(thread);
                c.client.request("pause", Map.of("threadId", id));
            });
        });
    }

    @Override
    public void stop() {
        over = true;
        run(() -> {
            // Erst das Programm, dann den Adapter; manche schliessen die Verbindung dabei selbst
            List<CompletableFuture<JsonNode>> bye = new ArrayList<>();
            for (Channel c : channels()) {
                if (!c.client.isClosed()) bye.add(c.client.request("disconnect", Map.of("terminateDebuggee", true)).exceptionally(e -> null));
            }
            try {
                CompletableFuture.allOf(bye.toArray(CompletableFuture[]::new)).get(3, TimeUnit.SECONDS);
            } catch (Exception e) {
                LOG.log(Level.FINE, "Adapter antwortet nicht auf disconnect", e);
            }
            end("");
        });
    }

    private void end(String reason) {
        if (worker.isShutdown()) return;
        over = true;
        paused = false;
        worker.shutdown();
        if (target != null) target.client.close();
        if (main != null) main.client.close();
        if (adapter != null) kill(adapter);
        listener.ended(reason);
    }

    private static void kill(Process p) {
        p.descendants().forEach(ProcessHandle::destroy);
        p.destroy();
    }

    // ---------------------------------------------------------------- Werte

    @Override
    public CompletableFuture<List<Variable>> variables(int frame) {
        List<Integer> ids = frameIds;
        if (!paused || frame >= ids.size()) return CompletableFuture.completedFuture(List.of());
        DapClient c = target.client;
        return c.request("scopes", Map.of("frameId", ids.get(frame))).thenCompose(body -> {
            JsonNode scopes = body.path("scopes");
            if (scopes.isEmpty()) return CompletableFuture.completedFuture(List.<Variable>of());
            // Der erste Bereich (die lokalen Variablen) steht offen da, die uebrigen zum Aufklappen darunter
            List<Variable> rest = new ArrayList<>();
            for (int i = 1; i < scopes.size(); i++) {
                JsonNode s = scopes.get(i);
                int ref = s.path("variablesReference").asInt();
                if (ref > 0) rest.add(new Variable(s.path("name").asText(), "", "", ref));
            }
            return children(c, scopes.get(0).path("variablesReference").asInt()).thenApply(first -> {
                List<Variable> all = new ArrayList<>(first);
                all.addAll(rest);
                return all;
            });
        }).exceptionally(e -> List.of());
    }

    @Override
    public CompletableFuture<List<Variable>> expand(Variable v) {
        if (!paused || !(v.handle() instanceof Integer ref)) return CompletableFuture.completedFuture(List.of());
        return children(target.client, ref).exceptionally(e -> List.of());
    }

    private static CompletableFuture<List<Variable>> children(DapClient c, int ref) {
        if (ref <= 0) return CompletableFuture.completedFuture(List.of());
        return c.request("variables", Map.of("variablesReference", ref)).thenApply(body -> {
            List<Variable> list = new ArrayList<>();
            JsonNode all = body.path("variables");
            for (JsonNode v : all) {
                if (list.size() >= MAX_CHILDREN) {
                    list.add(new Variable("…", "", all.size() - MAX_CHILDREN + " more", null));
                    break;
                }
                list.add(variable(v.path("name").asText(), v.path("type").asText(""), v.path("value").asText(""), v.path("variablesReference").asInt()));
            }
            return list;
        });
    }

    private static Variable variable(String name, String type, String value, int ref) {
        return new Variable(name, type, value, ref > 0 ? ref : null);
    }

    @Override
    // "watch" statt "hover": lldb-dap rechnet bei "hover" nicht, sondern loest nur Namen auf
    public CompletableFuture<Optional<Variable>> evaluate(int frame, String expression) {
        List<Integer> ids = frameIds;
        if (!paused || frame >= ids.size()) return CompletableFuture.completedFuture(Optional.empty());
        return target.client.request("evaluate", Map.of("expression", expression, "frameId", ids.get(frame), "context", "watch"))
                .thenApply(b -> Optional.of(variable(expression, b.path("type").asText(""), b.path("result").asText(""), b.path("variablesReference").asInt())))
                .exceptionally(e -> Optional.empty());
    }

    // ---------------------------------------------------------------- Hilfen

    private static String message(Throwable t) {
        Throwable c = t instanceof java.util.concurrent.CompletionException && t.getCause() != null ? t.getCause() : t;
        return c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage();
    }

    private void run(Runnable step) {
        try {
            worker.execute(() -> {
                try {
                    step.run();
                } catch (RuntimeException e) {
                    LOG.log(Level.WARNING, "Debugger", e);
                }
            });
        } catch (RejectedExecutionException e) {
            // Sitzung ist zu Ende
        }
    }

    /** Erst die Verbindung zum Programm, dann die zum Adapter, falls es zwei sind. */
    private List<Channel> channels() {
        return target == main ? List.of(main) : List.of(target, main);
    }
}
