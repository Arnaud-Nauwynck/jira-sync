package fr.an.projectanalysis.claude.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Thread-safe registry of the running Claude CLI batches, allocating their unique runningBatchId. */
final class ClaudeCodeRunningBatchRegistry {

    private final AtomicLong lastRunningBatchId = new AtomicLong();

    private final Map<Long, ClaudeCodePromptRunningBatch> runningBatches = new ConcurrentHashMap<>();

    /** The runningBatchId is {@code startTime}, or the next free value after the last allocated one. */
    ClaudeCodePromptRunningBatch register(String prompt, List<String> allowedTools, long startTime, long pid) {
        long runningBatchId = lastRunningBatchId.updateAndGet(last -> Math.max(last + 1, startTime));
        ClaudeCodePromptRunningBatch res = new ClaudeCodePromptRunningBatch(runningBatchId, prompt, allowedTools, startTime, pid);
        runningBatches.put(runningBatchId, res);
        return res;
    }

    /** Removes the batch from the running ones, then completes it. */
    void complete(ClaudeCodePromptRunningBatch batch) {
        runningBatches.remove(batch.getRunningBatchId());
        batch.getCompletion().complete(null);
    }

    List<ClaudeCodePromptRunningBatch> findAll() {
        return new ArrayList<>(runningBatches.values());
    }

}
