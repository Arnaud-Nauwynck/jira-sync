package fr.an.projectanalysis.claude.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(60)
class ClaudeCodeRunningBatchRegistryTest {

    private final ClaudeCodeRunningBatchRegistry sut = new ClaudeCodeRunningBatchRegistry();

    @Test
    void concurrentBatchesWithSameStartTimeAreAllTrackedAndCompleted() throws Exception {
        List<ClaudeCodePromptRunningBatch> batches;
        try (var executor = Executors.newFixedThreadPool(10)) {
            var futures = IntStream.range(0, 1000)
                    .mapToObj(i -> executor.submit(() -> sut.register("prompt" + i, List.of(), 123L, i)))
                    .toList();
            batches = new java.util.ArrayList<>();
            for (var future : futures) {
                batches.add(future.get());
            }
        }

        assertEquals(1000, batches.stream().map(ClaudeCodePromptRunningBatch::getRunningBatchId).distinct().count());
        assertEquals(1000, sut.findAll().size());

        batches.forEach(sut::complete);

        assertTrue(batches.stream().allMatch(x -> x.getCompletion().isDone()));
        assertTrue(sut.findAll().isEmpty());
    }

    @Test
    void runningBatchIdIsNotReusedAfterCompletion() {
        var first = sut.register("a", List.of(), 123L, 1);
        sut.complete(first);
        var second = sut.register("b", List.of(), 123L, 2);

        assertEquals(123L, first.getRunningBatchId());
        assertEquals(124L, second.getRunningBatchId());
    }

}
