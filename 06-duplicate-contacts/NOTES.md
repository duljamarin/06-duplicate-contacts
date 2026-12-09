# Duplicate contacts — matching rules, tricky cases, performance

Java 17+, no runtime dependencies. Sources in `../src/main/java/com/contacts/dedupe`, tests in
`../src/test/java/...`.

```bash
# with Maven
mvn test
mvn -q compile exec:java -Dexec.mainClass=com.contacts.dedupe.Main   # or:
java -cp target/classes com.contacts.dedupe.Main 06-duplicate-contacts/contacts.csv

# without Maven (what was used here; downloads the JUnit console launcher once)
./build-and-test.sh
```

On the supplied `contacts.csv`: **20 rows → 18 distinct people, 2 duplicate groups, 15 pairs flagged
for review.** Only identical rows and an agreeing mailbox merge on their own; a shared phone number
or a repeated name is reported to a human instead.

---

## 1. Normalization (applied before any comparison)

Every rule compares normalized values, never raw ones. Each row is normalized **once**.

| Field | Normalization |
|---|---|
| name  | trim, collapse whitespace (incl. NBSP/zero-width/BOM), lowercase, strip accents, punctuation → separator. `"García López, María"` → `garcia lopez maria` |
| name key | the same tokens **sorted and de-duplicated**, so written order stops mattering |
| e-mail | lowercase + strip spaces (strict); for rule B also drop `+tag`, and drop dots in the local part for providers that ignore them (gmail) |
| phone | keep digits, drop `+`/`00` prefix, keep the last 9 (Spanish national length). `+34 612 345 678`, `0034 612 34 56 78`, `612345678` → `612345678` |
| city | trim, collapse, lowercase, strip accents |

## 2. The required rule

**Rule A — name + e-mail + phone + city all equal after normalization → same person (CERTAIN).**

- Case, padding and accents never block a match.
- A blank e-mail or phone is a legal value and matches blank.
- **A blank name or city disqualifies the row.** Without this, `"" == ""` on a name would merge
  every anonymous row in the book into one person.
- Accent folding is part of rule A on purpose: `María García` / `Maria Garcia` (rows 1 and 6) is
  the pair the exercise plants, and it only matches if `í` ≡ `i`.

## 3. Additional rules proposed

Each rule carries a confidence. **CERTAIN/STRONG merge automatically; REVIEW is reported and never
merged** — a weak link must not chain two real people together through the transitive closure.
"Reported" means a reviewer (a human reading the report) gets the pair in full, with the rule and
the exact value that matched; the engine simply declines to act on it.

Only identity *evidence* merges: identical rows, or an agreeing mailbox. A phone number and a name
are both things two different people can legitimately share, so neither merges on its own, however
well the city agrees. The asymmetry of the two errors drives this: a wrong merge blends two real
people's records and is costly to unwind, while a missed one only leaves a pair on the review list.

| | Rule | Confidence | Why |
|---|---|---|---|
| B | same e-mail | STRONG | One mailbox belongs to one person. Outranks every other disagreement — including the city (rows 111/112: same mailbox, Bilbao and Vitoria, one person who moved). |
| C | same **mobile** + same city | REVIEW | A mobile is a personal line, so this is the strongest hint short of proof — but a handset is shared inside a family or attached to a role, recorded as a proxy number for someone who has none, and recycled to a new subscriber once released. All three put two people on one number *in one city*, which is exactly what the city check cannot catch. |
| D | same name key + same city, nothing contradicting | REVIEW | The rule that reaches rows carrying nothing but a name and a city — and for that same reason it has no identifier to stand on. Common names repeat within a city. |
| E | compatible name (initial / nickname / extra surname) + same city | REVIEW | `Javier Ruiz` ~ `J. Ruiz` ~ `Javi Ruiz Moreno`. A hint, not proof. |
| F | same **fixed line** + same city | REVIEW | Households and offices share a landline. |
| G | same name + city but contradicting e-mail or mobile | REVIEW | Either one person with a work and a personal address, or two namesakes. A human decides. |

Name compatibility (rule E) accepts two tokens as equal, as initial-vs-name, or as prefix-vs-name
(≥3 letters), and additionally requires **at least one exact token match** and that every token of
the shorter name is consumed by a distinct token of the longer one. Without the exact-match
requirement, `J. R.` matches half the address book.

### Rules deliberately *not* implemented

- **Edit distance / phonetics on names.** `Gómez`/`Gámez` and `Marti`/`Martín` are different people
  often enough that a typo-tolerant name rule produces more work than it saves. The initial and
  nickname rules cover the common real variants without that risk.
