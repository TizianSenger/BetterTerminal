package dev.gimbal.ai;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Rechnet auf der Grafikkarte, ueber den OpenCL-Treiber, den NVIDIA, AMD und Intel mitbringen. Die Rechenschritte stehen
 * in network.cl und werden beim ersten Mal vom Treiber uebersetzt. Bilder liegen dort in Scheiben zu je vier Kanaelen,
 * weil Karten immer vier Zahlen auf einmal rechnen. Nur von einem Thread gleichzeitig benutzen.
 */
final class OpenCl implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(OpenCl.class.getName());
    private static final long GPU = 4;
    private static final int DEVICE_NAME = 0x102B;
    private static final int DEVICE_UNITS = 0x1002;
    private static final int DEVICE_CLOCK = 0x100C;
    private static final int DEVICE_UNIFIED = 0x1035;
    private static final int BUILD_LOG = 0x1183;
    private static final long READ_WRITE = 1;
    private static final int FLOAT = 4;

    /** Muss public sein, damit JNA sie laden kann. Alle Funktionen heissen wie in der OpenCL-Schnittstelle. */
    @SuppressWarnings({"PMD.MethodNamingConventions", "PMD.ExcessiveParameterList"})
    public interface Driver extends Library {
        int clGetPlatformIDs(int count, Pointer[] platforms, IntByReference found);

        int clGetDeviceIDs(Pointer platform, long type, int count, Pointer[] devices, IntByReference found);

        int clGetDeviceInfo(Pointer device, int what, long size, Pointer value, Pointer needed);

        Pointer clCreateContext(Pointer properties, int count, Pointer[] devices, Pointer notify, Pointer data, IntByReference error);

        Pointer clCreateCommandQueue(Pointer context, Pointer device, long properties, IntByReference error);

        Pointer clCreateProgramWithSource(Pointer context, int count, String[] sources, Pointer lengths, IntByReference error);

        int clBuildProgram(Pointer program, int count, Pointer[] devices, String options, Pointer notify, Pointer data);

        int clGetProgramBuildInfo(Pointer program, Pointer device, int what, long size, Pointer value, Pointer needed);

        Pointer clCreateKernel(Pointer program, String name, IntByReference error);

        Pointer clCreateBuffer(Pointer context, long flags, long size, Pointer host, IntByReference error);

        int clSetKernelArg(Pointer kernel, int index, long size, Pointer value);

        int clEnqueueNDRangeKernel(Pointer queue, Pointer kernel, int dimensions, long[] offset, long[] global, long[] local, int waits, Pointer wait, Pointer event);

        int clEnqueueReadBuffer(Pointer queue, Pointer buffer, int blocking, long offset, long size, Pointer to, int waits, Pointer wait, Pointer event);

        int clEnqueueWriteBuffer(Pointer queue, Pointer buffer, int blocking, long offset, long size, Pointer from, int waits, Pointer wait, Pointer event);

        int clFlush(Pointer queue);

        int clFinish(Pointer queue);

        int clReleaseMemObject(Pointer buffer);

        int clReleaseKernel(Pointer kernel);

        int clReleaseProgram(Pointer program);

        int clReleaseCommandQueue(Pointer queue);

        int clReleaseContext(Pointer context);
    }

    private final Driver driver;
    private final Pointer context;
    private final Pointer queue;
    private final Pointer program;
    private final String name;
    private final Map<String, Pointer> kernels = new HashMap<>();
    private int waiting;

    private record Device(Pointer id, String name, long speed) {}

    private OpenCl(Driver driver, Device device) {
        this.driver = driver;
        name = device.name();
        IntByReference error = new IntByReference();
        Pointer[] devices = {device.id()};
        context = driver.clCreateContext(null, 1, devices, null, null, error);
        check(error.getValue(), "context");
        queue = driver.clCreateCommandQueue(context, device.id(), 0, error);
        check(error.getValue(), "queue");
        program = driver.clCreateProgramWithSource(context, 1, new String[]{source()}, null, error);
        check(error.getValue(), "program");
        if (driver.clBuildProgram(program, 1, devices, "-cl-fast-relaxed-math -cl-mad-enable", null, null) != 0) {
            Memory log = new Memory(16_384);
            log.clear();
            driver.clGetProgramBuildInfo(program, device.id(), BUILD_LOG, log.size() - 1, log, null);
            throw new IllegalStateException("The graphics driver rejects the program: " + log.getString(0));
        }
    }

    private static String source() {
        try (InputStream in = OpenCl.class.getResourceAsStream("network.cl")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Oeffnet die schnellste Karte; leer, wenn es keine gibt oder der Treiber nicht will. */
    static Optional<OpenCl> open() {
        try {
            Driver driver = Native.load("OpenCL", Driver.class);
            Device best = null;
            for (Pointer platform : platforms(driver)) {
                IntByReference found = new IntByReference();
                Pointer[] devices = new Pointer[8];
                if (driver.clGetDeviceIDs(platform, GPU, devices.length, devices, found) != 0) continue;
                for (int i = 0; i < Math.min(found.getValue(), devices.length); i++) {
                    Device d = describe(driver, devices[i]);
                    if (best == null || d.speed() > best.speed()) best = d;
                }
            }
            return best == null ? Optional.empty() : Optional.of(new OpenCl(driver, best));
        } catch (LinkageError | RuntimeException e) {
            LOG.log(Level.INFO, "Keine Grafikkarte zum Rechnen, der Prozessor uebernimmt", e);
            return Optional.empty();
        }
    }

    private static Pointer[] platforms(Driver driver) {
        IntByReference found = new IntByReference();
        Pointer[] all = new Pointer[8];
        if (driver.clGetPlatformIDs(all.length, all, found) != 0) return new Pointer[0];
        return java.util.Arrays.copyOf(all, Math.min(found.getValue(), all.length));
    }

    private static Device describe(Driver driver, Pointer id) {
        Memory text = new Memory(256);
        text.clear();
        driver.clGetDeviceInfo(id, DEVICE_NAME, text.size() - 1, text, null);
        long speed = (long) number(driver, id, DEVICE_UNITS) * number(driver, id, DEVICE_CLOCK);
        // Eine eigene Karte schlaegt immer die im Prozessor, auch wenn die mehr, aber kleinere Einheiten zaehlt
        if (number(driver, id, DEVICE_UNIFIED) == 0) speed += 1_000_000_000L;
        return new Device(id, text.getString(0).strip(), speed);
    }

    private static int number(Driver driver, Pointer id, int what) {
        Memory value = new Memory(8);
        value.clear();
        driver.clGetDeviceInfo(id, what, 4, value, null);
        return value.getInt(0);
    }

    private static void check(int error, String what) {
        if (error != 0) throw new IllegalStateException("The graphics card can't do this (" + what + ", error " + error + ")");
    }

    String name() {
        return name;
    }

    // ---------------------------------------------------------------- Speicher

    private Pointer buffer(long floats) {
        IntByReference error = new IntByReference();
        Pointer p = driver.clCreateBuffer(context, READ_WRITE, Math.max(1, floats) * FLOAT, null, error);
        check(error.getValue(), "memory");
        return p;
    }

    private Pointer upload(float... values) {
        Pointer p = buffer(values.length);
        try (Memory m = new Memory(Math.max(1L, values.length) * FLOAT)) {
            m.write(0, values, 0, values.length);
            check(driver.clEnqueueWriteBuffer(queue, p, 1, 0, (long) values.length * FLOAT, m, 0, null, null), "write");
        }
        return p;
    }

    /** Ein Bild mit beliebig vielen Kanaelen auf der Karte. */
    final class Picture implements AutoCloseable {
        final int channels;
        final int height;
        final int width;
        private Pointer data;

        private Picture(int channels, int height, int width) {
            this.channels = channels;
            this.height = height;
            this.width = width;
            data = buffer((long) slices() * height * width * 4);
        }

        int slices() {
            return (channels + 3) / 4;
        }

        /** Zurueck in den Arbeitsspeicher, Kanal fuer Kanal. */
        float[] read() {
            int plane = height * width;
            float[] packed = new float[slices() * plane * 4];
            try (Memory m = new Memory((long) packed.length * FLOAT)) {
                check(driver.clEnqueueReadBuffer(queue, data, 1, 0, m.size(), m, 0, null, null), "read");
                m.read(0, packed, 0, packed.length);
            }
            waiting = 0;
            float[] out = new float[channels * plane];
            for (int c = 0; c < channels; c++) {
                int from = c / 4 * plane * 4 + c % 4;
                for (int i = 0; i < plane; i++) out[c * plane + i] = packed[from + 4 * i];
            }
            return out;
        }

        @Override
        public void close() {
            if (data != null) driver.clReleaseMemObject(data);
            data = null;
        }
    }

    Picture upload(float[] planes, int channels, int height, int width) {
        int plane = height * width;
        float[] packed = new float[(channels + 3) / 4 * plane * 4];
        for (int c = 0; c < channels; c++) {
            int to = c / 4 * plane * 4 + c % 4;
            for (int i = 0; i < plane; i++) packed[to + 4 * i] = planes[c * plane + i];
        }
        Picture p = new Picture(channels, height, width);
        try (Memory m = new Memory((long) packed.length * FLOAT)) {
            m.write(0, packed, 0, packed.length);
            check(driver.clEnqueueWriteBuffer(queue, p.data, 1, 0, m.size(), m, 0, null, null), "write");
        }
        return p;
    }

    /** Die gelernten Zahlen einer Faltung, umsortiert fuer die Karte. */
    final class Weights implements AutoCloseable {
        private final Pointer weights;
        private final Pointer bias;

        /** @param values Ausgaenge × Eingaenge × Hoehe × Breite. @param offsets null = keine */
        Weights(float[] values, float[] offsets, Convolution c) {
            int outs = (c.outputs() + 3) / 4;
            int ins = (c.inputs() + 3) / 4;
            int kernel = c.kernelHeight() * c.kernelWidth();
            float[] packed = new float[outs * ins * kernel * 16];
            for (int o = 0; o < c.outputs(); o++) {
                for (int i = 0; i < c.inputs(); i++) {
                    for (int k = 0; k < kernel; k++) packed[((o / 4 * ins + i / 4) * kernel + k) * 16 + i % 4 * 4 + o % 4] = values[(o * c.inputs() + i) * kernel + k];
                }
            }
            weights = upload(packed);
            bias = upload(java.util.Arrays.copyOf(offsets == null ? new float[0] : offsets, outs * 4));
        }

        @Override
        public void close() {
            driver.clReleaseMemObject(weights);
            driver.clReleaseMemObject(bias);
        }
    }

    // ---------------------------------------------------------------- Rechnen

    /** Rechnet jeden Punkt von out aus. @param arguments Speicher auf der Karte, ganze Zahlen oder Kommazahlen, in der Reihenfolge des Programms */
    private Picture run(String kernel, Picture out, Object... arguments) {
        start(kernel, out.width, out.height, out.slices(), arguments);
        return out;
    }

    private void start(String kernel, int width, int height, int slices, Object... arguments) {
        Pointer k = kernels.computeIfAbsent(kernel, n -> {
            IntByReference error = new IntByReference();
            Pointer created = driver.clCreateKernel(program, n, error);
            check(error.getValue(), n);
            return created;
        });
        try (Memory value = new Memory(8)) {
            for (int i = 0; i < arguments.length; i++) {
                int size = 4;
                switch (arguments[i]) {
                    case Pointer p -> {
                        value.setPointer(0, p);
                        size = Native.POINTER_SIZE;
                    }
                    case Float f -> value.setFloat(0, f);
                    case Integer n -> value.setInt(0, n);
                    default -> throw new IllegalArgumentException(String.valueOf(arguments[i]));
                }
                check(driver.clSetKernelArg(k, i, size, value), kernel);
            }
        }
        check(driver.clEnqueueNDRangeKernel(queue, k, 3, null, new long[]{width, height, slices}, null, 0, null, null), kernel);
        // Nicht zu viel auf einmal: Sonst haelt Windows die Karte fuer abgestuerzt, und der Bildschirm ruckelt
        if (++waiting % 16 == 0) driver.clFinish(queue);
        else driver.clFlush(queue);
    }

    Picture convolve(Picture in, Weights w, Convolution c) {
        Picture out = new Picture(c.outputs(), c.outHeight(in.height), c.outWidth(in.width));
        return run("convolve", out, in.data, w.weights, w.bias, out.data, in.width, in.height, in.slices(), out.width, out.height, c.kernelWidth(), c.kernelHeight(),
                c.strideX(), c.strideY(), c.left(), c.top(), c.dilationX(), c.dilationY());
    }

    /** Negatives mal slope: 0 ist Relu, sonst LeakyRelu. */
    Picture leaky(Picture in, float slope) {
        Picture out = new Picture(in.channels, in.height, in.width);
        return run("leaky", out, in.data, out.data, slope);
    }

    /** Wie {@link #leaky}, mit einem eigenen Faktor je Kanal. */
    Picture prelu(Picture in, float... slopes) {
        Picture out = new Picture(in.channels, in.height, in.width);
        Pointer factors = upload(java.util.Arrays.copyOf(slopes, out.slices() * 4));
        try {
            return run("prelu", out, in.data, factors, out.data, in.width * in.height);
        } finally {
            driver.clReleaseMemObject(factors); // der Treiber wartet damit, bis die Rechnung fertig ist
        }
    }

    /** Je Kanal mal factors plus offsets. */
    Picture shift(Picture in, float[] factors, float... offsets) {
        Picture out = new Picture(in.channels, in.height, in.width);
        Pointer f = upload(java.util.Arrays.copyOf(factors, out.slices() * 4));
        Pointer o = upload(java.util.Arrays.copyOf(offsets, out.slices() * 4));
        try {
            return run("shift", out, in.data, f, o, out.data, in.width * in.height);
        } finally {
            driver.clReleaseMemObject(f);
            driver.clReleaseMemObject(o);
        }
    }

    /** a * scale + b. */
    Picture add(Picture a, float scale, Picture b) {
        Picture out = new Picture(a.channels, a.height, a.width);
        return run("add", out, a.data, b.data, out.data, scale);
    }

    Picture scale(Picture in, float factor) {
        Picture out = new Picture(in.channels, in.height, in.width);
        return run("scale", out, in.data, out.data, factor);
    }

    /** Jeder Bildpunkt wird zu einem Quadrat. */
    Picture enlarge(Picture in, int factor) {
        Picture out = new Picture(in.channels, in.height * factor, in.width * factor);
        return run("enlarge", out, in.data, out.data, in.width, in.height, factor);
    }

    /** Haengt Kanaele aneinander. Bis auf das letzte muessen alle ganze Scheiben haben. */
    Picture concat(java.util.List<Picture> parts) {
        int channels = parts.stream().mapToInt(p -> p.channels).sum();
        Picture first = parts.get(0);
        Picture out = new Picture(channels, first.height, first.width);
        int at = 0;
        for (Picture p : parts) {
            start("copy", p.width, p.height, p.slices(), p.data, out.data, at * p.width * p.height);
            at += p.slices();
        }
        return out;
    }

    @Override
    public void close() {
        driver.clFinish(queue);
        kernels.values().forEach(driver::clReleaseKernel);
        driver.clReleaseProgram(program);
        driver.clReleaseCommandQueue(queue);
        driver.clReleaseContext(context);
    }
}
