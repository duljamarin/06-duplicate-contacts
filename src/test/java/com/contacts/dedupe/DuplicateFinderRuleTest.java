package com.contacts.dedupe;

import static com.contacts.dedupe.TestSupport.assertGroups;
import static com.contacts.dedupe.TestSupport.assertNoGroups;
import static com.contacts.dedupe.TestSupport.assertNotSuggested;
import static com.contacts.dedupe.TestSupport.assertSuggested;
import static com.contacts.dedupe.TestSupport.contact;
import static com.contacts.dedupe.TestSupport.ids;
import static com.contacts.dedupe.TestSupport.run;
import static com.contacts.dedupe.TestSupport.runAllRules;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Each rule in isolation, so a failure points at one rule instead of the whole pipeline. */
@DisplayName("Matching rules")
class DuplicateFinderRuleTest {

    @Nested
    @DisplayName("Rule A: name + e-mail + phone + city all equal (the required rule)")
    class ExactAllFields {

        private final DedupeConfig onlyRuleA = DedupeConfig.exactOnly();

        @Test
        @DisplayName("case, padding and accents do not stop a match")
        void ignoresCasePaddingAndAccents() {
            DedupeResult result = run(onlyRuleA,
                    contact("1", "María García", "maria.garcia@gmail.com", "+34 612 345 678", "Madrid"),
                    contact("2", "  maria garcia ", "MARIA.GARCIA@GMAIL.COM ", "612345678", "MADRID"));
            assertGroups(result, ids("1", "2"));
            assertEquals(NameMatcher.MatchRule.Confidence.CERTAIN, result.groups().get(0).confidence());
        }

        @Test
        @DisplayName("a blank e-mail matches a blank e-mail, and so does a blank phone")
        void blankIdentifiersMatchBlank() {
            assertGroups(run(onlyRuleA,
                            contact("1", "Ana Pons", null, null, "Madrid"),
                            contact("2", " ANA  PONS ", "", "   ", "madrid")),
                    ids("1", "2"));
        }

        @Test
        @DisplayName("a blank e-mail does NOT match a filled one")
        void blankDoesNotMatchFilled() {
            assertNoGroups(run(onlyRuleA,
                    contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid"),
                    contact("2", "Ana Pons", null, "612345678", "Madrid")));
        }

        @Test
        @DisplayName("a blank name is never a match, however identical the rest is")
        void blankNameDisqualifiesTheRow() {
            assertNoGroups(run(onlyRuleA,
                    contact("1", null, "ana@acme.es", "612345678", "Madrid"),
                    contact("2", "   ", "ana@acme.es", "612345678", "Madrid")));
        }

        @Test
        @DisplayName("a blank city is never a match either")
        void blankCityDisqualifiesTheRow() {
            assertNoGroups(run(onlyRuleA,
                    contact("1", "Ana Pons", "ana@acme.es", "612345678", null),
                    contact("2", "Ana Pons", "ana@acme.es", "612345678", "  ")));
        }

        @Test
        @DisplayName("any single field differing is enough to keep the rows apart")
        void everyFieldMustAgree() {
            assertNoGroups(run(onlyRuleA,
                    contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid"),
                    contact("2", "Ana Pons", "ana@acme.es", "612345678", "Sevilla")));
            assertNoGroups(run(onlyRuleA,
                    contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid"),
                    contact("2", "Ana Pons", "ana@acme.es", "699999999", "Madrid")));
            assertNoGroups(run(onlyRuleA,
                    contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid"),
                    contact("2", "Ana Pins", "ana@acme.es", "612345678", "Madrid")));
        }

        @Test
        @DisplayName("name order does matter here: rule A compares the written name")
        void comparesTheWrittenName() {
            assertNoGroups(run(onlyRuleA,
                    contact("1", "María García López", "m@acme.es", "612345678", "Madrid"),
                    contact("2", "García López, María", "m@acme.es", "612345678", "Madrid")));
        }

        @Test
        @DisplayName("more than two rows collapse into a single group")
        void mergesWholeBlocks() {
            assertGroups(run(onlyRuleA,
                            contact("1", "Ana Pons", "a@acme.es", "612345678", "Madrid"),
                            contact("2", "ANA PONS", "A@ACME.ES", "+34 612 345 678", "Madrid"),
                            contact("3", "ana  pons", "a@acme.es ", "0034612345678", "MADRID")),
                    ids("1", "2", "3"));
        }
    }

    @Nested
    @DisplayName("Rule B: same e-mail address")
    class SameEmail {

