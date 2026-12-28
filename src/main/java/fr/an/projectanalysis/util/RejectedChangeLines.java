package fr.an.projectanalysis.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Keeps the change-log lines that can not be parsed or applied, in a "changes-rejected.ndjson" file next to the
 * changes log, so that they survive the compaction which clears that log.
 */
public class RejectedChangeLines {

    public static final String REJECTED_FILE = "changes-rejected.ndjson";

    private RejectedChangeLines() {
    }

    /**
     * Appends the line to the rejected file, unless it is already there (the same log may be replayed
     * several times before being compacted). Throws if the line can not be saved, so that the caller
     * does not go on to clear the changes log.
     */
    public static void keep(Path changesFile, String line) {
        Path rejectedFile = changesFile.resolveSibling(REJECTED_FILE);
        try {
            if (Files.exists(rejectedFile)
                    && Files.readAllLines(rejectedFile, StandardCharsets.UTF_8).contains(line)) {
                return;
            }
            Files.writeString(rejectedFile, line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to save rejected change line to " + rejectedFile, e);
        }
    }

}
