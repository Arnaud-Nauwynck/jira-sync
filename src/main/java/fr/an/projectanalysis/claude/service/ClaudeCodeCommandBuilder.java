package fr.an.projectanalysis.claude.service;

import java.util.ArrayList;
import java.util.List;

/** Builds the command line of a headless {@code claude} CLI invocation. */
final class ClaudeCodeCommandBuilder {

    private ClaudeCodeCommandBuilder() {
    }

    static List<String> build(String prompt, ClaudeCodeInvocationOptions options) {
        List<String> command = new ArrayList<>(List.of("claude", "-p", prompt, "--output-format", "json"));
        addOption(command, "--allowedTools", String.join(",", options.allowedTools()));
        addOption(command, "--disallowedTools", String.join(",", options.disallowedTools()));
        addOption(command, "--permission-mode", options.permissionMode());
        addOption(command, "--append-system-prompt", options.appendSystemPrompt());
        addOption(command, "--model", options.model());
        return command;
    }

    private static void addOption(List<String> command, String name, String value) {
        if (value != null && !value.isBlank()) {
            command.add(name);
            command.add(value);
        }
    }

}
