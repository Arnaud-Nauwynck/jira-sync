package fr.an.projectanalysis.claude.configuration;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "claude")
@Data
public class ClaudeProperties {

    private String workingDir;

    /** Root dir where finished prompt invocations are persisted (see {@code ClaudeCodePromptBatchRepository}). */
    private String promptBatchLocalDir = "claude-prompt-batches";

    /** The only directory where "/jira-analysis" may write files; relative to {@link #workingDir},
     * defaulting to "jira-analysis-reports". */
    private String jiraAnalysisReportDir;

}
