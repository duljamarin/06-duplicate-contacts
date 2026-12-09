package com.contacts.dedupe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Collects what the rules find during one run and turns it into a verdict.
 *
 * <p>Two buckets, and the difference between them is the whole safety model: an auto-merging match
 * is unioned into a cluster, a review match is only remembered. A review match must never be
 * unioned, because union-find computes a transitive closure — one weak link would chain two real
 * people together ("Pérez family landline" plus "Pérez name" would collapse a whole city).
 */
final class MatchLedger {

    /** A recorded link: the evidence plus the indices union-find needs. */
    private record Link(int leftIndex, int rightIndex, Match match) {
    }

    /** Identifies one reported pair under one rule, for de-duplicating suggestions. */
    private record PairUnderRule(long pair, NameMatcher.MatchRule rule) {
    }

    private final NormalizedContact[] rows;
    private final DedupeConfig config;
    private final DisjointSet clusters;
    private final List<Link> merged = new ArrayList<>();
    private final List<Link> toReview = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    MatchLedger(NormalizedContact[] rows, DedupeConfig config) {
        this.rows = rows;
        this.config = config;
        this.clusters = new DisjointSet(rows.length);
    }

    NormalizedContact row(int index) {
        return rows[index];
    }

    /**
     * Whether a rule may report under this constant. A rule that chooses between constants from the
     * data (a mobile versus a landline) has to ask per match, not once up front.
     */
    boolean isEnabled(NameMatcher.MatchRule rule) {
        return config.isEnabled(rule);
    }

    /**
     * Applies a rule's verdict: merge now, or set aside for a human. The confidence comes from the
     * rule, except that a pair carrying neither e-mail nor phone is downgraded when
     * {@link DedupeConfig#requireIdentifierForNameAndCity()} is on — name and city alone are then
     * not accepted as proof.
     */
    void record(NormalizedContact a, NormalizedContact b, NameMatcher.MatchRule rule, String evidence) {
        Match match = Match.of(a.raw(), b.raw(), rule, evidence);
        boolean unproven = config.requireIdentifierForNameAndCity()
                && a.lacksIdentifier() && b.lacksIdentifier();
        if (rule.autoMerges() && !unproven) {
            clusters.union(a.index(), b.index());
            // The evidence is kept even when the rows were already clustered: a reviewer wants
            // every reason a group exists, not just the one that happened to fire first.
            merged.add(new Link(a.index(), b.index(), match));
        } else {
            toReview.add(new Link(a.index(), b.index(), unproven
                    ? match.downgradedToReview("no e-mail or phone to confirm identity")
                    : match));
        }
    }

    /** Safety valve for the pairwise rules: an oversized block is skipped and reported. */
    boolean tooLarge(IntArrayList block, String blockKind) {
        if (block.size() <= config.maxBlockSize()) {
            return false;
        }
        warnings.add("skipped a " + blockKind + " block of " + block.size()
                + " rows (limit " + config.maxBlockSize() + ")");
        return true;
    }

    void warn(String warning) {
        warnings.add(warning);
    }

    List<String> warnings() {
        return warnings;
    }

    /**
     * The merged clusters, largest first, ties by the first member's id so output is deterministic.
     *
     * <p>Rows are bucketed by union-find root through an {@code int[]} rather than a map keyed by
     * the root, so assembling 100 000 groups does not box 200 000 row indices.
     */
    List<DuplicateGroup> groups() {
        int[] groupIndexByRoot = new int[rows.length];
        Arrays.fill(groupIndexByRoot, -1);
        List<List<Contact>> membersPerGroup = new ArrayList<>();
        List<NormalizedContact> primaryPerGroup = new ArrayList<>();

        for (NormalizedContact row : rows) {
            if (clusters.componentSize(row.index()) < 2) {
                continue;
            }
            int root = clusters.find(row.index());
            int group = groupIndexByRoot[root];
            if (group < 0) {
                group = membersPerGroup.size();
                groupIndexByRoot[root] = group;
                membersPerGroup.add(new ArrayList<>());
                primaryPerGroup.add(row);
            } else if (row.completeness() > primaryPerGroup.get(group).completeness()) {
                // Rows arrive in input order and the comparison is strict, so the earliest of
                // equally complete rows wins.
                primaryPerGroup.set(group, row);
            }
            membersPerGroup.get(group).add(row.raw());
        }
        if (membersPerGroup.isEmpty()) {
            return List.of();
        }

        List<List<Match>> evidencePerGroup = new ArrayList<>(membersPerGroup.size());
        for (int i = 0; i < membersPerGroup.size(); i++) {
            evidencePerGroup.add(new ArrayList<>());
        }
        for (Link link : merged) {
            evidencePerGroup.get(groupIndexByRoot[clusters.find(link.leftIndex())])
                    .add(link.match());
        }

        List<DuplicateGroup> groups = new ArrayList<>(membersPerGroup.size());
        for (int i = 0; i < membersPerGroup.size(); i++) {
            groups.add(new DuplicateGroup(membersPerGroup.get(i),
                    primaryPerGroup.get(i).raw(),
                    evidencePerGroup.get(i)));
        }
        groups.sort(Comparator.<DuplicateGroup>comparingInt(g -> -g.members().size())
                .thenComparing(g -> g.members().get(0).id()));
        return groups;
    }

    /**
     * Suggestions worth a human's time: drop pairs a stronger rule merged anyway — there is nothing
     * left to decide — and collapse repeats of the same pair under the same rule.
     */
    List<Match> suggestions() {
        List<Match> result = new ArrayList<>(toReview.size());
        Set<PairUnderRule> seen = new HashSet<>();
        for (Link link : toReview) {
            if (clusters.connected(link.leftIndex(), link.rightIndex())) {
                continue;
            }
            Match match = link.match();
            if (seen.add(new PairUnderRule(pairKey(link.leftIndex(), link.rightIndex()),
                    match.rule()))) {
                result.add(match);
            }
        }
        return result;
    }

    private static long pairKey(int a, int b) {
        return ((long) Math.min(a, b) << 32) | (Math.max(a, b) & 0xFFFFFFFFL);
    }
}
