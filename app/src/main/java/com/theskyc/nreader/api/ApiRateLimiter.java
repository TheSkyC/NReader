// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;

/** In-process, atomic reservations for all rate-limit scopes of an API operation. */
public final class ApiRateLimiter {
    public interface Clock {
        long elapsedMillis();
        long wallMillis();
    }

    public static final class Rule {
        final String key;
        final int limit;
        final long windowMillis;

        public Rule(String key, int limit, long windowMillis) {
            this.key = Objects.requireNonNull(key);
            if (key.isEmpty() || limit < 1 || windowMillis < 1)
                throw new IllegalArgumentException("Invalid rate limit rule");
            this.limit = limit;
            this.windowMillis = windowMillis;
        }
    }

    private static final class Bucket {
        final ArrayDeque<Long> sent = new ArrayDeque<>();
        long blockedUntil;
        long windowMillis;
    }

    private final Clock clock;
    private final boolean conservativeStartup;
    private final long startedAt;
    private final Map<String, Bucket> buckets = new HashMap<>();

    public ApiRateLimiter(Clock clock) {
        this(clock, false);
    }

    public ApiRateLimiter(Clock clock, boolean conservativeStartup) {
        this.clock = Objects.requireNonNull(clock);
        this.conservativeStartup = conservativeStartup;
        this.startedAt = clock.elapsedMillis();
    }

    /** Returns zero after reserving every rule, or the delay until another attempt. */
    public synchronized long tryAcquire(List<Rule> rules) {
        validateRules(rules);
        long now = clock.elapsedMillis();
        long wait = remainingWait(rules, now);
        if (wait > 0) return wait;
        for (Rule rule : rules) bucket(rule).sent.addLast(now);
        return 0;
    }

    private long remainingWait(List<Rule> rules, long now) {
        long wait = 0;
        for (Rule rule : rules) {
            Bucket bucket = bucket(rule);
            prune(bucket, now);
            wait = Math.max(wait, remaining(bucket.blockedUntil, now));
            wait = Math.max(wait, windowWait(bucket, rule.limit, now));
            if (conservativeStartup) {
                long startupRemaining = remaining(saturatedAdd(startedAt, rule.windowMillis), now);
                int startupLimit = Math.max(1, rule.limit / 2);
                wait = Math.max(wait, Math.min(startupRemaining, windowWait(bucket, startupLimit, now)));
            }
        }
        return wait;
    }

    private static long windowWait(Bucket bucket, int limit, long now) {
        if (bucket.sent.size() < limit) return 0;
        int index = bucket.sent.size() - limit;
        for (long sent : bucket.sent) {
            if (index-- == 0) return remaining(saturatedAdd(sent, bucket.windowMillis), now);
        }
        throw new IllegalStateException("Invalid rate limit history");
    }

    /** Applies the server's wait to every possible scope without shortening an existing wait. */
    public synchronized long onRateLimited(List<Rule> rules, String retryAfter) {
        validateRules(rules);
        long delay = parseRetryAfter(retryAfter, clock.wallMillis());
        if (delay < 0) {
            delay = 0;
            for (Rule rule : rules) delay = Math.max(delay, rule.windowMillis);
        }
        delay = Math.max(1000, delay);
        long now = clock.elapsedMillis();
        long until = saturatedAdd(now, delay);
        for (Rule rule : rules) {
            Bucket bucket = bucket(rule);
            bucket.blockedUntil = Math.max(bucket.blockedUntil, until);
        }
        return remainingWait(rules, now);
    }

    /** Returns the remaining process-wide cooldown for a server-authoritative operation. */
    public synchronized long cooldownRemaining(String key) {
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("Invalid cooldown key");
        Bucket bucket = buckets.get(key);
        return bucket == null ? 0 : remaining(bucket.blockedUntil, clock.elapsedMillis());
    }

    /** Records a server cooldown without inventing a local quota or principal scope. */
    public synchronized long onServerRateLimited(String key, String retryAfter, long fallbackWindowMillis) {
        if (key == null || key.isEmpty() || fallbackWindowMillis < 1)
            throw new IllegalArgumentException("Invalid server cooldown");
        long delay = parseRetryAfter(retryAfter, clock.wallMillis());
        if (delay < 0) delay = fallbackWindowMillis;
        delay = Math.max(1000, delay);
        long now = clock.elapsedMillis();
        Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket());
        if (bucket.windowMillis == 0) bucket.windowMillis = fallbackWindowMillis;
        bucket.blockedUntil = Math.max(bucket.blockedUntil, saturatedAdd(now, delay));
        return remaining(bucket.blockedUntil, now);
    }

    private static void validateRules(List<Rule> rules) {
        if (rules.isEmpty()) throw new IllegalArgumentException("No rate limit rules");
        HashSet<String> keys = new HashSet<>();
        for (Rule rule : rules) {
            if (!keys.add(rule.key)) throw new IllegalArgumentException("Duplicate rate limit scope");
        }
    }

    private Bucket bucket(Rule rule) {
        Bucket bucket = buckets.computeIfAbsent(rule.key, ignored -> new Bucket());
        if (bucket.windowMillis != 0 && bucket.windowMillis != rule.windowMillis)
            throw new IllegalArgumentException("Inconsistent rate limit window");
        bucket.windowMillis = rule.windowMillis;
        return bucket;
    }

    private static void prune(Bucket bucket, long now) {
        while (!bucket.sent.isEmpty()
            && remaining(saturatedAdd(bucket.sent.peekFirst(), bucket.windowMillis), now) == 0)
            bucket.sent.removeFirst();
    }

    public static long parseRetryAfter(String value, long wallMillis) {
        if (value == null || value.trim().isEmpty()) return -1;
        String trimmed = value.trim();
        if (trimmed.matches("[0-9]+")) {
            try {
                long seconds = Long.parseLong(trimmed);
                return seconds > Long.MAX_VALUE / 1000 ? Long.MAX_VALUE : seconds * 1000;
            } catch (NumberFormatException exception) {
                return Long.MAX_VALUE;
            }
        }
        try {
            long date = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli();
            return date < wallMillis ? -1 : remaining(date, wallMillis);
        } catch (DateTimeParseException | ArithmeticException exception) {
            long date = parseLegacyHttpDate(trimmed, wallMillis,
                "EEEE, dd-MMM-yy HH:mm:ss zzz", true);
            if (date < 0) date = parseLegacyHttpDate(trimmed, wallMillis,
                "EEE MMM d HH:mm:ss yyyy", false);
            return date < 0 || date < wallMillis ? -1 : remaining(date, wallMillis);
        }
    }

    private static long parseLegacyHttpDate(String value, long wallMillis, String pattern,
                                            boolean reducedYear) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone("GMT"));
        if (reducedYear) {
            long pivot = java.time.Instant.ofEpochMilli(wallMillis).atZone(java.time.ZoneOffset.UTC)
                .minusYears(50).toLocalDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
            format.set2DigitYearStart(new Date(pivot));
        }
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(value, position);
        return parsed != null && position.getIndex() == value.length() ? parsed.getTime() : -1;
    }

    private static long remaining(long deadline, long now) {
        if (deadline <= now) return 0;
        long difference = deadline - now;
        return difference < 0 ? Long.MAX_VALUE : difference;
    }

    private static long saturatedAdd(long value, long increment) {
        return value > Long.MAX_VALUE - increment ? Long.MAX_VALUE : value + increment;
    }
}
