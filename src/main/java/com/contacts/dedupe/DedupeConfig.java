package com.contacts.dedupe;

import java.util.EnumSet;
import java.util.Set;

/**
 * Which rules run, and the knobs that trade recall against precision.
 *
 * @param enabledRules rules to apply
 * @param maxBlockSize  safety valve for the pairwise rules: a block bigger than this is skipped and
 *                      reported as a warning. Without it, one pathological key (10 000 rows named
 *                      "cliente" in Madrid) would turn a linear run into a quadratic one.
 * @param requireIdentifierForNameAndCity when true, rule A will not merge two rows whose e-mail
 *                      <em>and</em> phone are both blank — name + city alone is downgraded to a
 *                      review suggestion. The task specifies {@code false} (blank matches blank),
 *                      but in a real CRM this flag is usually worth turning on: it closes the last
 *                      path by which a bare name and city can still merge automatically.
 */
public record DedupeConfig(Set<NameMatcher.MatchRule> enabledRules,
                           int maxBlockSize,
                           boolean requireIdentifierForNameAndCity) {

    public static final int DEFAULT_MAX_BLOCK_SIZE = 500;

    public DedupeConfig {
        // Not EnumSet.copyOf, which rejects an empty collection: disabling every rule is a legal
        // configuration that simply finds nothing.
        EnumSet<NameMatcher.MatchRule> copy = EnumSet.noneOf(NameMatcher.MatchRule.class);
        copy.addAll(enabledRules);
        enabledRules = copy;
        if (maxBlockSize < 2) {
            throw new IllegalArgumentException("maxBlockSize must be >= 2");
        }
    }

    /** All rules, spec-compliant blank handling. */
    public static DedupeConfig defaults() {
        return new DedupeConfig(EnumSet.allOf(NameMatcher.MatchRule.class), DEFAULT_MAX_BLOCK_SIZE, false);
    }

    /** Only the required rule A — useful to show the mandated behaviour in isolation. */
    public static DedupeConfig exactOnly() {
        return new DedupeConfig(EnumSet.of(NameMatcher.MatchRule.EXACT_ALL_FIELDS),
                DEFAULT_MAX_BLOCK_SIZE, false);
    }

    public static DedupeConfig only(NameMatcher.MatchRule... rules) {
        return new DedupeConfig(Set.of(rules), DEFAULT_MAX_BLOCK_SIZE, false);
    }

    public DedupeConfig withRequireIdentifierForNameAndCity(boolean value) {
        return new DedupeConfig(enabledRules, maxBlockSize, value);
    }

    public DedupeConfig withMaxBlockSize(int value) {
        return new DedupeConfig(enabledRules, value, requireIdentifierForNameAndCity);
    }

    public boolean isEnabled(NameMatcher.MatchRule rule) {
        return enabledRules.contains(rule);
    }
}