        private final DedupeConfig onlyRuleB = DedupeConfig.only(NameMatcher.MatchRule.SAME_EMAIL);

        @Test
        @DisplayName("an address identifies a person even when name, phone and city all differ")
        void emailOutranksEverythingElse() {
            assertGroups(run(onlyRuleB,
                            contact("1", "Teresa Blanco", "teresa.blanco@acme.es", "655000111", "Bilbao"),
                            contact("2", "Teresa Blanco Ruiz", "TERESA.BLANCO@ACME.ES", "911111111", "Vitoria")),
                    ids("1", "2"));
        }

        @Test
        @DisplayName("gmail ignores dots and +tags, so those variants are the same mailbox")
        void foldsGmailDotsAndTags() {
            assertGroups(run(onlyRuleB,
                            contact("1", "Jose Luis Munoz", "jl.munoz@gmail.com", null, "Sevilla"),
                            contact("2", "José Luis Muñoz", "j.l.munoz+crm@gmail.com", null, "Sevilla")),
                    ids("1", "2"));
        }

        @Test
        @DisplayName("dots are significant outside those providers")
        void keepsDotsForOtherProviders() {
            assertNoGroups(run(onlyRuleB,
                    contact("1", "Ana Pons", "ana.pons@acme.es", null, "Madrid"),
                    contact("2", "Ana Pons", "anapons@acme.es", null, "Madrid")));
        }

        @Test
        void blankEmailsDoNotMatchEachOther() {
            assertNoGroups(run(onlyRuleB,
                    contact("1", "Ana Pons", null, "612345678", "Madrid"),
                    contact("2", "Pedro Ruiz", "", "655555555", "Madrid")));
        }
    }

    @Nested
    @DisplayName("Rules C and F: same phone in the same city")
    class SamePhone {

        private final DedupeConfig phoneRules =
                DedupeConfig.only(NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, NameMatcher.MatchRule.SHARED_FIXED_LINE);

        @Test
        @DisplayName("a shared mobile only raises a suggestion: handsets are shared, lent and reissued")
        void onlySuggestsOnASharedMobile() {
            DedupeResult result = run(phoneRules,
                    contact("1", "Lucía Fernández", "lucia@gmail.com", "+34 600 11 22 33", "Bilbao"),
                    contact("2", "Lucia F.", null, "600-112-233", "Bilbao"),
                    contact("3", "Lucía Fernández", "lf@uni.eus", "0034600112233", "BILBAO"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "1", "2");
            assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "1", "3");
        }

        @Test
        @DisplayName("a shared landline only raises a suggestion: families and offices share one")
        void onlySuggestsOnASharedFixedLine() {
            DedupeResult result = run(phoneRules,
                    contact("1", "Carlos Pérez", "carlos@hotmail.com", "+34 91 555 12 34", "Madrid"),
                    contact("2", "Elena Pérez", "elena@gmail.com", "+34 91 555 12 34", "Madrid"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SHARED_FIXED_LINE, "1", "2");
        }

        @Test
        @DisplayName("the same number in another city is not the same person")
        void requiresTheSameCity() {
            assertNoGroups(run(phoneRules,
                    contact("1", "Ana Pons", null, "612345678", "Madrid"),
                    contact("2", "Ana Pons", null, "612345678", "Sevilla")));
        }

        @Test
        @DisplayName("a number too short to be real matches nothing")
        void ignoresUnusableNumbers() {
            assertNoGroups(run(phoneRules,
                    contact("1", "Ana Pons", null, "123", "Madrid"),
                    contact("2", "Pedro Ruiz", null, "123", "Madrid")));
        }
    }

    @Nested
    @DisplayName("Rules D and G: same name and city")
    class SameNameAndCity {

        private final DedupeConfig nameRules = DedupeConfig.only(
                NameMatcher.MatchRule.SAME_NAME_AND_CITY, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS);

