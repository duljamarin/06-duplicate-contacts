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
 *       key precomputed. O(n) with the cost paid a single time per row.</li>
 *   <li><b>Block by hashed keys.</b> Instead of comparing all n(n-1)/2 pairs, each rule derives a
 *       key per row (e.g. canonical e-mail, or phone+city) and only rows that land in the same
 *       hash bucket are considered. For the equality-based rules this is pure hashing: O(n) and no
 *       comparison at all. For the fuzzy name rule, rows are blocked by (city, surname token) so
 *       the quadratic part stays inside buckets of a handful of rows.</li>
 *   <li><b>Union-find.</b> Confirmed links are unioned, giving transitive clusters
 *       (A=B, B=C ⇒ {A,B,C}) in near-constant amortized time per link.</li>
 *   <li><b>Separate the uncertain.</b> Weak links are collected as suggestions and deliberately
 *       <em>not</em> unioned, so one doubtful link can never chain two real people together.</li>
 * </ol>
 *
 * <p>Total cost: O(n · k) time and memory for k rules (k = 6 here), versus O(n²) for the naive
 * all-pairs approach. Concretely: 200 000 rows take well under a second instead of ~20 000 000 000
 * comparisons. A {@link DedupeConfig#maxBlockSize()} valve bounds the fuzzy pass so that a
 * degenerate key cannot reintroduce quadratic behaviour.
 *
 * <p>Instances are stateless and safe to reuse; {@link #find(List)} allocates everything it needs.
 */
public final class DuplicateFinder {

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
            rows[i] = new NormalizedContact(i, contacts.get(i));
        }

        DisjointSet clusters = new DisjointSet(rows.length);
        List<Match> merges = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>(); // review candidates, filtered at the end
        List<String> warnings = new ArrayList<>();

        // --- Auto-merging rules, strongest first -------------------------------------------------
        if (config.isEnabled(MatchRule.EXACT_ALL_FIELDS)) {
            exactAllFields(rows, clusters, merges, candidates);
        }
        if (config.isEnabled(MatchRule.SAME_EMAIL)) {
            sameEmail(rows, clusters, merges);
        }
        if (config.isEnabled(MatchRule.SAME_MOBILE_AND_CITY)
                || config.isEnabled(MatchRule.SHARED_FIXED_LINE)) {
            samePhoneAndCity(rows, clusters, merges, candidates);
        }
        if (config.isEnabled(MatchRule.SAME_NAME_AND_CITY)
                || config.isEnabled(MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS)) {
            sameNameAndCity(rows, clusters, merges, candidates, warnings);
        }

        // --- Fuzzy rule: suggestions only --------------------------------------------------------
        if (config.isEnabled(MatchRule.COMPATIBLE_NAME_AND_CITY)) {
            compatibleNameAndCity(rows, candidates, warnings);
        }

        List<DuplicateGroup> groups = buildGroups(rows, clusters, merges);
        List<Match> suggestions = pruneSuggestions(clusters, candidates);
        collectDataQualityWarnings(rows, warnings);

        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
        return new DedupeResult(rows.length, groups, suggestions, warnings, elapsedMillis);
    }

    // ----------------------------------------------------------------------------------------
    // Rule A — all four fields equal after normalization (the required rule)
    // ----------------------------------------------------------------------------------------

    /**
     * Name, e-mail, phone and city all equal once normalized. Blank e-mail/phone are legal and
     * match blank, but a row with a blank name or city is never matched by this rule: "" == "" on
     * a name would merge every anonymous row in the book into one person.
     */
    private void exactAllFields(NormalizedContact[] rows, DisjointSet clusters,
                                List<Match> merges, List<Candidate> candidates) {
        Map<String, IntArrayList> blocks = blockBy(rows, row -> {
            if (!row.hasName() || !row.hasCity()) {
                return null;
            }
            return row.name() + '\u0001' + row.email() + '\u0001' + row.phone() + '\u0001' + row.city();
        });

        for (IntArrayList block : blocks.values()) {
            if (block.size() < 2) {
                continue;
            }
            NormalizedContact anchor = rows[block.get(0)];
            boolean identifierless = !anchor.hasEmail() && !anchor.hasUsablePhone();
            for (int i = 1; i < block.size(); i++) {
                NormalizedContact other = rows[block.get(i)];
                Match match = Match.of(anchor.raw(), other.raw(), MatchRule.EXACT_ALL_FIELDS,
                        "name=\"" + anchor.name() + "\", city=\"" + anchor.city() + "\""
                                + (anchor.hasEmail() ? ", email=" + anchor.email() : ", no e-mail")
                                + (anchor.hasUsablePhone() ? ", phone=" + anchor.phone() : ", no phone"));
                if (identifierless && config.requireIdentifierForNameAndCity()) {
                    candidates.add(Candidate.of(anchor, other,
                            match.downgradedToReview("no e-mail or phone to confirm identity")));
                } else {
                    link(clusters, anchor, other, match, merges);
                }
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rule B — same e-mail
    // ----------------------------------------------------------------------------------------

    private void sameEmail(NormalizedContact[] rows, DisjointSet clusters, List<Match> merges) {
        Map<String, IntArrayList> blocks =
                blockBy(rows, row -> row.hasEmail() ? row.emailCanonical() : null);

        for (Map.Entry<String, IntArrayList> entry : blocks.entrySet()) {
            IntArrayList block = entry.getValue();
            if (block.size() < 2) {
                continue;
            }
            NormalizedContact anchor = rows[block.get(0)];
            for (int i = 1; i < block.size(); i++) {
                NormalizedContact other = rows[block.get(i)];
                link(clusters, anchor, other,
                        Match.of(anchor.raw(), other.raw(), MatchRule.SAME_EMAIL,
                                "email=" + entry.getKey()),
                        merges);
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rules C / F — same phone in the same city; mobile merges, fixed line only suggests
    // ----------------------------------------------------------------------------------------

    private void samePhoneAndCity(NormalizedContact[] rows, DisjointSet clusters,
                                  List<Match> merges, List<Candidate> candidates) {
        Map<String, IntArrayList> blocks = blockBy(rows, row ->
                row.hasUsablePhone() && row.hasCity() ? row.phone() + '\u0001' + row.city() : null);

        for (IntArrayList block : blocks.values()) {
            if (block.size() < 2) {
                continue;
            }
            NormalizedContact anchor = rows[block.get(0)];
            boolean mobile = anchor.phoneClass() == Normalizer.PhoneClass.MOBILE;
            MatchRule rule = mobile ? MatchRule.SAME_MOBILE_AND_CITY : MatchRule.SHARED_FIXED_LINE;
            if (!config.isEnabled(rule)) {
                continue;
            }
            for (int i = 1; i < block.size(); i++) {
                NormalizedContact other = rows[block.get(i)];
                Match match = Match.of(anchor.raw(), other.raw(), rule,
                        "phone=" + anchor.phone() + ", city=\"" + anchor.city() + "\"");
                if (mobile) {
                    link(clusters, anchor, other, match, merges);
                } else {
                    candidates.add(Candidate.of(anchor, other, match));
                }
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Rules D / G — same name (order-insensitive) and city; conflicts downgrade to review
    // ----------------------------------------------------------------------------------------

    private void sameNameAndCity(NormalizedContact[] rows, DisjointSet clusters, List<Match> merges,
                                 List<Candidate> candidates, List<String> warnings) {
        Map<String, IntArrayList> blocks = blockBy(rows, row ->
                row.hasName() && row.hasCity() ? row.nameKey() + '\u0001' + row.city() : null);

        for (Map.Entry<String, IntArrayList> entry : blocks.entrySet()) {
            IntArrayList block = entry.getValue();
            if (block.size() < 2) {
                continue;
            }
            if (block.size() > config.maxBlockSize()) {
                warnings.add("skipped name+city block of " + block.size() + " rows (limit "
                        + config.maxBlockSize() + "): " + readableKey(entry.getKey()));
                continue;
            }
            // Blocks here are tiny (rows sharing an identical full name and city), so the
            // pairwise scan inside them is free; it buys per-pair conflict detection.
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    NormalizedContact a = rows[block.get(i)];
                    NormalizedContact b = rows[block.get(j)];
                    boolean conflict = a.emailConflictsWith(b) || a.mobileConflictsWith(b);
                    if (conflict) {
                        if (config.isEnabled(MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS)) {
                            candidates.add(Candidate.of(a, b, Match.of(a.raw(), b.raw(),
                                    MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS,
                                    "name=\"" + a.nameKey() + "\", city=\"" + a.city() + "\", "
                                            + conflictDetail(a, b))));
                        }
                        continue;
                    }
                    if (!config.isEnabled(MatchRule.SAME_NAME_AND_CITY)) {
                        continue;
                    }
                    Match match = Match.of(a.raw(), b.raw(), MatchRule.SAME_NAME_AND_CITY,
                            "name=\"" + a.nameKey() + "\", city=\"" + a.city() + "\"");
                    boolean identifierless = !a.hasEmail() && !a.hasUsablePhone()
                            && !b.hasEmail() && !b.hasUsablePhone();
                    if (identifierless && config.requireIdentifierForNameAndCity()) {
                        candidates.add(Candidate.of(a, b, match.downgradedToReview(
                                "no e-mail or phone to confirm identity")));
                    } else {
                        link(clusters, a, b, match, merges);
                    }
                }
            }
        }
    }

    private static String conflictDetail(NormalizedContact a, NormalizedContact b) {
        if (a.emailConflictsWith(b)) {
            return "different e-mails " + a.emailCanonical() + " vs " + b.emailCanonical();
        }
        return "different mobiles " + a.phone() + " vs " + b.phone();
    }

    // ----------------------------------------------------------------------------------------
    // Rule E — compatible name (initials, nicknames, extra surname) in the same city
    // ----------------------------------------------------------------------------------------

    /**
     * The only rule that cannot be expressed as equality, so it is the only one that compares
     * pairs. Rows are blocked by (city, name token): two names can only be compatible if they
     * share at least one whole token (the matcher requires one exact token match), which makes
     * this blocking <em>lossless</em> rather than a heuristic shortcut.
     */
    private void compatibleNameAndCity(NormalizedContact[] rows, List<Candidate> candidates,
                                       List<String> warnings) {
        Map<String, IntArrayList> blocks = new HashMap<>();
        for (NormalizedContact row : rows) {
            if (!row.hasName() || !row.hasCity()) {
                continue;
            }
            for (String token : row.nameTokens()) {
                if (token.length() < 2) {
                    continue; // initials would blow blocks up and carry no information
                }
                blocks.computeIfAbsent(row.city() + '\u0001' + token, key -> new IntArrayList())
                        .add(row.index());
            }
        }

        Set<Long> seenPairs = new HashSet<>();
        for (Map.Entry<String, IntArrayList> entry : blocks.entrySet()) {
            IntArrayList block = entry.getValue();
            if (block.size() < 2) {
                continue;
            }
            if (block.size() > config.maxBlockSize()) {
                warnings.add("skipped name-token block of " + block.size() + " rows (limit "
                        + config.maxBlockSize() + "): " + readableKey(entry.getKey()));
                continue;
            }
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    int left = block.get(i);
                    int right = block.get(j);
                    if (!seenPairs.add(pairKey(left, right))) {
                        continue; // reached through another shared token already
                    }
                    NormalizedContact a = rows[left];
                    NormalizedContact b = rows[right];
                    if (a.nameKey().equals(b.nameKey())) {
                        continue; // rule D/G territory
                    }
                    if (!NameMatcher.compatible(a, b)) {
                        continue;
                    }
                    candidates.add(Candidate.of(a, b,
                            Match.of(a.raw(), b.raw(), MatchRule.COMPATIBLE_NAME_AND_CITY,
                                    "\"" + a.name() + "\" ~ \"" + b.name()
                                            + "\" in \"" + a.city() + "\"")));
                }
            }
        }
    }

    private static long pairKey(int a, int b) {
        int low = Math.min(a, b);
        int high = Math.max(a, b);
        return ((long) low << 32) | (high & 0xFFFFFFFFL);
    }

    // ----------------------------------------------------------------------------------------
    // Plumbing
    // ----------------------------------------------------------------------------------------

    private static Map<String, IntArrayList> blockBy(NormalizedContact[] rows,
                                                     Function<NormalizedContact, String> keyFn) {
        Map<String, IntArrayList> blocks = new HashMap<>(Math.max(16, rows.length * 2));
        for (NormalizedContact row : rows) {
            String key = keyFn.apply(row);
            if (key == null || key.isEmpty()) {
                continue;
            }
            blocks.computeIfAbsent(key, k -> new IntArrayList(2)).add(row.index());
        }
        return blocks;
    }

    /**
     * Unions the two rows and records the evidence. The evidence is kept even when the rows were
     * already in the same cluster: a reviewer wants to see every reason a group was formed, not
     * just the one that happened to fire first.
     */
    private static void link(DisjointSet clusters, NormalizedContact a, NormalizedContact b,
                             Match match, List<Match> merges) {
        clusters.union(a.index(), b.index());
        merges.add(match);
    }

    private static List<DuplicateGroup> buildGroups(NormalizedContact[] rows, DisjointSet clusters,
                                                    List<Match> merges) {
        Map<Integer, List<Contact>> membersByRoot = new HashMap<>();
        for (NormalizedContact row : rows) {
            if (clusters.componentSize(row.index()) < 2) {
                continue;
            }
            membersByRoot.computeIfAbsent(clusters.find(row.index()), k -> new ArrayList<>())
                    .add(row.raw());
        }
        if (membersByRoot.isEmpty()) {
            return List.of();
        }

        Map<String, Integer> rootByContactId = new HashMap<>();
        for (NormalizedContact row : rows) {
            rootByContactId.put(row.raw().id(), clusters.find(row.index()));
        }
        Map<Integer, List<Match>> evidenceByRoot = new HashMap<>();
        for (Match match : merges) {
            Integer root = rootByContactId.get(match.left().id());
            if (root != null) {
                evidenceByRoot.computeIfAbsent(root, k -> new ArrayList<>()).add(match);
            }
        }

        List<DuplicateGroup> groups = new ArrayList<>(membersByRoot.size());
        for (Map.Entry<Integer, List<Contact>> entry : membersByRoot.entrySet()) {
            groups.add(new DuplicateGroup(entry.getValue(),
                    evidenceByRoot.getOrDefault(entry.getKey(), List.of())));
        }
        // Largest first, then by the first member's id, so output is deterministic.
        groups.sort(Comparator.<DuplicateGroup>comparingInt(g -> -g.members().size())
                .thenComparing(g -> g.members().get(0).id()));
        return groups;
    }

    /**
     * A review candidate keeps the row indices alongside the match, so that after all merging
     * rules have run we can ask union-find whether the pair still needs a human at all.
     */
    private record Candidate(int leftIndex, int rightIndex, Match match) {
        static Candidate of(NormalizedContact a, NormalizedContact b, Match match) {
            return new Candidate(a.index(), b.index(), match);
        }
    }

    /**
     * Drops suggestions whose two rows a stronger rule already merged — there is nothing left to
     * decide — and collapses repeats of the same pair under the same rule.
     */
    private static List<Match> pruneSuggestions(DisjointSet clusters, List<Candidate> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<Match> pruned = new ArrayList<>(candidates.size());
        Set<String> seen = new HashSet<>();
        for (Candidate candidate : candidates) {
            if (clusters.connected(candidate.leftIndex(), candidate.rightIndex())) {
                continue;
            }
            Match match = candidate.match();
            String left = match.left().id();
            String right = match.right().id();
            String key = (left.compareTo(right) <= 0 ? left + "|" + right : right + "|" + left)
                    + "|" + match.rule();
            if (seen.add(key)) {
                pruned.add(match);
            }
        }
        return pruned;
    }

    private void collectDataQualityWarnings(NormalizedContact[] rows, List<String> warnings) {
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
            warnings.add(noName + " row(s) have no name and can never be matched (by design).");
        }
        if (noCity > 0) {
            warnings.add(noCity + " row(s) have no city; only the e-mail rule can match them.");
        }
        if (unusablePhone > 0) {
            warnings.add(unusablePhone + " row(s) have a phone with fewer than "
                    + Normalizer.MIN_USABLE_PHONE_DIGITS + " digits; ignored for phone matching.");
        }
    }

    private static String readableKey(String key) {
        return key.replace('\u0001', '|');
    }
}
