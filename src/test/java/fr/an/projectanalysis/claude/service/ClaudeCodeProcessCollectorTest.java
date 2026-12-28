package fr.an.projectanalysis.claude.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisabledOnOs(OS.WINDOWS)
@Timeout(60)
class ClaudeCodeProcessCollectorTest {

    private static ClaudeCodeProcessCollector.Result run(String script, Duration timeout)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder("sh", "-c", script).start();
        return ClaudeCodeProcessCollector.collect(process, timeout);
    }

    @Test
    void largeErrorOutputDoesNotBlockAndKeepsOnlyItsEnd() throws Exception {
        var res = run("head -c 300000 /dev/zero | tr '\\0' x >&2; echo END >&2; echo '{\"a\":1}'",
                Duration.ofSeconds(30));

        assertEquals(0, res.exitCode());
        assertFalse(res.timedOut());
        assertEquals("{\"a\":1}\n", res.stdout());
        assertEquals(64 * 1024, res.stderr().length());
        assertTrue(res.stderr().endsWith("END\n"));
    }

    @Test
    void errorOutputIsReturnedOnFailure() throws Exception {
        var res = run("echo 'échec' >&2; exit 1", Duration.ofSeconds(30));

        assertEquals(1, res.exitCode());
        assertEquals("", res.stdout());
        assertEquals("échec\n", res.stderr());
    }

    @Test
    void stuckProcessIsKilledAfterTimeout() throws Exception {
        var res = run("echo started >&2; sleep 120", Duration.ofSeconds(1));

        assertTrue(res.timedOut());
        assertEquals("started\n", res.stderr());
    }

    @Test
    void subProcessHoldingThePipesDoesNotBlock() throws Exception {
        var res = run("sleep 30 & echo done", Duration.ofSeconds(20));

        assertEquals(0, res.exitCode());
        assertEquals("done\n", res.stdout());
    }

}
