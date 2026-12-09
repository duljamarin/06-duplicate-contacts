package com.contacts.dedupe;

import static com.contacts.dedupe.TestSupport.assertGroups;
import static com.contacts.dedupe.TestSupport.assertNotSuggested;
import static com.contacts.dedupe.TestSupport.assertSuggested;
import static com.contacts.dedupe.TestSupport.groupIds;
import static com.contacts.dedupe.TestSupport.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end expectations on the address book shipped with the exercise
 * ({@code 06-duplicate-contacts/contacts.csv}, copied into the test resources).
 */
@DisplayName("The sample address book")
class SampleAddressBookTest {

    private static DedupeResult result;

    @BeforeAll
    static void dedupe() {
        List<Contact> contacts = TestSupport.loadResource("contacts.csv");
        assertEquals(20, contacts.size(), "the sample file should have 20 rows");
        result = new DuplicateFinder().find(contacts);
    }

    @Test
    @DisplayName("merges only the pairs an identifier proves")
    void findsTheExpectedGroups() {
        assertGroups(result,
                ids("1", "6"),      // María García: accents and case, every field equal (rule A)
                ids("3", "8"));     // Javier Ruiz / J. Ruiz: the same work mailbox (rule B)
    }

    @Test
    void reportsTheHeadlineNumbers() {
        assertEquals(20, result.totalContacts());
        assertEquals(2, result.redundantRows());
        assertEquals(18, result.distinctPeople());
    }

    @Test
    @DisplayName("the three Lucía Fernández rows are reported on their mobile, not merged")
    void doesNotMergeASharedMobile() {
        assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "4", "11");
        assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "4", "16");
        for (DuplicateGroup group : result.groups()) {
            group.members().forEach(member ->
                    assertEquals(false, List.of("4", "11", "16").contains(member.id()),
                            "#" + member.id() + " was merged on a phone number"));
        }
    }

    @Test
    @DisplayName("two rows with nothing but a matching name and city are reported, not merged")
    void doesNotMergeOnNameAndCityAlone() {
        // #13 "García López, María" is the same name as #1 in the same city, but her mailbox is
        // different: a name is not an identifier, so a human decides.
        assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "1", "13");
        assertEquals(ids("1", "6"), groupIds(result).stream()
                .filter(group -> group.contains("1")).findFirst().orElseThrow());
    }

    @Test
    @DisplayName("two Pérez on one landline are flagged, not merged")
    void doesNotMergeASharedLandline() {
        assertSuggested(result, NameMatcher.MatchRule.SHARED_FIXED_LINE, "5", "9");
    }

    @Test
    @DisplayName("the two Pedro Sánchez in Valencia are left for a human")
    void flagsTheAmbiguousPedro() {
        assertSuggested(result, NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY, "2", "17");
    }

    @Test
    @DisplayName("everything else in the book lands on the review list")
    void reportsTheExpectedSuggestions() {
        assertEquals(15, result.suggestions().size(), ReportPrinter.render(result));
    }

    @Test
    @DisplayName("the same name in another city is a different person")
    void keepsDifferentCitiesApart() {
        // #10 María García lives in Sevilla; #18 Ana Torres Vidal in Girona, #7 Ana Torres in Barcelona.
        assertNotSuggested(result, "1", "10");
        assertNotSuggested(result, "7", "18");
        for (DuplicateGroup group : result.groups()) {
            group.members().forEach(member ->
                    assertEquals(false, List.of("10", "7", "18").contains(member.id()),
                            "#" + member.id() + " should not be merged with anybody"));
        }
    }

    @Test
    @DisplayName("the row kept in each group is the most complete one")
    void choosesSensiblePrimaries() {
        assertEquals("1", groupContaining("6").primary().id());   // #1 has the accented name
        assertEquals("8", groupContaining("3").primary().id());   // #8 adds a phone number
    }

    private static DuplicateGroup groupContaining(String id) {
        return result.groups().stream()
                .filter(group -> group.members().stream().anyMatch(m -> m.id().equals(id)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no group contains #" + id));
    }
}
