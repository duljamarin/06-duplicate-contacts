package com.contacts.dedupe;

import java.util.Set;

/**
 * Rule A: name, e-mail, phone and city all equal once normalized.
 *
 * <p>A blank e-mail or phone is legal and matches blank, but a row with a blank name or city is
 * never matched here: treating {@code "" == ""} on a name as agreement would merge every anonymous
 * row in the book into a single person.
 */
final class ExactAllFieldsRule implements DuplicateRule {

    @Override
    public Set<NameMatcher.MatchRule> reportsUnder() {
        return Set.of(NameMatcher.MatchRule.EXACT_ALL_FIELDS);
    }

    @Override
    public void findMatches(NormalizedContact[] rows, MatchLedger ledger) {
        for (IntArrayList block : Blocks.by(rows, ExactAllFieldsRule::blockKey)) {
            NormalizedContact anchor = ledger.row(block.get(0));
            // Every row in the block has identical fields, so the anchor describes all of them.
            String evidence = evidenceFor(anchor);
            for (int i = 1; i < block.size(); i++) {
                ledger.record(anchor, ledger.row(block.get(i)), NameMatcher.MatchRule.EXACT_ALL_FIELDS, evidence);
            }
        }
    }

    private static String blockKey(NormalizedContact row) {
        return row.hasName() && row.hasCity()
                ? Blocks.key(row.name(), row.email(), row.phone(), row.city())
                : null;
    }

    private static String evidenceFor(NormalizedContact row) {
        return "name=\"" + row.name() + "\", city=\"" + row.city() + "\""
                + (row.hasEmail() ? ", email=" + row.email() : ", no e-mail")
                + (row.hasUsablePhone() ? ", phone=" + row.phone() : ", no phone");
    }
}
