package com.contacts.dedupe;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Rule E: a compatible name — an initial, a nickname or an extra surname — in the same city.
 *
 * <p>The only rule that is not an equality, so the only one that really compares pairs. Rows are
 * blocked by (city, name token), which is <em>lossless</em> rather than a heuristic shortcut: two
 * names can only be compatible if they share at least one whole token, because
 * {@link NameMatcher#compatible} requires an exact token match. No pair the matcher would accept is
 * discarded by the blocking.
 */
final class CompatibleNameRule implements DuplicateRule {

    /** A single initial carries no information and would inflate every block, so it is not indexed. */
    private static final int MIN_INDEXED_TOKEN_LENGTH = 2;

    private record CityToken(String city, String token) {
    }

    @Override
    public Set<NameMatcher.MatchRule> reportsUnder() {
        return Set.of(NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY);
    }

    @Override
    public void findMatches(NormalizedContact[] rows, MatchLedger ledger) {
        for (Map.Entry<CityToken, IntArrayList> block : blockByCityAndToken(rows).entrySet()) {
            IntArrayList members = block.getValue();
            if (members.size() < 2 || ledger.tooLarge(members, "name-token")) {
                continue;
            }
            String token = block.getKey().token();
            for (int i = 0; i < members.size(); i++) {
                for (int j = i + 1; j < members.size(); j++) {
                    NormalizedContact a = ledger.row(members.get(i));
                    NormalizedContact b = ledger.row(members.get(j));
                    if (shouldReport(a, b, token)) {
                        ledger.record(a, b, NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY, evidenceFor(a, b));
                    }
                }
            }
        }
    }

    private static Map<CityToken, IntArrayList> blockByCityAndToken(NormalizedContact[] rows) {
        Map<CityToken, IntArrayList> blocks = new HashMap<>();
        for (NormalizedContact row : rows) {
            if (!row.hasName() || !row.hasCity()) {
                continue;
            }
            for (String token : row.nameTokens()) {
                if (token.length() >= MIN_INDEXED_TOKEN_LENGTH) {
                    blocks.computeIfAbsent(new CityToken(row.city(), token),
                            k -> new IntArrayList()).add(row.index());
                }
            }
        }
        return blocks;
    }

    /**
     * A row is indexed once per name token, so a pair sharing several tokens is reachable from
     * several blocks. Rather than remembering every pair already emitted — a set that would grow
     * with the input — the pair is reported only from the block of the first token the two share,
     * which is decided from the two rows alone.
     */
    private static boolean shouldReport(NormalizedContact a, NormalizedContact b, String token) {
        if (a.nameKey().equals(b.nameKey())) {
            return false; // identical names are rule D/G territory
        }
        return token.equals(firstSharedToken(a, b)) && NameMatcher.compatible(a, b);
    }

    /** The lowest-ordered token present in both names, ignoring tokens too short to be indexed. */
    private static String firstSharedToken(NormalizedContact a, NormalizedContact b) {
        String first = null;
        for (String token : a.nameTokens()) {
            boolean couldBeLower = first == null || token.compareTo(first) < 0;
            if (couldBeLower
                    && token.length() >= MIN_INDEXED_TOKEN_LENGTH
                    && b.nameTokens().contains(token)) {
                first = token;
            }
        }
        return first;
    }

    private static String evidenceFor(NormalizedContact a, NormalizedContact b) {
        return "\"" + a.name() + "\" ~ \"" + b.name() + "\" in \"" + a.city() + "\"";
    }
}
