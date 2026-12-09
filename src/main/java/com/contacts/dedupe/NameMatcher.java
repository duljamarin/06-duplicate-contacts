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

    /** True when one name is a compatible abbreviation or extension of the other. */
    public static boolean compatible(NormalizedContact a, NormalizedContact b) {
        return compatible(a.nameTokens(), b.nameTokens());
    }

    /** Token-level entry point, so the rule can be unit-tested without building contacts. */
    static boolean compatible(List<String> left, List<String> right) {
        List<String> shorter = left;
        List<String> longer = right;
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

    /**
     * The rules the engine applies, in decreasing strength.
     *
     * <p>{@link Confidence#CERTAIN} and {@link Confidence#STRONG} edges are merged automatically.
     * {@link Confidence#REVIEW} edges are reported as suggestions and never merged: a weak edge would
     * otherwise chain unrelated people together through union-find ("Pérez family landline" + "Pérez
     * name" would collapse a whole city).
     *
     * <p>Only identity <em>evidence</em> auto-merges here: identical rows, or an agreeing mailbox. A
     * phone number and a name are both things two people can legitimately share, so neither merges on
     * its own, however well the city agrees — a wrong merge mixes two real people's records and is
     * costly to unwind, while a missed one only leaves a duplicate on the review list.
     */
    public enum MatchRule {

        /**
         * Rule A (the required one): name, e-mail, phone and city are all equal after normalization.
         * Blank e-mail/phone are allowed and match blank; a blank name or city disqualifies the row.
         */
        EXACT_ALL_FIELDS("all four fields equal after normalization", Confidence.CERTAIN),

        /**
         * Rule B: same canonical e-mail address. An address is a near-unique identifier — one mailbox
         * belongs to one person — so it outranks every disagreement in the other fields.
         */
        SAME_EMAIL("same e-mail address", Confidence.STRONG),

        /**
         * Rule C: same mobile number and same city. Strong evidence — a mobile is a personal line — but
         * not proof, so it is reported and never merged. A handset is shared inside a family or attached
         * to a role, it is recorded as a proxy number for someone who has none, and it is recycled to a
         * new subscriber once released; all three put two different people on one number in one city,
         * which is exactly what the city check cannot catch.
         */
        SAME_MOBILE_AND_CITY("same mobile number and city", Confidence.REVIEW),

        /**
         * Rule D: same name (order-insensitive) and same city, with no identifier contradicting. The
         * rule that catches rows carrying nothing but a name and a city — and for that same reason it
         * has no identifier to stand on: common names repeat within a city, so a human decides.
         */
        SAME_NAME_AND_CITY("same name and city, no conflicting identifier", Confidence.REVIEW),

        /**
         * Rule E: compatible name (initials/nicknames/extra surname) and same city. Suggestion only —
         * "J. Ruiz" in Madrid is a hint, not proof.
         */
        COMPATIBLE_NAME_AND_CITY("compatible name (initial or nickname) and same city", Confidence.REVIEW),

        /**
         * Rule F: same landline and same city. Shared household/office line: suggestion only. The
         * sample data has exactly this trap (Carlos Pérez and Elena Pérez on +34 91 555 12 34).
         */
        SHARED_FIXED_LINE("same fixed line and city (possibly a shared household/office number)",
                Confidence.REVIEW),

        /**
         * Rule G: same name and city but the e-mails or mobiles disagree. Usually the same person with
         * a work and a personal address, sometimes two namesakes — a human must decide.
         */
        SAME_NAME_CONFLICTING_IDENTIFIERS("same name and city but contradicting e-mail/phone",
                Confidence.REVIEW);

        private final String description;
        private final Confidence confidence;

        MatchRule(String description, Confidence confidence) {
            this.description = description;
            this.confidence = confidence;
        }

        public String description() {
            return description;
        }

        public Confidence confidence() {
            return confidence;
        }

        public boolean autoMerges() {
            return confidence.autoMerges();
        }

        public enum Confidence {
            /** Fields are identical; merging cannot be wrong unless the data itself is. */
            CERTAIN,
            /** A unique identifier agrees; merge automatically. */
            STRONG,
            /** Plausible, needs a human. Never merged. */
            REVIEW;

            public boolean autoMerges() {
                return this != REVIEW;
            }
        }
    }
}
