package fr.an.projectanalysis.claude.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Waits for a launched CLI process, draining its stdout and stderr concurrently so that it never blocks
 * on a full pipe, and killing it when it exceeds its timeout. */
final class ClaudeCodeProcessCollector {

    private static final int MAX_STDERR_BYTES = 64 * 1024;

    /** Time left to reach the end of the streams once the process has ended; a sub-process which
     * inherited the pipes can keep them open. */
    private static final Duration DRAIN_GRACE = Duration.ofSeconds(10);

    /** @param stderr the last {@link #MAX_STDERR_BYTES} only */
    record Result(int exitCode, boolean timedOut, String stdout, String stderr) {
    }

    private ClaudeCodeProcessCollector() {
    }

    static Result collect(Process process, Duration timeout) throws InterruptedException {
        StreamDrain stdout = new StreamDrain(process.getInputStream(), Integer.MAX_VALUE);
        StreamDrain stderr = new StreamDrain(process.getErrorStream(), MAX_STDERR_BYTES);
        boolean timedOut = !process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (timedOut) {
            // list the sub-processes first: they can not be found anymore once their parent is dead
            List<ProcessHandle> descendants = process.descendants().toList();
            process.destroyForcibly();
            descendants.forEach(ProcessHandle::destroyForcibly);
        }
        int exitCode = process.waitFor();
        long drainDeadline = System.nanoTime() + DRAIN_GRACE.toNanos();
        stdout.awaitEnd(drainDeadline);
        stderr.awaitEnd(drainDeadline);
        return new Result(exitCode, timedOut, stdout.text(), stderr.text());
    }

    /** Reads a stream in a daemon thread, keeping (at least) its last {@code maxBytes} bytes. */
    private static final class StreamDrain {

        private final int maxBytes;
        private final Thread thread;
        private ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        StreamDrain(InputStream in, int maxBytes) {
            this.maxBytes = maxBytes;
            this.thread = Thread.ofPlatform().daemon().name("claude-cli-drain").start(() -> drain(in));
        }

        private void drain(InputStream in) {
            byte[] chunk = new byte[8192];
            try (in) {
                for (int len = in.read(chunk); len != -1; len = in.read(chunk)) {
                    append(chunk, len);
                }
            } catch (IOException ex) {
                byte[] message = ("\n<stream read failed: " + ex + ">").getBytes(StandardCharsets.UTF_8);
                append(message, message.length);
            }
        }

        private synchronized void append(byte[] chunk, int len) {
            buffer.write(chunk, 0, len);
            if (buffer.size() / 2 > maxBytes) {
                byte[] bytes = buffer.toByteArray();
                buffer = new ByteArrayOutputStream();
                buffer.write(bytes, bytes.length - maxBytes, maxBytes);
            }
        }

        void awaitEnd(long deadlineNanos) throws InterruptedException {
            thread.join(Duration.ofNanos(Math.max(0, deadlineNanos - System.nanoTime())));
        }

        synchronized String text() {
            byte[] bytes = buffer.toByteArray();
            int len = Math.min(bytes.length, maxBytes);
            return new String(bytes, bytes.length - len, len, StandardCharsets.UTF_8);
        }

    }

}
