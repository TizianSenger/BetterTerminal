package dev.gimbal.debug;

import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.IncompatibleThreadStateException;
import com.sun.jdi.InvalidStackFrameException;
import com.sun.jdi.Location;
import com.sun.jdi.ObjectCollectedException;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.IllegalConnectorArgumentsException;
import com.sun.jdi.event.BreakpointEvent;
import com.sun.jdi.event.ClassPrepareEvent;
import com.sun.jdi.event.Event;
import com.sun.jdi.event.EventSet;
import com.sun.jdi.event.ExceptionEvent;
import com.sun.jdi.event.LocatableEvent;
import com.sun.jdi.event.StepEvent;
import com.sun.jdi.event.VMDisconnectEvent;
import com.sun.jdi.request.BreakpointRequest;
import com.sun.jdi.request.ClassPrepareRequest;
import com.sun.jdi.request.EventRequest;
import com.sun.jdi.request.EventRequestManager;
import com.sun.jdi.request.ExceptionRequest;
import com.sun.jdi.request.StepRequest;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Eine Verbindung zu einem laufenden Java-Programm, ueber die Debug-Schnittstelle des JDK (JDI). Alles, was mit dem
 * Programm spricht, laeuft nacheinander auf einem eigenen Thread; die Meldungen an den {@link Listener} kommen von dort.
 */
final class DebugSession {
    private static final Logger LOG = Logger.getLogger(DebugSession.class.getName());
    private static final int MAX_FRAMES = 200;
    private static final int START_MILLIS = 60_000;
    private static final String STEP = "Step";
    static final String LOCAL = InetAddress.getLoopbackAddress().getHostAddress();
    /** Exit-Code wie bei Strg+C: abgebrochen, nicht fehlgeschlagen. */
    private static final int STOPPED = 130;
    /** In Bibliotheken hineinzugehen, hilft fast nie. */
    private static final String[] NOT_INTO = {"java.*", "javax.*", "jdk.*", "sun.*", "com.sun.*", "org.junit.*"};

    /** @param source Pfad der Quelldatei ab dem Paket, z. B. "demo/App.java"; leer = unbekannt @param line ab 1 */
    record Frame(int index, String name, String source, int line) {}

    /** @param reason Ueberschrift, z. B. "Breakpoint" oder die Ausnahme */
    record Stop(String thread, String reason, List<Frame> frames) {
        boolean step() {
            return STEP.equals(reason);
        }
    }

    /** Haltepunkte einer Datei. @param source wie bei {@link Frame} @param lines ab 1 */
    record Lines(String source, Set<Integer> lines) {}

    interface Listener {
        void connected();

        void stopped(Stop stop);

        void resumed();

