package fr.an.projectanalysis.jira.service;

import fr.an.projectanalysis.claude.configuration.ClaudeProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Makes the git checkout readable by the headless "/jira-analysis" run, without any Bash permission rule.
 * The CLI only runs read-only git commands unprompted from its start directory: "git -C dir log",
 * "cd dir && git log", and even "git log" after a separate "cd dir" are refused.
 * As the checkout is a sub-directory, git is pointed to it with environment variables instead. */
@Component
public class JiraAnalysisGitRepository {

    private static final String DEFAULT_GIT_REPOSITORY = "spark";

    private final ClaudeProperties props;

    public JiraAnalysisGitRepository(ClaudeProperties props) {
        this.props = props;
    }

    /** @return the git variables designating the checkout, empty if there is none */
    public Map<String, String> environment() {
        Path dir = directory();
        if (!exists(dir)) {
            return Map.of();
        }
        return Map.of("GIT_DIR", dir.resolve(".git").toString(), "GIT_WORK_TREE", dir.toString());
    }

    /** @return the system prompt part telling which forms of read-only commands are not refused */
    public String commandInstructions() {
        String res = "Run simple read-only shell commands: \"cd\", shell variables and loops are refused, "
                + "pipes to head are accepted. ";
        Path dir = directory();
        if (exists(dir)) {
            res += "The git repository is " + dir + " , and git already targets it from the current directory: "
                    + "run for example \"git log --oneline --grep=KEY | head -20\", \"git log --oneline -- path\", "
                    + "\"git show COMMIT\", \"git blame path\" or \"git grep -n text\", "
                    + "with paths relative to the repository root. "
                    + "\"git -C\", and the \"git log\" options -i, -G and -L, are refused. "
                    + "Other commands and tools need the full path of files.";
        }
        return res;
    }

    private Path directory() {
        String workingDir = props.getWorkingDir();
        Path base = Path.of(workingDir == null || workingDir.isBlank() ? "" : workingDir);
        String repository = props.getJiraAnalysisGitRepository();
        return base.resolve(repository == null || repository.isBlank() ? DEFAULT_GIT_REPOSITORY : repository)
                .toAbsolutePath().normalize();
    }

    private static boolean exists(Path dir) {
        // a file rather than a directory in a linked worktree
        return Files.exists(dir.resolve(".git"));
    }

}
