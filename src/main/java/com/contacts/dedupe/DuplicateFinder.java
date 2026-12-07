package com.contacts.dedupe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Finds contacts that are the same person written differently.
 *
 * <h2>Algorithm</h2>
 * <ol>
 *   <li><b>Normalize once.</b> Each row becomes a {@link NormalizedContact} with every comparison
 *       key precomputed - O(n), paid a single time per row.</li>
 *   <li><b>Block by hashed keys.</b> Instead of comparing all n(n-1)/2 pairs, each rule derives a
 *       key per row (canonical e-mail, phone+city, name+city, ...) and only rows landing in the
 *       same hash bucket are considered. For the equality rules that is pure hashing: O(n) and no
 *       comparison at all. The one fuzzy rule blocks by (city, name token), so its quadratic part
 *       stays inside buckets of a handful of rows.</li>
 *   <li><b>Union-find.</b> Confirmed links are unioned, which gives the transitive closure
 *       (A=B, B=C =&gt; {A,B,C}) in near-constant amortized time per link.</li>
 *   <li><b>Keep the uncertain out.</b> Weak links are collected as suggestions and deliberately
 *       <em>not</em> unioned, so one doubtful link can never chain two real people together.</li>
 * </ol>
 *
 * <p>Total cost: O(n * k) time and memory for k rules (k = 7 here) instead of the naive O(n^2).
 * {@link DedupeConfig#maxBlockSize()} bounds the pairwise passes so a degenerate key cannot
 * reintroduce quadratic behaviour.
 *
 * <p>Instances are stateless and reusable; {@link #find(List)} allocates everything it needs.
 */
public final class DuplicateFinder {

    /** Separator for composite block keys: a control character cannot occur in contact data. */
    private static final char KEY_SEPARATOR = '';

    private final DedupeConfig config;

    public DuplicateFinder() {
        this(DedupeConfig.defaults());
    }

    public DuplicateFinder(DedupeConfig config) {
        this.config = config;
    }

    public DedupeResult find(List<Contact> contacts) {
        long startedAt = System.nanoTime();

        NormalizedContact[] rows = new NormalizedContact[contacts.size()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = NormalizedContact.of(i, contacts.get(i));
        }
        Run run = new Run(rows);

        // Strongest first. Only the first two auto-merge; the rest produce review suggestions.
        if (config.isEnabled(MatchRule.EXACT_ALL_FIELDS)) {
            exactAllFields(run);
        }
        if (config.isEnabled(MatchRule.SAME_EMAIL)) {
            sameEmail(run);
        }
        if (config.isEnabled(MatchRule.SAME_MOBILE_AND_CITY)
                || config.isEnabled(MatchRule.SHARED_FIXED_LINE)) {
            samePhoneAndCity(run);
        }
        if (config.isEnabled(MatchRule.SAME_NAME_AND_CITY)
                || config.isEnabled(MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS)) {
            sameNameAndCity(run);
        }
        // Fuzzy rule: the weakest evidence of all, so it runs last.
        if (config.isEnabled(MatchRule.COMPATIBLE_NAME_AND_CITY)) {
            compatibleNameAndCity(run);
        }

        collectDataQualityWarnings(run);
        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
        return new DedupeResult(rows.length, run.groups(), run.suggestions(), run.warnings,
                elapsedMillis);
    }

    // ----------------------------------------------------------------------------------------
    // Rule A - all four fields equal after normalization (the required rule)
    // ----------------------------------------------------------------------------------------

    /**
     * Name, e-mail, phone and city all equal once normalized. A blank e-mail or phone is legal and
     * matches blank, but a row with a blank name or city is never matched here: {@code "" == ""} on
     * a name would merge every anonymous row in the book into a single person.
     */
    private void exactAllFields(Run run) {
        for (IntArrayList block : run.blockBy(row -> row.hasName() && row.hasCity()
                ? key(row.name(), row.email(), row.phone(), row.city())
                : null)) {
            NormalizedContact anchor = run.rows[block.get(0)];
            // Every row in this block has identical fields, so inspecting the anchor is enough.
            String evidence = "name=\"" + anchor.name() + "\", city=\"" + anchor.city() + "\""
                    + (anchor.hasEmail() ? ", email=" + anchor.email() : ", no e-mail")
                    + (anchor.hasUsablePhone() ? ", phone=" + anchor.phone() : ", no phone");
            for (int i = 1; i < block.size(); i++) {
                run.record(anchor, run.rows[block.get(i)], MatchRule.EXACT_ALL_FIELDS, evidence);
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rule B - same e-mail
    // ----------------------------------------------------------------------------------------

    private void sameEmail(Run run) {
        for (IntArrayList block : run.blockBy(row -> row.hasEmail() ? row.emailCanonical() : null)) {
            NormalizedContact anchor = run.rows[block.get(0)];
            String evidence = "email=" + anchor.emailCanonical();
            for (int i = 1; i < block.size(); i++) {
                run.record(anchor, run.rows[block.get(i)], MatchRule.SAME_EMAIL, evidence);
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rules C / F - same phone in the same city; neither merges, but the kind of line is the
    // single most useful thing a reviewer can be told, so the two stay separate rules
    // ----------------------------------------------------------------------------------------

    private void samePhoneAndCity(Run run) {
        for (IntArrayList block : run.blockBy(row -> row.hasUsablePhone() && row.hasCity()
                ? key(row.phone(), row.city())
                : null)) {
            NormalizedContact anchor = run.rows[block.get(0)];
            MatchRule rule = anchor.phoneClass() == Normalizer.PhoneClass.MOBILE
                    ? MatchRule.SAME_MOBILE_AND_CITY
                    : MatchRule.SHARED_FIXED_LINE;
            if (!config.isEnabled(rule)) {
                continue;
            }
            String evidence = "phone=" + anchor.phone() + ", city=\"" + anchor.city() + "\"";
            for (int i = 1; i < block.size(); i++) {
                run.record(anchor, run.rows[block.get(i)], rule, evidence);
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rules D / G - same name (order-insensitive) and city; a contradicting identifier does not
    // change the verdict any more (neither merges), only what the reviewer is shown
    // ----------------------------------------------------------------------------------------

    private void sameNameAndCity(Run run) {
        for (IntArrayList block : run.blockBy(row -> row.hasName() && row.hasCity()
                ? key(row.nameKey(), row.city())
                : null)) {
            if (run.tooLarge(block, "name+city")) {
                continue;
            }
            // Blocks here hold rows with an identical full name and city, so they are tiny and the
            // pairwise scan is free; it buys per-pair conflict detection.
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    NormalizedContact a = run.rows[block.get(i)];
                    NormalizedContact b = run.rows[block.get(j)];
                    boolean conflict = a.emailConflictsWith(b) || a.mobileConflictsWith(b);
                    MatchRule rule = conflict
                            ? MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS
                            : MatchRule.SAME_NAME_AND_CITY;
                    if (!config.isEnabled(rule)) {
                        continue;
                    }
                    String evidence = "name=\"" + a.nameKey() + "\", city=\"" + a.city() + "\""
                            + (conflict ? ", " + conflictDetail(a, b) : "");
                    run.record(a, b, rule, evidence);
                }
            }
        }
    }

    private static String conflictDetail(NormalizedContact a, NormalizedContact b) {
        return a.emailConflictsWith(b)
                ? "different e-mails " + a.emailCanonical() + " vs " + b.emailCanonical()
                : "different mobiles " + a.phone() + " vs " + b.phone();
    }

    // ----------------------------------------------------------------------------------------
    // Rule E - compatible name (initials, nicknames, extra surname) in the same city
    // ----------------------------------------------------------------------------------------

    /**
     * The only rule that is not an equality, so the only one that really compares pairs. Rows are
     * blocked by (city, name token): two names can only be compatible if they share at least one
     * whole token, because {@link NameMatcher#compatible} requires an exact token match. That makes
     * this blocking <em>lossless</em> - it discards no pair the matcher would have accepted -
     * rather than a heuristic shortcut.
     */
    private void compatibleNameAndCity(Run run) {
        Map<String, IntArrayList> blocks = new HashMap<>();
        for (NormalizedContact row : run.rows) {
            if (!row.hasName() || !row.hasCity()) {
                continue;
            }
            for (String token : row.nameTokens()) {
                if (token.length() < 2) {
                    continue; // a bare initial would inflate blocks and carries no information
                }
                blocks.computeIfAbsent(key(row.city(), token), k -> new IntArrayList())
                        .add(row.index());
            }
        }

        Set<Long> seenPairs = new HashSet<>();
        for (IntArrayList block : blocks.values()) {
            if (block.size() < 2 || run.tooLarge(block, "name-token")) {
                continue;
            }
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    int left = block.get(i);
                    int right = block.get(j);
                    if (!seenPairs.add(pairKey(left, right))) {
                        continue; // already reached through another shared token
                    }
                    NormalizedContact a = run.rows[left];
                    NormalizedContact b = run.rows[right];
                    if (a.nameKey().equals(b.nameKey()) || !NameMatcher.compatible(a, b)) {
                        continue; // identical names are rule D/G territory
                    }
                    run.record(a, b, MatchRule.COMPATIBLE_NAME_AND_CITY,
                            "\"" + a.name() + "\" ~ \"" + b.name() + "\" in \"" + a.city() + "\"");
                }
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // State of one run
    // ----------------------------------------------------------------------------------------

    /** A recorded link between two rows: the evidence plus the indices union-find needs. */
    private record Link(int leftIndex, int rightIndex, Match match) {
    }

    /**
     * Everything mutable about a single {@link #find(List)} call. Keeping it in one object is what
     * lets each rule be a short method with one parameter instead of five out-parameters.
     */
    private final class Run {

        private final NormalizedContact[] rows;
        private final DisjointSet clusters;
        private final List<Link> merged = new ArrayList<>();
        private final List<Link> toReview = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();

        Run(NormalizedContact[] rows) {
            this.rows = rows;
            this.clusters = new DisjointSet(rows.length);
        }

        /**
         * Applies a rule's verdict: merge now, or set aside for a human. The confidence comes from
         * the rule itself, except that a pair with neither e-mail nor phone is downgraded when
         * {@link DedupeConfig#requireIdentifierForNameAndCity()} is on - name and city alone are
         * then not accepted as proof. Since rule D no longer merges, that flag now only bites on
         * rule A firing on two rows whose e-mail and phone are both blank.
         */
        void record(NormalizedContact a, NormalizedContact b, MatchRule rule, String evidence) {
            Match match = Match.of(a.raw(), b.raw(), rule, evidence);
            boolean unproven = config.requireIdentifierForNameAndCity()
                    && a.lacksIdentifier() && b.lacksIdentifier();
            if (rule.autoMerges() && !unproven) {
                clusters.union(a.index(), b.index());
                // The evidence is kept even if the rows were already clustered: a reviewer wants
                // every reason a group exists, not just the one that happened to fire first.
                merged.add(new Link(a.index(), b.index(), match));
            } else {
                toReview.add(new Link(a.index(), b.index(), unproven
                        ? match.downgradedToReview("no e-mail or phone to confirm identity")
                        : match));
            }
        }

        /** Buckets of two or more rows sharing a key; a row whose key is null is not indexed. */
        List<IntArrayList> blockBy(Function<NormalizedContact, String> keyFn) {
            Map<String, IntArrayList> blocks = new HashMap<>(Math.max(16, rows.length));
            for (NormalizedContact row : rows) {
                String key = keyFn.apply(row);
                if (key != null && !key.isEmpty()) {
                    blocks.computeIfAbsent(key, k -> new IntArrayList(2)).add(row.index());
                }
            }
            List<IntArrayList> candidates = new ArrayList<>();
            for (IntArrayList block : blocks.values()) {
                if (block.size() >= 2) {
                    candidates.add(block);
                }
            }
            return candidates;
        }

        /** Safety valve for the pairwise passes; an oversized block is skipped and reported. */
        boolean tooLarge(IntArrayList block, String blockKind) {
            if (block.size() <= config.maxBlockSize()) {
                return false;
            }
            warnings.add("skipped a " + blockKind + " block of " + block.size()
                    + " rows (limit " + config.maxBlockSize() + ")");
            return true;
        }

        List<DuplicateGroup> groups() {
            Map<Integer, List<Contact>> membersByRoot = new HashMap<>();
            for (NormalizedContact row : rows) {
                if (clusters.componentSize(row.index()) > 1) {
                    membersByRoot.computeIfAbsent(clusters.find(row.index()), k -> new ArrayList<>())
                            .add(row.raw());
                }
            }
            if (membersByRoot.isEmpty()) {
                return List.of();
            }
            Map<Integer, List<Match>> evidenceByRoot = new HashMap<>();
            for (Link link : merged) {
                evidenceByRoot
                        .computeIfAbsent(clusters.find(link.leftIndex()), k -> new ArrayList<>())
                        .add(link.match());
            }
            List<DuplicateGroup> groups = new ArrayList<>(membersByRoot.size());
            membersByRoot.forEach((root, members) -> groups.add(
                    new DuplicateGroup(members, evidenceByRoot.getOrDefault(root, List.of()))));
            // Largest group first, ties by the first member's id, so the output is deterministic.
            groups.sort(Comparator.<DuplicateGroup>comparingInt(g -> -g.members().size())
                    .thenComparing(g -> g.members().get(0).id()));
            return groups;
        }

        /**
         * Suggestions worth a human's time: drop pairs a stronger rule merged anyway - there is
         * nothing left to decide - and collapse repeats of the same pair under the same rule.
         */
        List<Match> suggestions() {
            List<Match> result = new ArrayList<>(toReview.size());
            Set<String> seen = new HashSet<>();
            for (Link link : toReview) {
                if (clusters.connected(link.leftIndex(), link.rightIndex())) {
                    continue;
                }
                Match match = link.match();
                if (seen.add(pairKey(link.leftIndex(), link.rightIndex()) + "|" + match.rule())) {
                    result.add(match);
                }
            }
            return result;
        }
    }

    private void collectDataQualityWarnings(Run run) {
        int noName = 0;
        int noCity = 0;
        int unusablePhone = 0;
        for (NormalizedContact row : run.rows) {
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
            run.warnings.add(noName + " row(s) have no name and are never matched (by design).");
        }
        if (noCity > 0) {
            run.warnings.add(noCity + " row(s) have no city; only the e-mail rule can match them.");
        }
        if (unusablePhone > 0) {
            run.warnings.add(unusablePhone + " row(s) have a phone that is not "
                    + Normalizer.NATIONAL_NUMBER_LENGTH + " digits; ignored for phone matching.");
        }
    }

    private static String key(String... parts) {
        StringBuilder key = new StringBuilder();
        for (String part : parts) {
            if (key.length() > 0) {
                key.append(KEY_SEPARATOR);
            }
            key.append(part);
        }
        return key.toString();
    }

    private static long pairKey(int a, int b) {
        return ((long) Math.min(a, b) << 32) | (Math.max(a, b) & 0xFFFFFFFFL);
    }
}
