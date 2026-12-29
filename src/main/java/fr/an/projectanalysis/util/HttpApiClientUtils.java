package fr.an.projectanalysis.util;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/** Shared helpers of the "*ApiClient" classes calling a remote HTTP API with 429/5xx backoff and retry. */
public class HttpApiClientUtils {

    /** Cap of the exponential backoff, when the response has no "Retry-After" header. */
    private static final long MAX_BACKOFF_MILLIS = 60_000;

    /** Cap of the "Retry-After" wait, so that a wrong value cannot block a sync for hours. */
    private static final Duration MAX_RETRY_AFTER = Duration.ofMinutes(10);

    private HttpApiClientUtils() {
    }

    /** URL-encodes a query parameter value (e.g. a JQL expression). */
    public static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /** How long to wait before retrying: the response "Retry-After" header when present and valid, or an
     * exponential backoff on the attempt number (2s, 4s, 8s, ... capped). */
    public static long retryAfterMs(HttpResponse<?> resp, int attempt) {
        return retryAfter(resp, Instant.now())
                .map(Duration::toMillis)
                .orElseGet(() -> exponentialBackoffMs(attempt));
    }

    /** Exponential backoff on the attempt number: 2s, 4s, 8s, ... capped. */
    public static long exponentialBackoffMs(int attempt) {
        return Math.min(MAX_BACKOFF_MILLIS, 1000L * (1L << attempt));
    }

    /** The response "Retry-After" header as a wait relative to {@code now}, or empty when absent or invalid. */
    public static Optional<Duration> retryAfter(HttpResponse<?> resp, Instant now) {
        return resp.headers().firstValue("Retry-After")
                .flatMap(s -> parseRetryAfter(s, now));
    }

    /** Parses a "Retry-After" value (RFC 9110, section 10.2.3): either a number of seconds, or an HTTP date
     * (RFC 1123 format). The wait is clamped to [0, 10 minutes]. Returns empty when the value is invalid. */
    public static Optional<Duration> parseRetryAfter(String value, Instant now) {
        if (value == null) {
            return Optional.empty();
        }
        String s = value.trim();
        if (s.isEmpty()) {
            return Optional.empty();
        }
        Duration wait;
        try {
            wait = Duration.ofSeconds(Long.parseLong(s));
        } catch (NumberFormatException e) {
            try {
                Instant date = ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                wait = Duration.between(now, date);
            } catch (DateTimeParseException e2) {
                return Optional.empty();
            }
        }
        if (wait.isNegative()) {
            wait = Duration.ZERO;
        }
        return Optional.of(wait.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : wait);
    }

    /** Uninterruptible-looking sleep: restores the interrupt flag instead of throwing. */
    public static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