        /** @param reason leer = normal beendet */
        void ended(String reason);
    }

    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("debugger").factory());
    private final boolean launched;
    private ServerSocket waiting;
    private VirtualMachine vm;
    private VirtualMachine attached;
    private List<Lines> breakpoints = List.of();
    private final Set<String> prepared = new HashSet<>();
    private ThreadReference current;
    private boolean paused;
    private volatile boolean over;

    /** @param launched true = das Programm gehoert zu dieser Sitzung und endet mit ihr */
    private DebugSession(Listener listener, boolean launched) {
        this.listener = listener;
        this.launched = launched;
    }

    // ---------------------------------------------------------------- Verbinden

    /** Wartet auf ein Programm, das sich gleich selbst meldet. Die Adresse steht in {@link #agent()}. */
    static DebugSession listen(Listener listener, List<Lines> breakpoints) throws IOException {
        DebugSession s = new DebugSession(listener, true);
        s.breakpoints = breakpoints;
        s.waiting = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        s.waiting.setSoTimeout(START_MILLIS);
        Thread.ofPlatform().daemon().name("debug-accept").start(s::accept);
        return s;
    }

    /** Option fuer {@code java}, mit der sich das Programm hier meldet und vor der ersten Zeile wartet. */
    String agent() {
        return "-agentlib:jdwp=transport=dt_socket,server=n,suspend=y,address=" + LOCAL + ":" + waiting.getLocalPort();
    }

    @SuppressWarnings("PMD.CloseResource") // der Socket gehoert danach der Verbindung
    private void accept() {
        try {
            Socket program = waiting.accept();
            VirtualMachine connected = Bootstrap.virtualMachineManager().createVirtualMachine(JdwpConnection.open(program, START_MILLIS));
            run(() -> begin(connected));
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.FINE, "Programm hat sich nicht gemeldet", e);
            end(over ? "" : "The program did not start.");
        } finally {
            stopListening();
        }
    }

    private void stopListening() {
        try {
            if (waiting != null) waiting.close();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Lauscht nicht mehr", e);
        }
    }

    /**
     * Verbindet sich mit einem Programm, das mit {@code -agentlib:jdwp=…,server=y,address=port} laeuft. Blockiert.
     * Los geht es erst mit {@link #begin()}, damit keine Meldung ankommt, bevor jemand die Sitzung kennt.
     */
    static DebugSession attach(Listener listener, List<Lines> breakpoints, String host, int port) throws IOException {
        DebugSession s = new DebugSession(listener, false);
        s.breakpoints = breakpoints;
        AttachingConnector attach = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(c -> "com.sun.jdi.SocketAttach".equals(c.name())).findFirst().orElseThrow(() -> new IOException("This Java can't debug"));
        Map<String, Connector.Argument> a = attach.defaultArguments();
        a.get("hostname").setValue(host);
        a.get("port").setValue(String.valueOf(port));
        a.get("timeout").setValue("5000");
        try {
            s.attached = attach.attach(a);
        } catch (IllegalConnectorArgumentsException e) {
            throw new IOException(e);
        }
        return s;
    }

    void begin() {
        run(() -> begin(attached));
    }

    private void begin(VirtualMachine connected) {
        vm = connected;
        if (over) {
            finish();
            return;
        }
        ExceptionRequest uncaught = vm.eventRequestManager().createExceptionRequest(null, false, true);
        uncaught.setSuspendPolicy(EventRequest.SUSPEND_ALL);
        uncaught.enable();
        install();
        listener.connected();
        Thread.ofPlatform().daemon().name("debug-events").start(this::listen);
        if (!launched) return;
        vm.resume(); // wartet seit dem Start vor der ersten Zeile
    }

    private void listen() {
        try {
            while (!over) {
                EventSet events = vm.eventQueue().remove();
                boolean gone = events.stream().anyMatch(VMDisconnectEvent.class::isInstance);
                run(() -> handle(events));
                if (gone) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (VMDisconnectedException e) {
            end("");
        }
    }

    // ---------------------------------------------------------------- Ereignisse

    private void handle(EventSet events) {
        Event stop = null;
        String reason = "";
        for (Event e : events) {
            if (e instanceof VMDisconnectEvent) {
                end("");
                return;
            }
            if (e instanceof ClassPrepareEvent c) {
                install(c.referenceType());
            } else if (e instanceof ExceptionEvent x) {
                stop = e;
                reason = describe(x);
            } else if (e instanceof BreakpointEvent) {
                stop = e;
                reason = "Breakpoint";
            } else if (e instanceof StepEvent && stop == null) {
                stop = e;
                reason = STEP;
            }
        }
        if (stop == null) {
            events.resume();
            return;
        }
        clearSteps();
        current = ((LocatableEvent) stop).thread();
        paused = true;
        listener.stopped(new Stop(current.name(), reason, frames()));
    }

    private static String describe(ExceptionEvent e) {
        String type = e.exception().referenceType().name();
        String name = type.substring(type.lastIndexOf('.') + 1);
        var field = e.exception().referenceType().fieldByName("detailMessage");
        String message = field == null ? "" : Values.text(e.exception().getValue(field));
        return message.isEmpty() || "null".equals(message) ? name : name + ": " + message;
    }

    private void clearSteps() {
        EventRequestManager m = vm.eventRequestManager();
        m.deleteEventRequests(List.copyOf(m.stepRequests()));
    }

    private List<Frame> frames() {
        List<Frame> list = new ArrayList<>();
        try {
            int count = Math.min(MAX_FRAMES, current.frameCount());
            for (int i = 0; i < count; i++) {
                Location l = current.frame(i).location();
                String type = l.declaringType().name();
                list.add(new Frame(i, type.substring(type.lastIndexOf('.') + 1) + "." + l.method().name(), sourceOf(l), l.lineNumber()));
            }
        } catch (IncompatibleThreadStateException | InvalidStackFrameException e) {
            LOG.log(Level.FINE, "Aufrufliste unvollstaendig", e);
        }
        return list;
    }

    private static String sourceOf(Location l) {
        try {
            return l.sourcePath().replace('\\', '/');
        } catch (AbsentInformationException e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- Haltepunkte

    void setBreakpoints(List<Lines> now) {
        run(() -> {
            breakpoints = now;
            if (vm != null) install();
        });
    }

    /** Setzt alle neu: fuer geladene Klassen sofort, fuer die uebrigen, sobald das Programm sie laedt. */
    private void install() {
        vm.eventRequestManager().deleteAllBreakpoints();
        for (Lines file : breakpoints) {
            String name = file.source.substring(file.source.lastIndexOf('/') + 1);
            if (prepared.add(name)) {
                ClassPrepareRequest r = vm.eventRequestManager().createClassPrepareRequest();
                if (vm.canUseSourceNameFilters()) r.addSourceNameFilter(name);
                r.setSuspendPolicy(EventRequest.SUSPEND_ALL);
                r.enable();
            }
        }
        if (breakpoints.isEmpty()) return;
        for (ReferenceType t : vm.allClasses()) if (t.isPrepared()) install(t);
    }

    private void install(ReferenceType type) {
        for (Lines file : breakpoints) {
            if (!belongsTo(type, file.source)) continue;
            for (int line : file.lines) {
                try {
                    for (Location l : type.locationsOfLine(line)) {
                        BreakpointRequest r = vm.eventRequestManager().createBreakpointRequest(l);
                        r.setSuspendPolicy(EventRequest.SUSPEND_ALL);
                        r.enable();
                        break; // eine Zeile kann mehrere Stellen haben, anhalten soll sie einmal
                    }
                } catch (AbsentInformationException e) {
                    LOG.log(Level.FINE, "Ohne Zeilennummern uebersetzt: " + type.name(), e);
                }
            }
        }
    }

    private static boolean belongsTo(ReferenceType type, String source) {
        // Das Paket zuerst: Die Quelle erfragt sonst fuer jede der Tausenden Klassen eine Antwort vom Programm
        String folder = source.contains("/") ? source.substring(0, source.lastIndexOf('/')).replace('/', '.') : "";
        String name = type.name();
        String own = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : "";
        if (!own.equals(folder) || name.endsWith("[]")) return false;
        try {
            return type.sourceName().equals(source.substring(source.lastIndexOf('/') + 1));
        } catch (AbsentInformationException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- Steuern

    void resume() {
        run(() -> {
            if (!paused) return;
            go();
        });
    }

    private void go() {
        paused = false;
        current = null;
        listener.resumed();
        vm.resume();
    }

    /** @param depth {@link StepRequest#STEP_OVER}, {@code STEP_INTO} oder {@code STEP_OUT} */
    void step(int depth) {
        run(() -> {
            if (!paused || current == null) return;
            clearSteps();
            StepRequest r = vm.eventRequestManager().createStepRequest(current, StepRequest.STEP_LINE, depth);
            for (String skipped : NOT_INTO) r.addClassExclusionFilter(skipped);
            r.addCountFilter(1);
            r.setSuspendPolicy(EventRequest.SUSPEND_ALL);
            r.enable();
            go();
        });
    }

    /** Haelt das laufende Programm an, am liebsten dort, wo eigener Code steht. */
    void pause() {
        run(() -> {
            if (paused || vm == null) return;
            vm.suspend();
            current = vm.allThreads().stream().filter(DebugSession::hasFrames)
                    .min(java.util.Comparator.comparing((ThreadReference t) -> !"main".equals(t.name()))).orElse(null);
            if (current == null) {
                vm.resume();
                return;
            }
            paused = true;
            listener.stopped(new Stop(current.name(), "Paused", frames()));
        });
    }

    private static boolean hasFrames(ThreadReference t) {
        try {
            return t.frameCount() > 0 && t.threadGroup() != null && !"system".equals(t.threadGroup().name());
        } catch (IncompatibleThreadStateException | ObjectCollectedException e) {
            return false;
        }
    }

    /** Beendet ein selbst gestartetes Programm; ein fremdes laeuft ohne Debugger weiter. */
    void stop() {
        over = true;
        stopListening();
        run(this::finish);
    }

    private void finish() {
        try {
            if (vm != null && launched) vm.exit(STOPPED);
            else if (vm != null) vm.dispose();
        } catch (VMDisconnectedException e) {
            LOG.log(Level.FINE, "Schon beendet", e);
        }
        end("");
    }

    private void end(String reason) {
        if (worker.isShutdown()) return;
        over = true;
        worker.shutdown();
        listener.ended(reason);
    }

    // ---------------------------------------------------------------- Werte

    /** Was in diesem Aufruf sichtbar ist: {@code this}, Parameter und lokale Variablen. */
    CompletableFuture<List<Values.Variable>> variables(int frame) {
        return ask(thread -> Values.of(thread, frame), List.of());
    }

    CompletableFuture<List<Values.Variable>> children(ObjectReference object) {
        return ask(thread -> Values.children(thread, object), List.of());
    }

    /** Wert eines einfachen Ausdrucks wie {@code gast.name} oder {@code liste.size()}; leer, wenn er hier nichts bedeutet. */
    CompletableFuture<Optional<Values.Variable>> evaluate(int frame, String expression) {
        return ask(thread -> Values.evaluate(thread, frame, expression), Optional.empty());
    }

    private <T> CompletableFuture<T> ask(Function<ThreadReference, T> question, T nothing) {
        CompletableFuture<T> answer = new CompletableFuture<>();
        boolean accepted = run(() -> {
            try {
                answer.complete(paused && current != null ? question.apply(current) : nothing);
            } catch (RuntimeException e) {
                LOG.log(Level.FINE, "Wert nicht lesbar", e);
                answer.complete(nothing);
            }
        });
        if (!accepted) answer.complete(nothing);
        return answer;
    }

    private boolean run(Runnable step) {
        try {
            worker.execute(() -> {
                try {
                    step.run();
                } catch (VMDisconnectedException e) {
                    end("");
                } catch (RuntimeException e) { // etwa ein Thread, der gerade zu Ende ging
                    LOG.log(Level.WARNING, "Debugger", e);
                }
            });
            return true;
        } catch (RejectedExecutionException e) {
            return false; // Sitzung ist zu Ende
        }
    }
}
