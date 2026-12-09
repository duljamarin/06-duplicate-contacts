package com.contacts.dedupe;

import static com.contacts.dedupe.TestSupport.assertGroups;
import static com.contacts.dedupe.TestSupport.assertNotSuggested;
import static com.contacts.dedupe.TestSupport.assertSuggested;
import static com.contacts.dedupe.TestSupport.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A second, nastier address book written for this exercise
 * ({@code src/test/resources/messy-contacts.csv}). Every row in it exists to exercise one specific
 * trap: invisible whitespace, {@code +tag} addresses, gmail dots, ñ, a family landline, a namesake,
 * an e-mail typed into the name column, a phone that is not a phone.
 */
@DisplayName("A hand-built messy address book")
class MessyAddressBookTest {

    private static DedupeResult result;

    @BeforeAll
    static void dedupe() {
        List<Contact> contacts = TestSupport.loadResource("messy-contacts.csv");
        assertEquals(25, contacts.size());
        result = new DuplicateFinder().find(contacts);
    }

    @Test
    @DisplayName("finds every planted duplicate an identifier proves, and nothing more")
    void findsTheExpectedGroups() {
        assertGroups(result,
                ids("100", "101", "102"), // NBSP + caps + surname-first + "+newsletter" tag
                ids("103", "104"),        // Munoz/Muñoz and gmail dot-folding
                ids("105", "106"),        // same mailbox, gmail dots
                ids("111", "112"),        // same mailbox across cities (#121 only shares the mobile)
                ids("114", "115"),        // two identical rows carrying nothing but a name and city
                ids("117", "118"),        // same mailbox, one row has no city at all
                ids("119", "120"));       // same mailbox, junk phone numbers
    }

    @Test
    void reportsTheHeadlineNumbers() {
        assertEquals(25, result.totalContacts());
        assertEquals(8, result.redundantRows());
        assertEquals(17, result.distinctPeople());
    }

    @Test
    @DisplayName("an initial sharing Teresa's mobile is reported, not merged into her group")
    void doesNotMergeASharedMobile() {
        assertFalse(groupOf("111").contains("121"));
        assertSuggested(result, NameMatcher.MatchRule.SAME_MOBILE_AND_CITY, "111", "121");
    }

    @Test
    @DisplayName("the Ignacio Vega carrying a mailbox is not merged into the two bare rows")
    void doesNotMergeOnNameAndCityAlone() {
        // #114 and #115 are byte-identical rows and merge under rule A; #113 shares only their
        // name and city, so it stays separate however plausible the link looks.
        assertFalse(groupOf("113").contains("114"));
        assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_AND_CITY, "113", "114");
        assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_AND_CITY, "113", "115");
    }

    @Test
    @DisplayName("an e-mail outranks the city: the same mailbox in Bilbao and Vitoria is one person")
    void emailBeatsCity() {
        assertTrue(groupOf("111").containsAll(Set.of("111", "112")));
    }

    @Test
    @DisplayName("a third Nuria Pons with her own mobile is flagged, not merged")
    void keepsTheNamesakeApart() {
        assertFalse(groupOf("105").contains("107"));
        assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS, "105", "107");
        assertSuggested(result, NameMatcher.MatchRule.SAME_NAME_CONFLICTING_IDENTIFIERS, "106", "107");
    }

    @Test
    @DisplayName("two siblings on the family landline are flagged, not merged")
    void keepsSiblingsApart() {
        assertSuggested(result, NameMatcher.MatchRule.SHARED_FIXED_LINE, "108", "109");
        assertFalse(groupOf("108").contains("109"));
    }

    @Test
    @DisplayName("\"Marc Puig\" and \"Marc Puig Soler\" with different mailboxes stay a suggestion")
    void flagsTheExtraSurname() {
        assertSuggested(result, NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY, "108", "110");
    }

    @Test
    @DisplayName("two mobiles for one name: suggested, because people do change number")
    void flagsConflictingMobiles() {
        assertSuggested(result, NameMatcher.MatchRule.COMPATIBLE_NAME_AND_CITY, "122", "123");
    }

    @Test
    @DisplayName("a row with no name is never matched, however good its other fields are")
    void leavesNamelessRowsAlone() {
        assertEquals(Set.of("116"), groupOf("116"));
        assertNotSuggested(result, "116", "117");
    }

    @Test
    @DisplayName("an e-mail typed into the name column does not match the real María García")
    void survivesGarbageInTheNameColumn() {
        assertEquals(Set.of("124"), groupOf("124"));
    }

    @Test
    @DisplayName("junk phone numbers are ignored instead of matching each other")
    void ignoresJunkPhones() {
        // #119 and #120 share a mailbox but have "123" and "456" in the phone column: the merge
        // must come from the e-mail, and the numbers must not produce a phone match of their own.
        assertTrue(groupOf("119").contains("120"));
        assertTrue(result.warnings().stream()
                .anyMatch(warning -> warning.contains("digits; ignored for phone matching")));
    }

    @Test
    @DisplayName("exactly nine pairs are left for a human")
    void reportsTheExpectedSuggestions() {
        assertEquals(9, result.suggestions().size(), ReportPrinter.render(result));
    }

    /** The ids merged with {@code id}, or just {@code id} itself when it was left alone. */
    private static Set<String> groupOf(String id) {
        for (DuplicateGroup group : result.groups()) {
            Set<String> members = new java.util.TreeSet<>();
            group.members().forEach(member -> members.add(member.id()));
            if (members.contains(id)) {
                return members;
            }
        }
        return Set.of(id);
    }
}
