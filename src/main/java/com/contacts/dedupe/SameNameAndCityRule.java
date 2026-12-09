package com.contacts.dedupe;

import java.util.Set;

/**
 * Rules D and G: the same name (order-insensitive) and the same city.
 *
 * <p>Neither merges. A contradicting identifier does not change that, only which constant reports
 * the pair, and therefore what the reviewer is shown: "same name and city" or "same name and city
 * but contradicting e-mail/phone".
 */
final class SameNameAndCityRule implements DuplicateRule {

    @Override
    public Set<NameMatcher.MatchRule> reportsUnder() {
        return Set.of(NameMatcher.MatchRule.SAME_NAME_AND_CITY, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS);
    }

    @Override
    public void findMatches(NormalizedContact[] rows, MatchLedger ledger) {
        for (IntArrayList block : Blocks.by(rows, row -> row.hasName() && row.hasCity()
                ? Blocks.key(row.nameKey(), row.city())
                : null)) {
            if (ledger.tooLarge(block, "name+city")) {
                continue;
            }
            // A block here holds rows with an identical full name and city, so it is normally tiny
            // and the pairwise scan is what buys per-pair conflict detection.
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    report(ledger, ledger.row(block.get(i)), ledger.row(block.get(j)));
                }
            }
        }
    }

    private static void report(MatchLedger ledger, NormalizedContact a, NormalizedContact b) {
        boolean emailConflict = a.emailConflictsWith(b);
        boolean conflict = emailConflict || a.mobileConflictsWith(b);
        NameMatcher.MatchRule rule = conflict
                ? NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS
                : NameMatcher.MatchRule.SAME_NAME_AND_CITY;
        if (!ledger.isEnabled(rule)) {
            return;
        }
        String evidence = "name=\"" + a.nameKey() + "\", city=\"" + a.city() + "\""
                + (conflict ? ", " + conflictDetail(a, b, emailConflict) : "");
        ledger.record(a, b, rule, evidence);
    }

    private static String conflictDetail(NormalizedContact a, NormalizedContact b,
                                         boolean emailConflict) {
        return emailConflict
                ? "different e-mails " + a.emailCanonical() + " vs " + b.emailCanonical()
                : "different mobiles " + a.phone() + " vs " + b.phone();
    }
}
