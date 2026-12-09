package com.contacts.dedupe;

import java.util.List;

/**
 * A set of rows judged to be the same person, with the evidence that linked them.
 *
 * <p>A pure value: the primary is chosen by {@link MatchLedger} while the normalized rows are still
 * at hand, so reading a group never re-normalizes anything.
 *
 * @param members  the rows, in input order; always at least two
 * @param primary  the row to keep — the most complete one, ties broken by input order
 * @param evidence the matches that built the group (a spanning set, not every possible pair)
 */
public record DuplicateGroup(List<Contact> members, Contact primary, List<Match> evidence) {

    public DuplicateGroup {
        if (members.size() < 2) {
            throw new IllegalArgumentException("a duplicate group needs at least two members");
        }
        members = List.copyOf(members);
        evidence = List.copyOf(evidence);
        if (!members.contains(primary)) {
            throw new IllegalArgumentException("the primary must be one of the members");
        }
    }

    /** The strongest rule that fired inside this group ({@code Confidence} is declared strongest first). */
    public NameMatcher.MatchRule.Confidence confidence() {
        NameMatcher.MatchRule.Confidence best = NameMatcher.MatchRule.Confidence.REVIEW;
        for (Match match : evidence) {
            if (match.confidence().ordinal() < best.ordinal()) {
                best = match.confidence();
            }
        }
        return best;
    }
}
