package com.contacts.dedupe;

import java.util.Set;

/**
 * Rules C and F: the same phone number in the same city.
 *
 * <p>Neither merges, but which of the two constants reports the pair is the most useful thing a
 * reviewer can be told, so the kind of line is resolved here rather than left to the report. A
 * number that the configured numbering plan cannot classify is treated as the weaker case.
 */
final class SamePhoneAndCityRule implements DuplicateRule {

    @Override
    public Set<NameMatcher.MatchRule> reportsUnder() {
        return Set.of(NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, NameMatcher.MatchRule.SHARED_FIXED_LINE);
    }

    @Override
    public void findMatches(NormalizedContact[] rows, MatchLedger ledger) {
        for (IntArrayList block : Blocks.by(rows, row -> row.hasUsablePhone() && row.hasCity()
                ? Blocks.key(row.phone(), row.city())
                : null)) {
            NormalizedContact anchor = ledger.row(block.get(0));
            // Every row in the block carries the same normalized number, so they all classify the
            // same way and the anchor decides for the block.
            NameMatcher.MatchRule rule = ruleFor(anchor);
            if (!ledger.isEnabled(rule)) {
                continue;
            }
            String evidence = "phone=" + anchor.phone() + ", city=\"" + anchor.city() + "\"";
            for (int i = 1; i < block.size(); i++) {
                ledger.record(anchor, ledger.row(block.get(i)), rule, evidence);
            }
        }
    }

    private static NameMatcher.MatchRule ruleFor(NormalizedContact row) {
        return row.phoneClass() == Normalizer.PhoneClass.MOBILE
                ? NameMatcher.MatchRule.SAME_MOBILE_AND_CITY
                : NameMatcher.MatchRule.SHARED_FIXED_LINE;
    }
}
