package fr.an.projectanalysis.github.service;

import fr.an.projectanalysis.github.client.GitHubApiClient;
import fr.an.projectanalysis.github.client.GitHubApiException;
import fr.an.projectanalysis.github.client.dtos.SourceGitHubPullRequestDTO;
import fr.an.projectanalysis.github.configuration.GitHubSyncProperties;
import fr.an.projectanalysis.github.repository.GitHubPullRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GitHubPullRequestSyncRunnerTest {

    @TempDir
    Path dir;

    private final GitHubApiClient apiClient = mock(GitHubApiClient.class);
    private final GitHubPullRequestRepository prRepository = mock(GitHubPullRequestRepository.class);

    private GitHubPullRequestSyncStateRepository stateRepository;
    private GitHubPullRequestSyncRunner runner;

    @BeforeEach
    void setUp() throws Exception {
        GitHubSyncProperties props = mock(GitHubSyncProperties.class);
        when(props.getGithubSyncLocalDir()).thenReturn(dir.toString());
        when(props.getOrg()).thenReturn("org");
        when(props.getRepo()).thenReturn("repo");
        stateRepository = new GitHubPullRequestSyncStateRepository(props, new ObjectMapper());
        runner = new GitHubPullRequestSyncRunner(props, prRepository, apiClient, stateRepository);
        when(prRepository.listAllPRNumberWithUpdateTime()).thenReturn(Map.of());
        when(apiClient.callHttpGet_List(anyString(), any())).thenReturn(List.of());
    }

    @Test
    void failedPrIsRetriedThenPersistedAndLoadedByNextRun() throws Exception {
        GitHubPullRequestSyncRunner.NumberHolderDTO max = new GitHubPullRequestSyncRunner.NumberHolderDTO();
        max.number = 3;
        when(apiClient.callHttpGet_List(contains("sort=created&direction=desc&per_page=1"), eq(GitHubPullRequestSyncRunner.NumberHolderDTO.class)))
                .thenReturn(List.of(max));
        // #1: plain issue, #2: network error, #3: ok
        when(apiClient.callHttpGet(endsWith("/pulls/1"), eq(SourceGitHubPullRequestDTO.class)))
                .thenThrow(new GitHubApiException(404, "not found"));
        when(apiClient.callHttpGet(endsWith("/pulls/2"), eq(SourceGitHubPullRequestDTO.class)))
                .thenThrow(new IOException());
        when(apiClient.callHttpGet(endsWith("/pulls/3"), eq(SourceGitHubPullRequestDTO.class)))
                .thenReturn(pr(3));

        runner.syncAll();

        verify(apiClient, times(1)).callHttpGet(endsWith("/pulls/1"), any());
        verify(apiClient, times(2)).callHttpGet(endsWith("/pulls/2"), any());
        verify(prRepository, times(1)).save(any());
        assertEquals(Set.of(2), stateRepository.load().failedPrNumbers());
        Instant firstSyncTime = runner.loadLastSyncTime();
        assertNotNull(firstSyncTime);

        // next run is incremental, nothing updated: only the failed one is fetched
        org.mockito.Mockito.reset(apiClient, prRepository);
        when(apiClient.callHttpGet_List(anyString(), any())).thenReturn(List.of());
        when(apiClient.callHttpGet(endsWith("/pulls/2"), eq(SourceGitHubPullRequestDTO.class)))
                .thenReturn(pr(2));

        runner.syncAll();

        verify(prRepository, times(1)).save(any());
        verify(apiClient, never()).callHttpGet(endsWith("/pulls/3"), any());
        assertEquals(Set.of(), stateRepository.load().failedPrNumbers());
    }

    private static SourceGitHubPullRequestDTO pr(int number) {
        SourceGitHubPullRequestDTO pr = new SourceGitHubPullRequestDTO();
        pr.number = number;
        return pr;
    }
}
