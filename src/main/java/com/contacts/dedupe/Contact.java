package com.contacts.dedupe;

/**
 * A raw address-book row, exactly as it was read from the source. Nothing is cleaned here:
 * the dedupe engine works on {@link NormalizedContact}, so the original values stay available
 * for the report (a human reviewing a merge wants to see what was actually typed in).
 *
 * <p>Any field may be {@code null} or blank.
 */
public record Contact(String id, String name, String email, String phone, String city) {

    public Contact {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("contact id is required");
        }
    }

    /** Convenience factory for tests and for callers that build rows programmatically. */
    public static Contact of(String id, String name, String email, String phone, String city) {
        return new Contact(id, name, email, phone, city);
    }

    public String describe() {
        return "#" + id + " " + or(name, "<no name>")
                + " <" + or(email, "-") + "> "
                + or(phone, "-") + " "
                + or(city, "-");
    }

    private static String or(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
