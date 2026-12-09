package com.contacts.dedupe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Blocking: the step that keeps the matcher out of O(n^2).
 *
 * <p>Instead of comparing every pair, a rule derives one key per row and only rows landing in the
 * same bucket are considered. For an equality rule that is the whole comparison, so the rule costs
 * one hash per row; for the one fuzzy rule it bounds the pairwise work to within a bucket.
 */
final class Blocks {

    /**
     * Separator for composite keys. U+0001 is not produced by any normalizer in this package, so
     * {@code key("ab", "c")} cannot collide with {@code key("a", "bc")}.
     */
    private static final char KEY_SEPARATOR = '';

    private Blocks() {
    }

    /**
     * Buckets of two or more rows sharing a key. A row whose key is {@code null} or empty is left
     * out, which is how a rule declines to consider rows it has no evidence for.
     */
    static List<IntArrayList> by(NormalizedContact[] rows,
                                 Function<NormalizedContact, String> keyFn) {
        Map<String, IntArrayList> buckets = new HashMap<>(Math.max(16, rows.length));
        for (NormalizedContact row : rows) {
            String key = keyFn.apply(row);
            if (key != null && !key.isEmpty()) {
                buckets.computeIfAbsent(key, k -> new IntArrayList()).add(row.index());
            }
        }
        List<IntArrayList> candidates = new ArrayList<>();
        for (IntArrayList bucket : buckets.values()) {
            if (bucket.size() >= 2) {
                candidates.add(bucket);
            }
        }
        return candidates;
    }

    static String key(String first, String second) {
        return first + KEY_SEPARATOR + second;
    }

    static String key(String first, String second, String third, String fourth) {
        return first + KEY_SEPARATOR + second + KEY_SEPARATOR + third + KEY_SEPARATOR + fourth;
    }
}
