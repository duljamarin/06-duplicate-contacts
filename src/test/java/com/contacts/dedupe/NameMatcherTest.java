package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NameMatcher: can these two written names be the same person?")
class NameMatcherTest {

    private static boolean compatible(String left, String right) {
        return NameMatcher.compatible(Normalizer.nameTokens(left), Normalizer.nameTokens(right));
    }

    @Test
    @DisplayName("an initial stands for a first name")
    void acceptsInitials() {
        assertTrue(compatible("Javier Ruiz", "J. Ruiz"));
        assertTrue(compatible("Lucía Fernández", "Lucía F."));
    }

    @Test
    @DisplayName("a short form stands for the full first name")
    void acceptsNicknames() {
        assertTrue(compatible("Javier Ruiz", "Javi Ruiz"));
        assertTrue(compatible("Antonio Vega", "Anton Vega"));
    }

    @Test
    @DisplayName("a second surname may simply be missing from one row")
    void acceptsAnExtraSurname() {
        assertTrue(compatible("Javier Ruiz", "Javier Ruiz Moreno"));
        assertTrue(compatible("María García", "García López, María"));
    }

    @Test
    @DisplayName("token order is irrelevant")
    void ignoresOrder() {
        assertTrue(compatible("María García López", "García López María"));
    }

    @Test
    @DisplayName("a different surname is a contradiction, not an abbreviation")
    void rejectsDifferentSurnames() {
        assertFalse(compatible("Javier Ruiz", "Javier Moreno"));
        assertFalse(compatible("Ana Torres", "Ana Vidal"));
    }

    @Test
    @DisplayName("a different first name with the same surname is not a match")
    void rejectsDifferentFirstNames() {
        assertFalse(compatible("Carlos Pérez", "Elena Pérez"));
        assertFalse(compatible("Marc Puig", "Laia Puig"));
    }

    @Test
    @DisplayName("a single token is never enough: \"María\" identifies nobody")
    void rejectsSingleTokenNames() {
        assertFalse(compatible("María", "María García"));
        assertFalse(compatible("Ruiz", "Ruiz"));
    }

    @Test
    @DisplayName("all-initials names are rejected: \"J. R.\" would otherwise match half the book")
    void requiresAtLeastOneExactToken() {
        assertFalse(compatible("J. R.", "Javier Ruiz"));
        assertFalse(compatible("J. Ruiz", "Javier Romero"));
    }

    @Test
    @DisplayName("a two-letter stub is not treated as a nickname")
    void rejectsTooShortPrefixes() {
        assertFalse(compatible("Ja Ruiz", "Javier Ruiz"));
        assertTrue(compatible("Jav Ruiz", "Javier Ruiz"));
    }

    @Test
    @DisplayName("an initial is not allowed to swallow a surname that is really there")
    void doesNotLetInitialsStealExactTokens() {
        // "m garcia" vs "maria garcia": the exact pass claims garcia, so m -> maria is fine.
        assertTrue(compatible("M. García", "María García"));
        // But "m l" vs "maria lopez" has no exact token at all.
        assertFalse(compatible("M. L.", "María López"));
    }

    @Test
    void emptyNamesNeverMatch() {
        assertFalse(NameMatcher.compatible(List.of(), List.of("maria", "garcia")));
        assertFalse(NameMatcher.compatible(List.of(), List.of()));
    }

    @Test
    @DisplayName("the predicate is symmetric")
    void isSymmetric() {
        assertTrue(compatible("Javi Ruiz Moreno", "Javier Ruiz"));
        assertTrue(compatible("Javier Ruiz", "Javi Ruiz Moreno"));
        assertFalse(compatible("Ana Torres Vidal", "Ana Puig"));
        assertFalse(compatible("Ana Puig", "Ana Torres Vidal"));
    }
}
