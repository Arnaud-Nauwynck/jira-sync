package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.configuration.ClaudeProperties;
import fr.an.projectanalysis.claude.service.ClaudeCodeInvocationOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraAnalysisPermissionsTest {

    private final ClaudeProperties props = new ClaudeProperties();

    private ClaudeCodeInvocationOptions options() {
        props.setWorkingDir("/work");
        return new JiraAnalysisPermissions(props, new JiraAnalysisGitRepository(props)).invocationOptions();
    }

    @Test
    void neitherBashNorWriteIsPreApproved() {
        ClaudeCodeInvocationOptions options = options();

        assertFalse(options.allowedTools().stream().anyMatch(t -> t.startsWith("Bash") || t.startsWith("Write")));
        assertEquals("dontAsk", options.permissionMode());
    }

    @Test
    void writingIsRestrictedToDefaultReportDir() {
        assertTrue(options().allowedTools().contains("Edit(//work/local/issue-analysis/**)"));
    }

    @Test
    void reportDirIsConfigurable() {
        props.setJiraAnalysisReportDir("/reports");

        assertTrue(options().allowedTools().contains("Edit(//reports/**)"));
    }

    @Test
    void symbolicLinkAndRealReportDirAreBothAllowed(@TempDir Path tempDir) throws IOException {
        Path realDir = Files.createDirectory(tempDir.toRealPath().resolve("real"));
        Path link = Files.createSymbolicLink(tempDir.toRealPath().resolve("link"), realDir);
        props.setJiraAnalysisReportDir(link + "/not-created-yet");

        List<String> allowedTools = options().allowedTools();

        assertTrue(allowedTools.contains("Edit(/" + link + "/not-created-yet/**)"));
        assertTrue(allowedTools.contains("Edit(/" + realDir + "/not-created-yet/**)"));
    }

}
