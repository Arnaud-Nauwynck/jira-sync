package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.service.ClaudeCodePromptInvokerService;
import fr.an.projectanalysis.claude.service.ClaudeCodePromptRunningBatch;
import fr.an.projectanalysis.jira.repository.JiraIssueRepository;
import fr.an.projectanalysis.jira.rest.dtos.JiraIssueDTO;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

/** Launches the claude-code "/jira-analysis" prompt for a single Jira issue. */
@Component
public class JiraAnalysisLauncher {

    private static final String SKIP_ALREADY_CLOSED_SUMMARY = "skip - already closed";

    private final ClaudeCodePromptInvokerService claudeCodePromptInvokerService;
    private final JiraIssueRepository jiraIssueRepository;
    private final JiraIssueClosedChecker jiraIssueClosedChecker;
    private final JiraAnalysisPermissions jiraAnalysisPermissions;

    public JiraAnalysisLauncher(ClaudeCodePromptInvokerService claudeCodePromptInvokerService,
                                JiraIssueRepository jiraIssueRepository,
                                JiraIssueClosedChecker jiraIssueClosedChecker,
                                JiraAnalysisPermissions jiraAnalysisPermissions) {
        this.claudeCodePromptInvokerService = claudeCodePromptInvokerService;
        this.jiraIssueRepository = jiraIssueRepository;
        this.jiraIssueClosedChecker = jiraIssueClosedChecker;
        this.jiraAnalysisPermissions = jiraAnalysisPermissions;
    }

    public @NonNull ClaudeCodePromptRunningBatch launchClaudeJiraAnalysisOrSkip(String jiraKey) throws IOException {
        JiraIssueDTO issue = jiraIssueRepository.findByKey(jiraKey);
        if (issue == null) {
            throw new JiraIssueNotFoundException(jiraKey);
        }
        return launchClaudeJiraAnalysisOrSkip(issue);
    }

    public @NonNull ClaudeCodePromptRunningBatch launchClaudeJiraAnalysisOrSkip(JiraIssueDTO issue) throws IOException {
        if (jiraIssueClosedChecker.isClosed(issue)) {
            return skipAlreadyClosed(issue);
        }
        return claudeCodePromptInvokerService.invokePrompt("/jira-analysis " + issue.key,
                jiraAnalysisPermissions.invocationOptions(), false);
    }

    /** saves the analysis result 'skip - already closed' unless an analysis is already stored,
     * and returns an already-completed batch (no claude process) */
    private ClaudeCodePromptRunningBatch skipAlreadyClosed(JiraIssueDTO issue) {
        if (issue.annotated == null || !issue.annotated.hasAnalysis()) {
            jiraIssueRepository.mutateAnnotation(issue.key, annotated -> {
                // re-checked here: an analysis may have been stored concurrently
                if (!annotated.hasAnalysis()) {
                    annotated.analysisSummary = SKIP_ALREADY_CLOSED_SUMMARY;
                    annotated.analysisSummaryLastUpdateTime = LocalDateTime.now();
                    annotated.analysisSummaryTokensConsumed = 0;
                }
            });
        }

        ClaudeCodePromptRunningBatch res = new ClaudeCodePromptRunningBatch(-1L,
                "/jira-analysis " + issue.key, List.of(), System.currentTimeMillis(), -1L);
        res.getCompletion().complete(null);
        return res;
    }

}
