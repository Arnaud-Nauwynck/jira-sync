package fr.an.projectanalysis.claude.configuration;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "claude")
@Data
public class ClaudeProperties {

    private String workingDir;

    /** Maximum duration of a CLI invocation, after which its process is killed. */
    private Duration timeout = Duration.ofHours(1);

    /** Root dir where finished prompt invocations are persisted (see {@code ClaudeCodePromptBatchRepository}). */
    private String promptBatchLocalDir = "claude-prompt-batches";

    /** The only directory where "/jira-analysis" may write files; relative to {@link #workingDir},
     * defaulting to "local/issue-analysis". */
    private String jiraAnalysisReportDir;

    /** The git checkout whose source code and history "/jira-analysis" reads; relative to {@link #workingDir},
     * defaulting to "spark". */
    private String jiraAnalysisGitRepository;

}
