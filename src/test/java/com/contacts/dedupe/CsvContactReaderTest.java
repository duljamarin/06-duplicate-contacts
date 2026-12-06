package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CsvContactReader")
class CsvContactReaderTest {

    @Test
    @DisplayName("a quoted field may contain the separator")
    void readsQuotedCommas() {
        List<Contact> contacts = CsvContactReader.readString("""
                id,name,email,phone,city
                13,"García López, María",mgarcia@acme.es,612345678,Madrid
                """);
        assertEquals(1, contacts.size());
        assertEquals("García López, María", contacts.get(0).name());
        assertEquals("Madrid", contacts.get(0).city());
    }

    @Test
    @DisplayName("a doubled quote inside a quoted field is one literal quote")
    void readsEscapedQuotes() {
        List<Contact> contacts = CsvContactReader.readString("""
                id,name
                1,"Ana ""Anita"" Pons"
                """);
        assertEquals("Ana \"Anita\" Pons", contacts.get(0).name());
    }

    @Test
    @DisplayName("columns are found by header name, so their order does not matter")
    void readsColumnsByName() {
        List<Contact> contacts = CsvContactReader.readString("""
                city,phone,name,id,email,notes
                Madrid,612345678,Ana,7,ana@acme.es,ignored
                """);
        Contact contact = contacts.get(0);
        assertEquals("7", contact.id());
        assertEquals("Ana", contact.name());
        assertEquals("ana@acme.es", contact.email());
        assertEquals("612345678", contact.phone());
        assertEquals("Madrid", contact.city());
    }

    @Test
    @DisplayName("empty and missing cells become null, not empty strings")
    void mapsBlankCellsToNull() {
        List<Contact> contacts = CsvContactReader.readString("""
                id,name,email,phone,city
                1,Ana,, ,Madrid
                2,Pedro
                """);
        assertNull(contacts.get(0).email());
        assertNull(contacts.get(0).phone());
        assertNull(contacts.get(1).city());
        assertNull(contacts.get(1).email());
    }

    @Test
    void handlesCrLfAndTrailingNewline() {
        List<Contact> contacts = CsvContactReader.readString(
                "id,name,city\r\n1,Ana,Madrid\r\n2,Pedro,Valencia\r\n\r\n");
        assertEquals(2, contacts.size());
        assertEquals("Pedro", contacts.get(1).name());
    }

    @Test
    @DisplayName("a row without an id still gets one, so nothing is silently dropped")
    void inventsMissingIds() {
        List<Contact> contacts = CsvContactReader.readString("""
                id,name,city
                ,Ana,Madrid
                """);
        assertEquals("row2", contacts.get(0).id());
    }

    @Test
    void rejectsAFileWithoutANameColumn() {
        assertThrows(IllegalArgumentException.class, () -> CsvContactReader.readString("""
                id,email
                1,ana@acme.es
                """));
    }

    @Test
    void readsAnEmptyFileAsNoContacts() {
        assertEquals(List.of(), CsvContactReader.readString(""));
    }
}
