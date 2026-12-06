package com.contacts.dedupe;

import java.util.List;

/**
 * A set of rows judged to be the same person, with the evidence that linked them.
 *
 * @param members  the rows, in input order; always at least two
 * @param evidence the matches that built the group (a spanning set, not every possible pair)
 */
public record DuplicateGroup(List<Contact> members, List<Match> evidence) {

    public DuplicateGroup {
        if (members.size() < 2) {
            throw new IllegalArgumentException("a duplicate group needs at least two members");
        }
        members = List.copyOf(members);
        evidence = List.copyOf(evidence);
    }

    /** The row we would keep: the most complete one, ties broken by input order. */
    public Contact primary() {
        Contact best = members.get(0);
        int bestScore = completeness(best);
        for (Contact candidate : members) {
            int score = completeness(candidate);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    /** The strongest rule that fired inside this group ({@code Confidence} is declared strongest first). */
    public MatchRule.Confidence confidence() {
        MatchRule.Confidence best = MatchRule.Confidence.REVIEW;
        for (Match match : evidence) {
            if (match.confidence().ordinal() < best.ordinal()) {
                best = match.confidence();
            }
        }
        return best;
    }

    private static int completeness(Contact contact) {
        int score = 0;
        if (!Normalizer.nameText(contact.name()).isEmpty()) {
            score += 2;
        }
        if (!Normalizer.email(contact.email()).isEmpty()) {
            score += 2;
        }
        if (Normalizer.isUsablePhone(Normalizer.phone(contact.phone()))) {
            score += 2;
        }
        if (!Normalizer.city(contact.city()).isEmpty()) {
            score++;
        }
        // Prefer the longer, more specific name when everything else ties.
        score += Math.min(Normalizer.nameTokens(contact.name()).size(), 4);
        return score;
    }
}
