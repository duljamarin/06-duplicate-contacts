package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.contacts.dedupe.Normalizer.PhoneClass;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Normalizer")
class NormalizerTest {

    @Nested
    @DisplayName("collapseAndLower")
    class CollapseAndLower {

        @Test
        void turnsNullIntoEmptyString() {
            assertEquals("", Normalizer.collapseAndLower(null));
        }

        @Test
        void trimsCollapsesAndLowercases() {
            assertEquals("maria garcia", Normalizer.collapseAndLower("  MARIA   garcia "));
        }

        @Test
        @DisplayName("lowercases but does not fold accents - that is fold()'s job")
        void keepsAccents() {
            assertEquals("maría garcía", Normalizer.collapseAndLower(" MARÍA  GARCÍA "));
        }

        @Test
        @DisplayName("treats non-breaking space, zero-width space and BOM as whitespace")
        void handlesInvisibleWhitespace() {
            assertEquals("ana lopez", Normalizer.collapseAndLower("﻿Ana  Lopez​"));
        }

        @Test
        void collapsesTabsAndNewlines() {
            assertEquals("ana lopez", Normalizer.collapseAndLower("Ana\t\nLopez"));
        }

        @Test
        void keepsBlankInputBlank() {
            assertEquals("", Normalizer.collapseAndLower("   \t  "));
        }
    }

    @Nested
    @DisplayName("fold")
    class Fold {

        @ParameterizedTest
        @CsvSource({
                "María,Maria",
                "José,Jose",
                "Muñoz,Munoz",
                "Fernández,Fernandez",
                "Sánchez Ruiz,Sanchez Ruiz",
                "Begoña,Begona"
        })
        void stripsDiacritics(String input, String expected) {
            assertEquals(expected, Normalizer.fold(input));
        }

        @Test
        @DisplayName("strips accents but does not change case - that is collapseAndLower()'s job")
        void onlyTouchesDiacritics() {
            assertEquals("Garcia", Normalizer.fold("García"));
        }

        @Test
        @DisplayName("folding twice changes nothing")
        void isIdempotent() {
            assertEquals(Normalizer.fold("García"), Normalizer.fold(Normalizer.fold("García")));
        }
    }

    @Nested
    @DisplayName("name keys")
    class NameKeys {

        @Test
        @DisplayName("punctuation becomes a separator, so \"García López, María\" tokenizes cleanly")
        void dropsPunctuation() {
            assertEquals("garcia lopez maria", Normalizer.nameText("García López, María"));
            assertEquals("j ruiz", Normalizer.nameText("J. Ruiz"));
            assertEquals("ana maria", Normalizer.nameText("Ana-María"));
        }

        @Test
        @DisplayName("the key ignores token order")
        void keyIsOrderInsensitive() {
            assertEquals(Normalizer.nameKey("María García López"),
                    Normalizer.nameKey("García López, María"));
        }

        @Test
        void keyCollapsesRepeatedTokens() {
            assertEquals("garcia maria", Normalizer.nameKey("Maria Garcia Maria"));
        }

        @Test
        void tokensKeepWrittenOrder() {
            assertEquals(List.of("garcia", "lopez", "maria"),
                    Normalizer.nameTokens("García López, María"));
        }

        @Test
        void blankNameHasNoTokens() {
            assertEquals(List.of(), Normalizer.nameTokens("  "));
            assertEquals("", Normalizer.nameKey(null));
        }
    }

    @Nested
    @DisplayName("e-mail")
    class Email {

        @Test
        @DisplayName("strict form only lowercases and removes stray spaces")
        void strictForm() {
            assertEquals("maria.garcia@gmail.com",
                    Normalizer.email(" MARIA.GARCIA@GMAIL.COM "));
            assertEquals("", Normalizer.email(null));
        }

        @Test
        @DisplayName("canonical form drops a +tag for every provider")
        void dropsPlusTag() {
            assertEquals("ana.lopez@acme.es",
                    Normalizer.emailCanonical("ana.lopez+newsletter@acme.es"));
        }

        @Test
        @DisplayName("canonical form drops dots only where the provider ignores them")
        void dropsDotsOnlyForGmail() {
            assertEquals("marialgarcia@gmail.com",
                    Normalizer.emailCanonical("maria.l.garcia@gmail.com"));
            assertEquals("maria.garcia@acme.es",
                    Normalizer.emailCanonical("Maria.Garcia@acme.es"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"not-an-email", "@gmail.com", "maria@"})
        @DisplayName("malformed addresses are passed through, never guessed at")
        void leavesMalformedAddressesAlone(String input) {
            assertEquals(input.toLowerCase(), Normalizer.emailCanonical(input));
        }
    }

    @Nested
    @DisplayName("phone")
    class Phone {

        @ParameterizedTest
        @CsvSource({
                "'+34 612 345 678',612345678",
                "'0034 612 34 56 78',612345678",
                "'612345678',612345678",
                "'612-345-678',612345678",
                "'(612) 345 678',612345678",
                "'+34612345678',612345678",
                "'34 612 345 678',612345678"
        })
        @DisplayName("every way of writing the same Spanish number normalizes alike")
        void normalizesSpanishNumbers(String input, String expected) {
            assertEquals(expected, Normalizer.phone(input));
        }

        @Test
        void nullAndBlankBecomeEmpty() {
            assertEquals("", Normalizer.phone(null));
            assertEquals("", Normalizer.phone("  -  "));
        }

        @Test
        @DisplayName("a number too short to be real is kept but marked unusable")
        void shortNumbersAreUnusable() {
            assertEquals("123", Normalizer.phone("123"));
            assertFalse(Normalizer.isUsablePhone(Normalizer.phone("123")));
            assertTrue(Normalizer.isUsablePhone(Normalizer.phone("+34 612 345 678")));
            assertFalse(Normalizer.isUsablePhone(""));
            assertFalse(Normalizer.isUsablePhone(null));
        }

        @ParameterizedTest
        @CsvSource({
                "612345678,MOBILE",
                "722222222,MOBILE",
                "915551234,FIXED",
                "871234567,FIXED",
                "123,UNKNOWN"
        })
        @DisplayName("mobile and fixed lines are told apart, because only a mobile is personal")
        void classifiesLines(String number, PhoneClass expected) {
            assertEquals(expected, Normalizer.classifyPhone(number));
        }
    }

    @Test
    @DisplayName("city folds accents and case")
    void city() {
        assertEquals("malaga", Normalizer.city(" MÁLAGA "));
        assertEquals("", Normalizer.city(null));
    }
}