- **Same e-mail local part across domains** (`jruiz@empresa.com` vs `jruiz@gmail.com`): plausible,
  but `info@`, `ventas@` and `jruiz@` are far too common to treat as identity.
- **Household merging** (same landline + same surname + same city): useful for mailing but it is a
  different question from "same person", so it stays rule F (review).

## 4. Tricky cases handled

| Case | In the data | Outcome |
|---|---|---|
| Accents, case, double spaces, trailing space | rows 1/6 | merged (rule A) |
| Surname-first with a quoted comma | row 13 `"García López, María"` | CSV quoting handled; order-insensitive name key, so the pair is found — flagged (rules C, E), not merged |
| Three ways of writing one mobile | rows 4/11/16 `+34 600 11 22 33`, `600-112-233`, `0034600112233` | all three recognised as one number — flagged (rule C), not merged |
| Nickname chain | rows 3/8/14 `Javier Ruiz` → `J. Ruiz` → `Javi Ruiz Moreno` | 3↔8 merged by e-mail; 14 joins them only as a suggestion, since a shared mobile does not chain |
| **Shared landline, different people** | rows 5/9 Carlos and Elena Pérez on `+34 91 555 12 34` | **not merged** — flagged (rule F) |
| Same name, different city | row 1 Madrid vs row 10 Sevilla María García | not matched at all |
| Same first name + surname, different second surname and different city | rows 7/18 Ana Torres / Ana Torres Vidal | not matched at all |
| Ambiguous namesake | rows 2/17 Pedro Sánchez Ruiz / Pedro Sanchez, both Valencia, different e-mail **and** different mobile | **not merged** — flagged (rule E) |
| Two e-mails for one person | rows 12/20 Sergio Molina | **not merged** — the shared mobile and the matching name both flag it (rules C, G), and the e-mail disagreement is shown to the reviewer |
| Missing field | row 3 has no phone, row 11 has no e-mail | treated as "unknown", never as "different" |

Extra traps in `src/test/resources/messy-contacts.csv`, written for this exercise:

- `ana.lopez+newsletter@acme.es` ≡ `ana.lopez@acme.es` (tag stripped), and `jl.munoz@gmail.com` ≡
  `j.l.munoz@gmail.com` (gmail dots), but `ana.pons@acme.es` ≠ `anapons@acme.es` (dots matter
  outside those providers).
- `Munoz` ≡ `Muñoz`.
- A row whose **name column contains an e-mail address** — garbage in, no false match out.
- Phone column containing `123` / `456` — too short to be a number, so it is ignored for matching
  instead of matching the other junk value, and it is reported as a data-quality warning.
- A row with **no name at all** but a good e-mail and phone: never matched, by design.
- A row with **no city**: still mergeable by e-mail (rule B), by nothing else.
- Two byte-identical rows with **no e-mail and no phone** (113/114/115 Ignacio Vega): 114/115 merge
  under rule A, which is the one path left by which a bare name and city can merge automatically.
  Set `requireIdentifierForNameAndCity` to close it; the task spec asks for it open.
- Invisible whitespace: NBSP, zero-width space, BOM.

## 5. Algorithm and performance

### Structure

Each rule is a `DuplicateRule` — `ExactAllFieldsRule`, `SameEmailRule`, `SamePhoneAndCityRule`,
`SameNameAndCityRule`, `CompatibleNameRule` — that blocks the rows however it likes and reports what
it finds to a `MatchLedger`. The ledger owns the union-find, decides merge-versus-review from the
reported `MatchRule`, and assembles the groups and suggestions. `DuplicateFinder` normalizes the
rows, skips the rules the configuration disables, and runs the rest in strength order; it holds no
matching logic itself. Adding a rule therefore touches two places — a new class and the list in
`DuplicateRule.inStrengthOrder()` — and nothing in clustering, reporting or configuration.

### Complexity

The naive approach compares every pair: n(n−1)/2, i.e. ~2·10¹⁰ comparisons at 200 000 rows.
Instead:

1. **Normalize once** per row (O(n)) into a projection holding every comparison key. This is the
   single biggest win: the expensive part of fuzzy matching is re-cleaning the same string, so the
   name is normalized once and its tokens and sorted key are derived from that one result.
2. **Blocking.** Each rule derives a key per row and only rows landing in the same hash bucket are
   considered. For the equality rules (A, B, C, D, F, G) this is pure hashing — O(n), no comparison
   at all. Inside a bucket, links are chained from one anchor row, so a bucket of k rows costs k−1
   links, not k².
