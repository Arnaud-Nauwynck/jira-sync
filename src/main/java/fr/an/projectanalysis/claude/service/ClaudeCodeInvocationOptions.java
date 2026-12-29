package fr.an.projectanalysis.claude.service;

import java.util.List;
import java.util.Map;

/** Options of one headless {@code claude} CLI invocation.
 * @param allowedTools tool names or permission rules to pre-approve ({@code --allowedTools})
 * @param disallowedTools permission rules to deny ({@code --disallowedTools})
 * @param permissionMode {@code --permission-mode}, overriding the one of settings files; null means not passed
 * @param appendSystemPrompt {@code --append-system-prompt}; null means not passed
 * @param model {@code --model}; null or blank means the CLI default model
 * @param environment environment variables added to those inherited by the CLI process */
public record ClaudeCodeInvocationOptions(List<String> allowedTools, List<String> disallowedTools,
        String permissionMode, String appendSystemPrompt, String model,
        Map<String, String> environment) {

    public ClaudeCodeInvocationOptions(List<String> allowedTools, List<String> disallowedTools,
            String permissionMode, String appendSystemPrompt, String model) {
        this(allowedTools, disallowedTools, permissionMode, appendSystemPrompt, model, Map.of());
    }

}
