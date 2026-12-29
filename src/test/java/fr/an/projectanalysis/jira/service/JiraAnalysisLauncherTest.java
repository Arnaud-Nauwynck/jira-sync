package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.configuration.ClaudeProperties;
import fr.an.projectanalysis.claude.service.ClaudeCodePromptInvokerService;
import fr.an.projectanalysis.jira.repository.JiraIssueRepository;
import fr.an.projectanalysis.jira.rest.dtos.IssueExtraFieldsDTO;
import fr.an.projectanalysis.jira.rest.dtos.JiraIssueDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JiraAnalysisLauncherTest {

    private final ClaudeCodePromptInvokerService invoker = mock(ClaudeCodePromptInvokerService.class);
    private final JiraIssueRepository repository = mock(JiraIssueRepository.class);
    private final JiraIssueClosedChecker closedChecker = mock(JiraIssueClosedChecker.class);
    private final JiraAnalysisLauncher launcher = new JiraAnalysisLauncher(invoker, repository, closedChecker,
            new JiraAnalysisPermissions(new ClaudeProperties(), new JiraAnalysisGitRepository(new ClaudeProperties())));

    private JiraIssueDTO closedIssue() {
        JiraIssueDTO issue = new JiraIssueDTO();
        issue.key = "ABC-1";
        when(closedChecker.isClosed(issue)).thenReturn(true);
        return issue;
    }

    @Test
    void closedIssueWithAnalysisIsLeftUntouched() throws IOException {
        JiraIssueDTO issue = closedIssue();
        issue.annotatedOrCreate().analysisSummary = "detailed analysis";

        assertTrue(launcher.launchClaudeJiraAnalysisOrSkip(issue).getCompletion().isDone());

        verifyNoInteractions(repository, invoker);
    }

    @Test
    @SuppressWarnings("unchecked")
    void closedIssueWithoutAnalysisGetsSkipMarker() throws IOException {
        JiraIssueDTO issue = closedIssue();

        assertTrue(launcher.launchClaudeJiraAnalysisOrSkip(issue).getCompletion().isDone());

        ArgumentCaptor<Consumer<IssueExtraFieldsDTO>> mutator = ArgumentCaptor.forClass(Consumer.class);
        verify(repository).mutateAnnotation(eq("ABC-1"), mutator.capture());
        IssueExtraFieldsDTO annotated = new IssueExtraFieldsDTO();
        mutator.getValue().accept(annotated);
        assertEquals("skip - already closed", annotated.analysisSummary);
        verifyNoInteractions(invoker);
    }

}
