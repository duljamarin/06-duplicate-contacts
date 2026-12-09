package com.contacts.dedupe;

import java.util.List;
import java.util.Set;

/**
 * One way of deciding that two rows describe the same person.
 *
 * <p>A rule blocks the rows by a key it derives itself, then reports what it finds to the
 * {@link MatchLedger}; whether a report merges or only goes to review is decided by the
 * {@link NameMatcher.MatchRule} it reports under, never by the rule object. Adding a rule therefore means
 * adding an implementation and listing it in {@link DuplicateFinder}, with no change to the
 * clustering, reporting or configuration code.
 */
interface DuplicateRule {

    /**
     * The {@link NameMatcher.MatchRule} constants this rule can report under. {@link DuplicateFinder} skips the
     * rule entirely when the configuration enables none of them, and a rule that can report under
     * more than one constant re-checks per match.
     */
    Set<NameMatcher.MatchRule> reportsUnder();

    void findMatches(NormalizedContact[] rows, MatchLedger ledger);

    /**
     * Every rule, in application order: strongest evidence first, so that a cluster is built by the
     * rules that prove identity before the weaker ones get a chance to describe it.
     */
    static List<DuplicateRule> inStrengthOrder() {
        return List.of(new ExactAllFieldsRule(),
                new SameEmailRule(),
                new SamePhoneAndCityRule(),
                new SameNameAndCityRule(),
                new CompatibleNameRule());
    }
}
