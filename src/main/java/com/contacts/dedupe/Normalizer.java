package com.contacts.dedupe;

import java.text.Normalizer.Form;
import java.util.ArrayList;
import java.util.List;

/**
 * Field normalization. Every rule compares <em>normalized</em> values, never raw ones.
 *
 * <p>Each row is normalized once, in {@link NormalizedContact}; no rule normalizes inside a
 * comparison loop.
 */
public final class Normalizer {

    /**
     * Length of a Spanish national number. A longer value is assumed to carry a country code or a
     * trunk prefix and is truncated to its last {@code NATIONAL_NUMBER_LENGTH} digits; a shorter
     * one is ignored for phone matching.
     */
    public static final int NATIONAL_NUMBER_LENGTH = 9;

    /** Mail providers that ignore dots and {@code +tag} suffixes in the local part. */
    private static final List<String> TAG_AND_DOT_INSENSITIVE_DOMAINS =
            List.of("gmail.com", "googlemail.com");

    private Normalizer() {
    }

    /**
     * Lowercase, trim, and collapse every run of whitespace to a single space. Whitespace includes
     * NBSP, zero-width space and the BOM, which arrive routinely in exported address books and are
     * invisible in a diff.
     */
    public static String collapseAndLower(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        boolean pendingSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (isSpace(c)) {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || c == ' ' || c == '​' || c == '﻿';
    }

    /** Strip diacritics: {@code "María"} -> {@code "Maria"}, {@code "Muñoz"} -> {@code "Munoz"}. */
    public static String fold(String value) {
        if (value == null || value.isEmpty() || isAscii(value)) {
            return value == null ? "" : value;
        }
        String decomposed = java.text.Normalizer.normalize(value, Form.NFD);
        StringBuilder out = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Unicode decomposition is the most expensive step in normalization and cannot change a string
     * that has no character above U+007F, so this check lets purely ASCII data skip it entirely.
     */
    private static boolean isAscii(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    /**
     * Name text used by every name comparison: accent-folded, lowercased, and with anything that is
     * not a letter or digit treated as a separator, so punctuation cannot change the tokens.
     *
     * <p>{@code "García López, María"} and {@code "GARCÍA-LÓPEZ  María"} both become
     * {@code "garcia lopez maria"}.
     */
    public static String nameText(String value) {
        if (value == null) {
            return "";
        }
        // Folding first, in one pass, because decomposition can introduce combining marks that the
        // separator pass must then drop. Doing both here avoids three intermediate strings.
        String folded = fold(value);
        StringBuilder out = new StringBuilder(folded.length());
        boolean pendingSpace = false;
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }

    /** Name tokens in written order, e.g. {@code [garcia, lopez, maria]}. */
    public static List<String> nameTokens(String value) {
        return tokensOf(nameText(value));
    }

    /**
     * Order-insensitive name key: tokens sorted and de-duplicated. This is what makes
     * {@code "García López, María"} and {@code "María García López"} land in the same bucket.
     */
    public static String nameKey(String value) {
        return keyOf(nameTokens(value));
    }

    /** Splits an already-normalized name. See {@link NormalizedContact#of} for why this is split out. */
    static List<String> tokensOf(String normalizedName) {
        return normalizedName.isEmpty() ? List.of() : List.of(normalizedName.split(" "));
    }

    /** Order-insensitive key from already-tokenized name parts. */
    static String keyOf(List<String> nameTokens) {
        if (nameTokens.isEmpty()) {
            return "";
        }
        if (nameTokens.size() == 1) {
            return nameTokens.get(0);
        }
        List<String> sorted = new ArrayList<>(nameTokens);
        sorted.sort(null);
        StringBuilder out = new StringBuilder();
        String previous = null;
        for (String token : sorted) {
            if (token.equals(previous)) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(token);
            previous = token;
        }
        return out.toString();
    }

    /**
     * Strict e-mail normalization: lowercased, with whitespace removed rather than collapsed, since
     * an address never contains a space and one in the data is always copy-paste noise. Used by the
     * exact rule, which must not do provider-specific guessing.
     */
    public static String email(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!isSpace(c)) {
                out.append(Character.toLowerCase(c));
            }
        }
        return out.toString();
    }

    /**
     * Provider-aware e-mail canonicalization, used by the "same e-mail" rule: drops a {@code +tag}
     * suffix always, and dots in the local part for providers that ignore them.
     * {@code "Maria.Garcia+crm@Gmail.com"} -> {@code "mariagarcia@gmail.com"}.
     */
    public static String emailCanonical(String value) {
        String normalized = email(value);
        int at = normalized.lastIndexOf('@');
        if (at <= 0 || at == normalized.length() - 1) {
            return normalized; // not an address we can reason about; leave as-is
        }
        String local = normalized.substring(0, at);
        String domain = normalized.substring(at + 1);
        int plus = local.indexOf('+');
        if (plus >= 0) {
            local = local.substring(0, plus);
        }
        if (TAG_AND_DOT_INSENSITIVE_DOMAINS.contains(domain)) {
            local = local.replace(".", "");
        }
        return local.isEmpty() ? "" : local + "@" + domain;
    }

    /**
     * Phone normalization to a comparable national number: keep the digits (which discards a
     * leading {@code +}), drop a {@code 00} international prefix, then keep the last
     * {@link #NATIONAL_NUMBER_LENGTH} digits.
     *
     * <p>{@code "+34 612 345 678"}, {@code "0034 612 34 56 78"} and {@code "612345678"} all
     * normalize to {@code "612345678"}.
     */
    public static String phone(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder digits = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            }
        }
        String number = digits.toString();
        if (number.startsWith("00")) {
            number = number.substring(2);
        }
        return number.length() > NATIONAL_NUMBER_LENGTH
                ? number.substring(number.length() - NATIONAL_NUMBER_LENGTH)
                : number;
    }

    /** City normalization: accent-folded, lowercased, whitespace-collapsed. */
    public static String city(String value) {
        return fold(collapseAndLower(value));
    }

    /**
     * True when a normalized phone is a complete national number. Since {@link #phone(String)}
     * truncates to the last {@value #NATIONAL_NUMBER_LENGTH} digits, "complete" means exactly that
     * length; shorter values are typos or partial numbers and must not match anything.
     */
    public static boolean isUsablePhone(String normalizedPhone) {
        return normalizedPhone != null && normalizedPhone.length() == NATIONAL_NUMBER_LENGTH;
    }

    /**
     * Spanish numbering plan: 6xx/7xx are mobile, 8xx/9xx are fixed lines. The distinction matters
     * because a mobile is personal while a landline is shared by a household or an office.
     */
    public static PhoneClass classifyPhone(String normalizedPhone) {
        if (!isUsablePhone(normalizedPhone)) {
            return PhoneClass.UNKNOWN;
        }
        return switch (normalizedPhone.charAt(0)) {
            case '6', '7' -> PhoneClass.MOBILE;
            case '8', '9' -> PhoneClass.FIXED;
            default -> PhoneClass.UNKNOWN;
        };
    }

    public enum PhoneClass {
        /** Personal line. */
        MOBILE,
        /** Household or office line, shared between different people. */
        FIXED,
        /** Not a complete number, or not classifiable under the configured numbering plan. */
        UNKNOWN
    }
}
