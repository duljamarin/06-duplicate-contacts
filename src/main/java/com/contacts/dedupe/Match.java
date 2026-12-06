package com.contacts.dedupe;

/**
 * One piece of evidence: two rows, the rule that linked them, the confidence of this particular
 * link and the value they agreed on.
 *
 * <p>Confidence lives on the match rather than only on the rule because a rule can be downgraded
 * for a specific pair — e.g. rule A fires on two rows that carry nothing but a name and a city.
 */
public record Match(Contact left,
                    Contact right,
                    MatchRule rule,
                    MatchRule.Confidence confidence,
                    String evidence) {

    public static Match of(Contact left, Contact right, MatchRule rule, String evidence) {
        return new Match(left, right, rule, rule.confidence(), evidence);
    }

    public Match downgradedToReview(String reason) {
        return new Match(left, right, rule, MatchRule.Confidence.REVIEW,
                evidence + " (" + reason + ")");
    }

    public boolean autoMerges() {
        return confidence.autoMerges();
    }

    @Override
    public String toString() {
        return "#" + left.id() + " <-> #" + right.id()
                + " [" + confidence + "] " + rule.description()
                + (evidence == null || evidence.isBlank() ? "" : " -> " + evidence);
    }
}
