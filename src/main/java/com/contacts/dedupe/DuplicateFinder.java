package com.contacts.dedupe;

import java.util.List;

/**
 * Finds contacts that are the same person written differently.
 *
 * <h2>How it works</h2>
 * <ol>
 *   <li><b>Normalize once.</b> Each row becomes a {@link NormalizedContact} with every comparison
 *       key precomputed, so no rule normalizes inside a loop.</li>
 *   <li><b>Block, then compare.</b> Each {@link DuplicateRule} derives a key per row and only rows
 *       in the same bucket are considered — see {@link Blocks}. For the equality rules that is pure
 *       hashing and no comparison at all.</li>
 *   <li><b>Record, then cluster.</b> Rules report to a {@link MatchLedger}, which unions the
 *       auto-merging matches and keeps the rest aside for a human.</li>
 * </ol>
 *
 * <p>Cost is O(n) per rule rather than the naive O(n^2).
 * {@link DedupeConfig#maxBlockSize()} bounds the two pairwise rules so that a degenerate key cannot
 * reintroduce quadratic behaviour.
 *
 * <p>Instances are immutable and reusable; {@link #find(List)} allocates everything it needs.
 */
public final class DuplicateFinder {

    private final DedupeConfig config;
    private final List<DuplicateRule> rules;

    public DuplicateFinder() {
        this(DedupeConfig.defaults());
    }

    public DuplicateFinder(DedupeConfig config) {
        this.config = config;
        this.rules = DuplicateRule.inStrengthOrder().stream()
                .filter(this::isAnyRuleEnabled)
                .toList();
    }

    public DedupeResult find(List<Contact> contacts) {
        long startedAt = System.nanoTime();

        NormalizedContact[] rows = new NormalizedContact[contacts.size()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = NormalizedContact.of(i, contacts.get(i));
        }

        MatchLedger ledger = new MatchLedger(rows, config);
        for (DuplicateRule rule : rules) {
            rule.findMatches(rows, ledger);
        }
        reportDataQuality(rows, ledger);

        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
        return new DedupeResult(rows.length, ledger.groups(), ledger.suggestions(),
                ledger.warnings(), elapsedMillis);
    }

    private boolean isAnyRuleEnabled(DuplicateRule rule) {
        return rule.reportsUnder().stream().anyMatch(config::isEnabled);
    }

    /** Counts the rows the rules could not use, so a silent non-match is visible in the report. */
    private static void reportDataQuality(NormalizedContact[] rows, MatchLedger ledger) {
        int noName = 0;
        int noCity = 0;
        int unusablePhone = 0;
        for (NormalizedContact row : rows) {
            if (!row.hasName()) {
                noName++;
            }
            if (!row.hasCity()) {
                noCity++;
            }
            if (!row.phone().isEmpty() && !row.hasUsablePhone()) {
                unusablePhone++;
            }
        }
        if (noName > 0) {
            ledger.warn(noName + " row(s) have no name and are never matched (by design).");
        }
        if (noCity > 0) {
            ledger.warn(noCity + " row(s) have no city; only the e-mail rule can match them.");
        }
        if (unusablePhone > 0) {
            ledger.warn(unusablePhone + " row(s) have a phone that is not "
                    + Normalizer.NATIONAL_NUMBER_LENGTH + " digits; ignored for phone matching.");
        }
    }
}
