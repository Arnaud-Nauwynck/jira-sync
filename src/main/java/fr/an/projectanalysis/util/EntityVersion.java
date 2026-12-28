package fr.an.projectanalysis.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Opaque version of an entity (Jira issue, GitHub pull request, mailing-list message), covering both its
 * source update text and its user-annotated extra fields: it changes whenever either changes.
 *
 * Clients only compare versions for equality, so that a cached copy is refreshed exactly when the server
 * copy differs, whatever field (source or annotation) changed it.
 */
public class EntityVersion {

    private EntityVersion() {
    }

    /**
     * @param sourceUpdateText the source "last updated" text of the entity (may be null)
     * @param annotated the user-annotated extra fields of the entity (may be null); its {@code toString()}
     *                  covers all its fields (Lombok {@code @Data})
     * @return a hexadecimal digest of both, identical for identical content
     */
    public static String of(String sourceUpdateText, AnnotatedExtraFields annotated) {
        String content = sourceUpdateText + "\n" + annotated;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

}
