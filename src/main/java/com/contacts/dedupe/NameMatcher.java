package com.contacts.dedupe;

import java.util.List;

/**
 * Decides whether two written names can plausibly denote the same person.
 *
 * <p>Spanish address books make this harder than English ones: people have two surnames, often
 * only one of them is recorded, the order is inconsistent ("García López, María" vs
 * "María García López"), and first names get shortened ("Javier" -> "Javi", "J.").
 *
 * <p>The predicate is deliberately conservative. Two tokens are compatible when they are equal,
 * when one is an initial matching the other's first letter, or when one is a short form (prefix)
 * of the other. On top of that we demand:
 * <ul>
 *   <li>at least one <em>exact</em> token match — otherwise "J. R." matches half the book;</li>
 *   <li>every token of the shorter name to be consumed by a distinct token of the longer one —
 *       so extra surnames are tolerated but contradictory ones are not.</li>
 * </ul>
 */
public final class NameMatcher {

    /** Shortest prefix accepted as a nickname ("javi" of "javier"). */
    static final int MIN_NICKNAME_PREFIX = 3;

    private NameMatcher() {
    }

    /** Exact match on the order-insensitive key: same tokens, possibly reordered or re-punctuated. */
    public static boolean sameNameKey(NormalizedContact a, NormalizedContact b) {
        return a.hasName() && b.hasName() && a.nameKey().equals(b.nameKey());
    }

    /**
     * True when one name is a compatible abbreviation/extension of the other.
     * Returns {@code false} for identical keys' trivial case too — it simply also covers it.
     */
    public static boolean compatible(NormalizedContact a, NormalizedContact b) {
        List<String> shorter = a.nameTokens();
        List<String> longer = b.nameTokens();
        if (shorter.isEmpty() || longer.isEmpty()) {
            return false;
        }
        if (shorter.size() > longer.size()) {
            List<String> swap = shorter;
            shorter = longer;
            longer = swap;
        }
        // Names of a single token are too weak to match on: "Maria" is not evidence.
        if (shorter.size() < 2) {
            return false;
        }

        boolean[] takenInLonger = new boolean[longer.size()];
        boolean[] matchedInShorter = new boolean[shorter.size()];
        int exactMatches = 0;
        // Exact pass first, so an exact pair is never stolen by a looser candidate.
        for (int s = 0; s < shorter.size(); s++) {
            int at = indexOfUnused(longer, takenInLonger, shorter.get(s), MatchKind.EXACT);
            if (at >= 0) {
                takenInLonger[at] = true;
                matchedInShorter[s] = true;
                exactMatches++;
            }
        }
        if (exactMatches == 0) {
            return false;
        }
        int matched = exactMatches;
        for (int s = 0; s < shorter.size(); s++) {
            if (matchedInShorter[s]) {
                continue;
            }
            int at = indexOfUnused(longer, takenInLonger, shorter.get(s), MatchKind.LOOSE);
            if (at >= 0) {
                takenInLonger[at] = true;
                matched++;
            }
        }
        return matched == shorter.size();
    }

    private enum MatchKind { EXACT, LOOSE }

    private static int indexOfUnused(List<String> tokens, boolean[] used, String token, MatchKind kind) {
        for (int i = 0; i < tokens.size(); i++) {
            if (used[i]) {
                continue;
            }
            String candidate = tokens.get(i);
            boolean hit = kind == MatchKind.EXACT
                    ? candidate.equals(token)
                    : looselyCompatible(candidate, token);
            if (hit) {
                return i;
            }
        }
        return -1;
    }

    /** Initial-vs-name, or nickname-vs-name. Never used without an exact match elsewhere. */
    static boolean looselyCompatible(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        if (a.length() == 1 || b.length() == 1) {
            return a.charAt(0) == b.charAt(0);
        }
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        return shorter.length() >= MIN_NICKNAME_PREFIX && longer.startsWith(shorter);
    }
}