3. **Union-find** (path compression + union by size) for the transitive closure: A≡B and B≡C ⇒ one
   group of three, at effectively O(1) amortized per link.
4. **The one fuzzy rule** (E) is the only one that really compares pairs. Rows are blocked by
   *(city, name token)*, and because the matcher requires at least one exact token match, this
   blocking is **lossless** — it cannot discard a pair the matcher would have accepted.
5. **A block-size valve** (`maxBlockSize`, default 500) skips and reports a degenerate block, so
   50 000 rows all named "Cliente Nuevo" in Madrid cannot drag the pairwise passes back into
   quadratic time.

Overall: **O(n·k) time and memory** for k rules. At this size the constant factor is dominated by
allocation, not by comparisons, so the things that actually moved the needle are:

- `Normalizer.nameText` folds, lowercases and re-separates in **one** pass instead of three, and
  `fold` skips Unicode decomposition outright for a string with no character above U+007F — which
  is most of them.
- Composite block keys are concatenated directly rather than through a varargs `StringBuilder`
  helper, removing two allocations per row per rule.
- Groups are assembled through an `int[]` indexed by union-find root, instead of a map keyed by a
  boxed root.
- Rule E de-duplicates pairs reachable from several name-token blocks by agreeing on the *first
  shared token* rather than by remembering every pair already emitted, so nothing grows with n.
- Buckets use a primitive `IntArrayList` rather than `List<Integer>`.

Measured on this machine (`PerformanceTest`, Java 24; a laptop under load, so treat these as a
growth curve rather than a benchmark):

| rows | time |
|---|---|
| 20 (the sample) | < 1 ms of matching |
| 50 000 | ~400 ms |
| 100 000 | ~510 ms |
| 200 000 | ~900–1 400 ms |

Doubling the input multiplies the time by ~1.3, not by 4 — the test asserts that growth curve
explicitly, and the 200 000-row test completing at all is itself proof the run is sub-quadratic.

## 6. Tests

130 JUnit 5 tests, all passing:

- `NormalizerTest` — every field normalization, including invisible whitespace, accent folding,
  gmail dot/tag folding, the four phone formats, mobile-vs-fixed classification.
- `NameMatcherTest` — initials, nicknames, extra surnames, reordering, and the negatives:
  namesakes, all-initial names, two-letter stubs, single-token names, symmetry.
- `DisjointSetTest` — transitivity, idempotent union, a 100 000-element chain.
- `CsvContactReaderTest` — quoted commas, escaped quotes, header order, CRLF, blank → null,
  missing ids, missing required column.
- `DuplicateFinderRuleTest` — **each rule in isolation** (so a failure names one rule), plus the
  clustering semantics that matter: transitive merging across rules, weak links never chaining,
  suggestions pruned once a stronger rule merges the pair, primary-row selection, the
  `requireIdentifier` flag, the block-size valve.
- `SampleAddressBookTest` / `MessyAddressBookTest` — end-to-end golden expectations on both files,
  asserting the groups *and* the non-merges.
- `PerformanceTest` — 200 000 rows, the scaling curve, and the pathological-block case.

## 7. Judgement calls worth flagging

- **Rule A merges two rows that share only a name and a city** (both e-mail and phone blank), as
  the task specifies. Now that rules C and D no longer merge, this is the *only* remaining path by
  which a bare name and city merge automatically — and it is the one rule I would not ship to a
  real CRM unchanged: two people genuinely called Ignacio Vega in Madrid would be merged. The
  behaviour is therefore behind `DedupeConfig.requireIdentifierForNameAndCity` (CLI:
  `--require-identifier`), which downgrades such a pair to a review suggestion. Default is off,
  i.e. exactly the specified behaviour; turning it on makes the engine fully consistent with the
  "a name is not an identifier" position taken by rules C and D.
- **A review suggestion is anchor-to-others, not every pair.** In a block of three rows sharing one
  mobile, the engine reports 1↔2 and 1↔3 but not 2↔3. While those rules merged, union-find closed
  the triangle; as suggestions, the reviewer closes it instead. Cheap to change if the review UI
  would rather see all pairs.
- **Phone normalization assumes the Spanish numbering plan** (9-digit national numbers, 6/7 =
  mobile, 8/9 = fixed). The assumption is isolated in `Normalizer`; another country needs the
  length and the two prefix sets changed there and nowhere else.
- The report never silently merges: every group prints the rule and the value that produced it, and
  `primary()` names the row to keep (the most complete one).
