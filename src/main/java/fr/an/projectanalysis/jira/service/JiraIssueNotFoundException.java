package fr.an.projectanalysis.jira.service;

/** Thrown when a Jira issue key is not stored locally. */
public class JiraIssueNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String jiraKey;

    public JiraIssueNotFoundException(String jiraKey) {
        super("Issue " + jiraKey + " not found");
        this.jiraKey = jiraKey;
    }

    public String getJiraKey() {
        return jiraKey;
    }

}