        @Test
        @DisplayName("the name key ignores order, so a surname-first row is still found")
        void matchesReorderedNames() {
            DedupeResult result = run(nameRules,
                    contact("1", "María García López", null, null, "Madrid"),
                    contact("2", "García López, María", null, null, "MADRID"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_AND_CITY, "1", "2");
        }

        @Test
        @DisplayName("one row may fill in an identifier the other lacks")
        void toleratesMissingIdentifiers() {
            DedupeResult result = run(nameRules,
                    contact("1", "Ignacio Vega", "i.vega@empresa.com", null, "Madrid"),
                    contact("2", "Ignacio Vega", null, "+34 655 123 456", "Madrid"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_AND_CITY, "1", "2");
        }

        @Test
        @DisplayName("contradicting e-mails mean a human decides: namesake or two addresses?")
        void downgradesConflictingEmails() {
            DedupeResult result = run(nameRules,
                    contact("1", "Nuria Pons", "nuria@acme.es", null, "Valencia"),
                    contact("2", "Nuria Pons", "npons@telefonica.es", null, "Valencia"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS, "1", "2");
        }

        @Test
        @DisplayName("contradicting mobiles are a conflict too")
        void downgradesConflictingMobiles() {
            DedupeResult result = run(nameRules,
                    contact("1", "Nuria Pons", null, "+34 699 888 777", "Valencia"),
                    contact("2", "Nuria Pons", null, "+34 611 555 444", "Valencia"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS, "1", "2");
        }

        @Test
        @DisplayName("two landlines are not a contradiction: an office number is shared")
        void twoFixedLinesAreNotAConflict() {
            // The pair is reported either way; what this pins down is *which* rule reports it, i.e.
            // that a reviewer is not told the landlines contradict each other.
            DedupeResult result = run(nameRules,
                    contact("1", "Nuria Pons", null, "+34 96 111 22 33", "Valencia"),
                    contact("2", "Nuria Pons", null, "+34 96 444 55 66", "Valencia"));
            assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_AND_CITY, "1", "2");
            assertNotSuggested(result, "1", "2", NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS);
        }

        @Test
        void requiresTheSameCity() {
            assertNoGroups(run(nameRules,
                    contact("1", "Ana Torres", null, null, "Barcelona"),
                    contact("2", "Ana Torres", null, null, "Girona")));
        }
    }

    @Nested
    @DisplayName("Rule E: compatible name (initial, nickname, extra surname)")
    class CompatibleName {

        private final DedupeConfig onlyRuleE =
                DedupeConfig.only(NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY);

        @Test
        @DisplayName("suggests but never merges, because a nickname is a hint not a proof")
        void onlySuggests() {
            DedupeResult result = run(onlyRuleE,
                    contact("1", "Javier Ruiz", "jruiz@empresa.com", null, "Madrid"),
                    contact("2", "J. Ruiz", "jruiz@empresa.com", "655123456", "Madrid"));
            assertNoGroups(result);
            assertSuggested(result, NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY, "1", "2");
        }

        @Test
        @DisplayName("a namesake with a different first name is not suggested")
        void doesNotSuggestNamesakes() {
            assertNotSuggested(run(onlyRuleE,
                    contact("1", "Carlos Pérez", null, null, "Madrid"),
                    contact("2", "Elena Pérez", null, null, "Madrid")), "1", "2");
        }

        @Test
        @DisplayName("a pair is suggested once, even when the names share several tokens")
        void reportsEachPairOnce() {
            DedupeResult result = run(onlyRuleE,
                    contact("1", "María García López", null, null, "Madrid"),
                    contact("2", "María García López Soler", null, null, "Madrid"));
            assertEquals(1, result.suggestions().size());
        }

        @Test
        void requiresTheSameCity() {
            assertNotSuggested(run(onlyRuleE,
                    contact("1", "Ana Torres", null, null, "Barcelona"),
                    contact("2", "Ana Torres Vidal", null, null, "Girona")), "1", "2");
        }
    }

    @Nested
    @DisplayName("Clustering semantics")
    class Clustering {

        @Test
        @DisplayName("different rules chain into one group: A-B by all four fields, A-C by e-mail")
        void mergesTransitivelyAcrossRules() {
            assertGroups(runAllRules(
                            contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid"),
                            contact("2", "PONS,  ANA", "ANA@ACME.ES", "0034 612 34 56 78", "madrid"),
                            contact("3", "A. Pons", "ana@acme.es", null, "Madrid")),
                    ids("1", "2", "3"));
        }

        @Test
        @DisplayName("a merge does not spread through a shared mobile: #3 stays out of the group")
        void mergesDoNotChainThroughASuggestion() {
            DedupeResult result = runAllRules(
                    contact("1", "Javier Ruiz", "jruiz@empresa.com", null, "Madrid"),
                    contact("2", "J. Ruiz", "jruiz@empresa.com", "655 123 456", "Madrid"),
                    contact("3", "Javi Ruiz Moreno", "javi.ruiz@gmail.com", "+34655123456", "Madrid"));
            assertGroups(result, ids("1", "2"));
            assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "2", "3");
        }

        @Test
        @DisplayName("weak links never chain: two landline suggestions do not merge three rows")
        void weakLinksDoNotChain() {
            DedupeResult result = runAllRules(
                    contact("1", "Marc Puig", "marc@gmail.com", "+34 93 222 11 00", "Barcelona"),
                    contact("2", "Laia Puig", "laia@gmail.com", "+34 93 222 11 00", "Barcelona"),
                    contact("3", "Jordi Font", "jordi@gmail.com", "+34 93 222 11 00", "Barcelona"));
            assertNoGroups(result);
            assertEquals(3, result.distinctPeople());
        }

        @Test
        @DisplayName("a suggestion is dropped once a stronger rule has merged the same pair")
        void prunesSuggestionsThatBecameMerges() {
            DedupeResult result = runAllRules(
                    contact("1", "Javier Ruiz", "jruiz@empresa.com", "655123456", "Madrid"),
                    contact("2", "Javi Ruiz", "jruiz@empresa.com", "655123456", "Madrid"));
            assertGroups(result, ids("1", "2"));
            assertNotSuggested(result, "1", "2");
        }

        @Test
        @DisplayName("the row kept is the most complete one")
        void picksTheMostCompleteRowAsPrimary() {
            DedupeResult result = runAllRules(
                    contact("1", "J. Ruiz", "jruiz@empresa.com", null, "Madrid"),
                    contact("2", "Javier Ruiz Moreno", "jruiz@empresa.com", "655123456", "Madrid"));
            assertEquals("2", result.groups().get(0).primary().id());
        }

        @Test
        void countsDistinctPeople() {
            DedupeResult result = runAllRules(
                    contact("1", "Ana Pons", "ana@acme.es", null, "Madrid"),
                    contact("2", "Ana Pons", "ana@acme.es", null, "Madrid"),
                    contact("3", "Pedro Ruiz", "pedro@acme.es", null, "Madrid"));
            assertEquals(3, result.totalContacts());
            assertEquals(1, result.redundantRows());
            assertEquals(2, result.distinctPeople());
        }

        @Test
        void anEmptyAddressBookIsHandled() {
            DedupeResult result = runAllRules();
            assertNoGroups(result);
            assertEquals(0, result.totalContacts());
            assertEquals(0, result.distinctPeople());
        }
    }

    @Nested
    @DisplayName("Configuration")
    class Configuration {

        @Test
        @DisplayName("requireIdentifier turns a name-and-city-only match into a suggestion")
        void canRefuseToMergeRowsWithoutAnyIdentifier() {
            Contact[] rows = {
                    contact("1", "Ana Pons", null, null, "Madrid"),
                    contact("2", "ana  pons", "", "  ", "MADRID")
            };
            assertGroups(run(DedupeConfig.defaults(), rows), ids("1", "2"));

            DedupeResult strict = run(
                    DedupeConfig.defaults().withRequireIdentifierForNameAndCity(true), rows);
            assertNoGroups(strict);
            assertSuggested(strict, NameMatcher.MatchRule.EXACT_ALL_FIELDS, "1", "2");
        }

        @Test
        @DisplayName("that flag leaves rows that do have an identifier alone")
        void strictModeStillMergesIdentifiedRows() {
            assertGroups(run(DedupeConfig.defaults().withRequireIdentifierForNameAndCity(true),
                            contact("1", "Ana Pons", "ana@acme.es", null, "Madrid"),
                            contact("2", "ANA PONS", "ana@acme.es", null, "Madrid")),
                    ids("1", "2"));
        }

        @Test
        @DisplayName("an oversized block is skipped and reported instead of going quadratic")
        void capsBlockSize() {
            Contact[] rows = new Contact[10];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = contact(String.valueOf(i), "Cliente Nuevo", null, null, "Madrid");
            }
            DedupeResult result = run(DedupeConfig.defaults().withMaxBlockSize(5), rows);
            assertEquals(1, result.warnings().stream()
                    .filter(warning -> warning.contains("name+city block of 10 rows")).count());
        }

        @Test
        @DisplayName("data-quality problems are reported rather than silently ignored")
        void reportsDataQuality() {
            DedupeResult result = runAllRules(
                    contact("1", null, "orphan@acme.es", "677111222", "Madrid"),
                    contact("2", "Rosa Martí", "rosa@acme.es", "677111222", null),
                    contact("3", "Pablo Ortiz", "pablo@acme.es", "123", "Madrid"));
            assertEquals(3, result.warnings().size(), result.warnings().toString());
        }
    }
}
