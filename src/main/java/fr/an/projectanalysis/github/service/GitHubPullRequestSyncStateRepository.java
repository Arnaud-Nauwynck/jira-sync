package fr.an.projectanalysis.github.service;

import fr.an.projectanalysis.github.configuration.GitHubSyncProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/** Reads and writes the local "pulls-sync-state.json" file. */
@Component
@Slf4j
public class GitHubPullRequestSyncStateRepository {

    private final ObjectMapper mapper;

    private final Path syncStateFile;

    public GitHubPullRequestSyncStateRepository(GitHubSyncProperties props, ObjectMapper mapper) {
        this.mapper = mapper;
        this.syncStateFile = Path.of(props.getGithubSyncLocalDir(), "pulls-sync-state.json");
    }

    /** Reads the persisted state, or an empty state if none / unreadable. */
    public GitHubPullRequestSyncState load() {
        if (!Files.exists(syncStateFile)) {
            return new GitHubPullRequestSyncState(null, new LinkedHashSet<>());
        }
        try {
            JsonNode state = mapper.readTree(syncStateFile.toFile());
            String s = state.path("lastSyncTime").asText(null);
            Set<Integer> failedPrNumbers = new LinkedHashSet<>();
            for (JsonNode number : state.path("failedPrNumbers")) {
                failedPrNumbers.add(number.asInt());
            }
            return new GitHubPullRequestSyncState(s != null ? Instant.parse(s) : null, failedPrNumbers);
        } catch (Exception e) {
            log.warn("failed to read sync state file {}, falling back to full sync: {}",
                    syncStateFile, e.toString());
            return new GitHubPullRequestSyncState(null, new LinkedHashSet<>());
        }
    }

    public void save(GitHubPullRequestSyncState syncState) throws IOException {
        ObjectNode state = mapper.createObjectNode();
        state.put("lastSyncTime", syncState.lastSyncTime().toString());
        ArrayNode failedPrNumbers = state.putArray("failedPrNumbers");
        for (int number : syncState.failedPrNumbers()) {
            failedPrNumbers.add(number);
        }
        Files.createDirectories(syncStateFile.toAbsolutePath().getParent());
        Files.writeString(syncStateFile, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(state));
    }
}
