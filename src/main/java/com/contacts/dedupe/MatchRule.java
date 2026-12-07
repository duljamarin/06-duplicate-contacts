package com.contacts.dedupe;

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
