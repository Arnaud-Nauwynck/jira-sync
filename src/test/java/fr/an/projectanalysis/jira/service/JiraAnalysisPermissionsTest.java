package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.configuration.ClaudeProperties;
import fr.an.projectanalysis.claude.service.ClaudeCodeInvocationOptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraAnalysisPermissionsTest {

    private final ClaudeProperties props = new ClaudeProperties();

    private ClaudeCodeInvocationOptions options() {
        props.setWorkingDir("/work");
        return new JiraAnalysisPermissions(props).invocationOptions();
    }

    @Test
    void neitherBashNorWriteIsPreApproved() {
        ClaudeCodeInvocationOptions options = options();

        assertFalse(options.allowedTools().stream().anyMatch(t -> t.startsWith("Bash") || t.startsWith("Write")));
        assertEquals("dontAsk", options.permissionMode());
    }

    @Test
    void writingIsRestrictedToDefaultReportDir() {
        assertTrue(options().allowedTools().contains("Edit(//work/jira-analysis-reports/**)"));
    }

    @Test
    void reportDirIsConfigurable() {
        props.setJiraAnalysisReportDir("/reports");

        assertTrue(options().allowedTools().contains("Edit(//reports/**)"));
    }

}
