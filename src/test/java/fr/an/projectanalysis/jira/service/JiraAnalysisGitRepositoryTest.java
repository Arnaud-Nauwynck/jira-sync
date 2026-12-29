package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.configuration.ClaudeProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraAnalysisGitRepositoryTest {

    @TempDir
    private Path workingDir;

    private final ClaudeProperties props = new ClaudeProperties();

    private JiraAnalysisGitRepository repository() {
        props.setWorkingDir(workingDir.toString());
        return new JiraAnalysisGitRepository(props);
    }

    @Test
    void gitTargetsDefaultCheckout() throws IOException {
        Path checkout = workingDir.resolve("spark");
        Files.createDirectories(checkout.resolve(".git"));

        assertEquals(Map.of("GIT_DIR", checkout + "/.git", "GIT_WORK_TREE", checkout.toString()),
                repository().environment());
        assertTrue(repository().commandInstructions().contains(checkout.toString()));
    }

    @Test
    void checkoutIsConfigurable() throws IOException {
        Files.createDirectories(workingDir.resolve("other/.git"));
        props.setJiraAnalysisGitRepository("other");

        assertEquals(workingDir.resolve("other").toString(), repository().environment().get("GIT_WORK_TREE"));
    }

    @Test
    void gitIsLeftUnchangedWithoutCheckout() {
        assertTrue(repository().environment().isEmpty());
        assertFalse(repository().commandInstructions().contains("git"));
    }

}
