package com.contacts.dedupe;

import java.util.Set;

/**
 * Rule B: the same canonical e-mail address. One mailbox belongs to one person, which is why this
 * outranks disagreement in every other field, including the city.
 */
final class SameEmailRule implements DuplicateRule {

    @Override
    public Set<NameMatcher.MatchRule> reportsUnder() {
        return Set.of(NameMatcher.MatchRule.SAME_EMAIL);
    }

    @Override
    public void findMatches(NormalizedContact[] rows, MatchLedger ledger) {
        for (IntArrayList block : Blocks.by(rows,
                row -> row.hasEmail() ? row.emailCanonical() : null)) {
            NormalizedContact anchor = ledger.row(block.get(0));
            String evidence = "email=" + anchor.emailCanonical();
            for (int i = 1; i < block.size(); i++) {
                ledger.record(anchor, ledger.row(block.get(i)), NameMatcher.MatchRule.SAME_EMAIL, evidence);
            }
        }
    }
}
