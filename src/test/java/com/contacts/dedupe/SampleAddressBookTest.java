package com.contacts.dedupe;

import static com.contacts.dedupe.TestSupport.assertGroups;
import static com.contacts.dedupe.TestSupport.assertNotSuggested;
import static com.contacts.dedupe.TestSupport.assertSuggested;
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
    @DisplayName("finds the four real duplicate clusters")
    void findsTheExpectedGroups() {
        assertGroups(result,
                ids("1", "6", "13"),    // María García: accents, case, surname-first, three phones
                ids("3", "8", "14"),    // Javier / J. / Javi Ruiz: work e-mail then mobile
                ids("4", "11", "16"),   // Lucía Fernández: same mobile written three ways
                ids("12", "20"));       // Sergio Molina: same mobile, work and personal e-mail
    }

    @Test
    void reportsTheHeadlineNumbers() {
        assertEquals(20, result.totalContacts());
        assertEquals(7, result.redundantRows());
        assertEquals(13, result.distinctPeople());
    }

    @Test
    @DisplayName("two Pérez on one landline are flagged, not merged")
    void doesNotMergeASharedLandline() {
        assertSuggested(result, MatchRule.SHARED_FIXED_LINE, "5", "9");
    }

    @Test
    @DisplayName("the two Pedro Sánchez in Valencia are left for a human")
    void flagsTheAmbiguousPedro() {
        assertSuggested(result, MatchRule.COMPATIBLE_NAME_AND_CITY, "2", "17");
    }

    @Test
    @DisplayName("only those two pairs need a human")
    void reportsNothingElseForReview() {
        assertEquals(2, result.suggestions().size(), ReportPrinter.render(result));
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
        assertEquals("13", groupContaining("1").primary().id());
        assertEquals("14", groupContaining("3").primary().id());
        assertEquals("4", groupContaining("11").primary().id());
    }

    private static DuplicateGroup groupContaining(String id) {
        return result.groups().stream()
                .filter(group -> group.members().stream().anyMatch(m -> m.id().equals(id)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no group contains #" + id));
    }
}
