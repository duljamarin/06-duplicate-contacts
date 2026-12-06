package com.contacts.dedupe;

import java.text.Normalizer.Form;
import java.util.ArrayList;
import java.util.List;

/**
 * Field normalization. Every rule compares <em>normalized</em> values, never raw ones.
 *
 * <p>Normalization is done once per contact (see {@link NormalizedContact}) and never inside a
 * comparison loop: that is what keeps the matcher cheap, because the expensive part of fuzzy
 * matching is usually re-cleaning the same string over and over.
 */
public final class Normalizer {

    /**
     * Spanish national numbers are 9 digits. Anything longer is assumed to carry a country code or
     * a trunk prefix, so we keep the last {@code NATIONAL_NUMBER_LENGTH} digits; anything shorter
     * is too mangled to identify anybody and is ignored for phone matching.
     */
    public static final int NATIONAL_NUMBER_LENGTH = 9;

    /** Mail providers that ignore dots and {@code +tag} suffixes in the local part. */
    private static final List<String> TAG_AND_DOT_INSENSITIVE_DOMAINS =
            List.of("gmail.com", "googlemail.com");

    private Normalizer() {
    }

    /** Trim, collapse any run of whitespace (incl. NBSP and tabs) to one space, lowercase. */
    public static String squash(String value) {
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
        return Character.isWhitespace(c) || c == '\u00A0' || c == '\u200B' || c == '\uFEFF';
    }

    /** Strip diacritics: {@code "María"} -> {@code "maria"}, {@code "Muñoz"} -> {@code "munoz"}. */
    public static String fold(String value) {
        if (value == null || value.isEmpty()) {
            return "";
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
     * Name text used by all name comparisons: accent-folded, lowercased, whitespace-collapsed,
     * with name punctuation ({@code . , - ' _ "}) turned into separators.
     *
     * <p>{@code "García López, María"} -> {@code "garcia lopez maria"}.
     */
    public static String nameText(String value) {
        String folded = fold(squash(value));
        StringBuilder out = new StringBuilder(folded.length());
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            out.append(Character.isLetterOrDigit(c) ? c : ' ');
        }
        return squash(out.toString());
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

    /**
     * Tokens of an already-normalized name. Callers that need both the tokens and the key should
     * normalize once with {@link #nameText(String)} and then use this and {@link #keyOf(List)},
     * instead of paying for the Unicode work three times.
     */
    public static List<String> tokensOf(String normalizedName) {
        return normalizedName.isEmpty() ? List.of() : List.of(normalizedName.split(" "));
    }

    /** Order-insensitive key from already-tokenized name parts. */
    public static String keyOf(List<String> nameTokens) {
        if (nameTokens.isEmpty()) {
            return "";
        }
        List<String> tokens = new ArrayList<>(nameTokens);
        tokens.sort(null);
        StringBuilder out = new StringBuilder();
        String previous = null;
        for (String token : tokens) {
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
     * Strict e-mail normalization: lowercase, and remove whitespace entirely (an address never
     * contains a space, so a space in the data is always noise from copy-paste). Used by the
     * exact rule, which must not do provider-specific guessing.
     */
    public static String email(String value) {
        return squash(value).replace(" ", "");
    }

    /**
     * Provider-aware e-mail canonicalization, used by the "same e-mail" rule:
     * drops a {@code +tag} suffix always, and dots in the local part for providers that ignore
     * them. {@code "Maria.Garcia+crm@Gmail.com"} -> {@code "mariagarcia@gmail.com"}.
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
     * Phone normalization to a comparable national number: keep digits, drop an international
     * prefix ({@code 00} or {@code +}), then keep the last {@link #NATIONAL_NUMBER_LENGTH} digits.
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
        if (number.length() > NATIONAL_NUMBER_LENGTH) {
            number = number.substring(number.length() - NATIONAL_NUMBER_LENGTH);
        }
        return number;
    }

    /** City normalization: accent-folded, lowercased, whitespace-collapsed. */
    public static String city(String value) {
        return fold(squash(value));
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
     * Spanish numbering plan: 6xx/7xx are mobile, 8xx/9xx are fixed lines. The distinction
     * matters a lot — a mobile is personal, a landline is shared by a household or an office,
     * so "same landline" is never enough on its own to call two rows the same person.
     */
    public static PhoneClass classifyPhone(String normalizedPhone) {
        if (!isUsablePhone(normalizedPhone)) {
            return PhoneClass.UNKNOWN;
        }
        char first = normalizedPhone.charAt(0);
        if (first == '6' || first == '7') {
            return PhoneClass.MOBILE;
        }
        if (first == '8' || first == '9') {
            return PhoneClass.FIXED;
        }
        return PhoneClass.UNKNOWN;
    }

    public enum PhoneClass {
        /** Personal line: strong evidence of identity. */
        MOBILE,
        /** Household/office line: shared between different people. */
        FIXED,
        /** Not classifiable under the configured numbering plan. */
        UNKNOWN
    }

}
