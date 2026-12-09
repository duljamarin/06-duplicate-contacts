package com.contacts.dedupe;

import java.util.List;

/**
 * A contact with every comparison key precomputed exactly once.
 *
 * <p>Normalization (Unicode decomposition, lowercasing, digit extraction, tokenizing, sorting) is
 * linear in the field length but with a large constant, so doing it inside a comparison loop is
 * what makes a naive deduper slow. Each row is normalized here once and every rule afterwards only
 * hashes or compares ready-made keys.
 *
 * @param index     dense 0-based position in the input list; used as the union-find node id
 * @param raw       the original row, kept for the report
 * @param name      accent-folded, lowercased, punctuation-stripped name
 * @param nameKey   the same tokens, sorted and de-duplicated — order-insensitive
 * @param email     strict normalization (lowercased, whitespace removed)
 * @param emailCanonical provider-aware normalization (dots and {@code +tag} folded)
 * @param phone     national number, last {@value Normalizer#NATIONAL_NUMBER_LENGTH} digits
 */
public record NormalizedContact(int index,
                                Contact raw,
                                String name,
                                String nameKey,
                                List<String> nameTokens,
                                String email,
                                String emailCanonical,
                                String phone,
                                String city,
                                Normalizer.PhoneClass phoneClass) {

    public static NormalizedContact of(int index, Contact raw) {
        // The name is normalized once and the tokens and the key are derived from that result.
        // Calling Normalizer.nameText/nameTokens/nameKey separately would redo the Unicode work.
        String name = Normalizer.nameText(raw.name());
        List<String> tokens = Normalizer.tokensOf(name);
        String phone = Normalizer.phone(raw.phone());
        return new NormalizedContact(index, raw,
                name,
                Normalizer.keyOf(tokens),
                tokens,
                Normalizer.email(raw.email()),
                Normalizer.emailCanonical(raw.email()),
                phone,
                Normalizer.city(raw.city()),
                Normalizer.classifyPhone(phone));
    }

    public boolean hasName() {
        return !name.isEmpty();
    }

    public boolean hasCity() {
        return !city.isEmpty();
    }

    public boolean hasEmail() {
        return !emailCanonical.isEmpty();
    }

    public boolean hasUsablePhone() {
        return Normalizer.isUsablePhone(phone);
    }

    /** No identifier at all: name and city are the only thing this row can be matched on. */
    public boolean lacksIdentifier() {
        return !hasEmail() && !hasUsablePhone();
    }

    /**
     * How much this row says about the person, used to pick the row to keep when a group is merged.
     * An identifier outweighs a city, and a longer name breaks what would otherwise be a tie.
     */
    int completeness() {
        int score = 0;
        if (hasName()) {
            score += 2;
        }
        if (!email.isEmpty()) {
            score += 2;
        }
        if (hasUsablePhone()) {
            score += 2;
        }
        if (hasCity()) {
            score++;
        }
        return score + Math.min(nameTokens.size(), 4);
    }

    /**
     * True when both rows carry an e-mail and the two differ. Two addresses are not a contradiction
     * by themselves (work plus personal), so this only ever lowers confidence.
     */
    public boolean emailConflictsWith(NormalizedContact other) {
        return hasEmail() && other.hasEmail() && !emailCanonical.equals(other.emailCanonical);
    }

    /** True when both rows carry a usable <em>mobile</em> number and the two differ. */
    public boolean mobileConflictsWith(NormalizedContact other) {
        return phoneClass == Normalizer.PhoneClass.MOBILE
                && other.phoneClass == Normalizer.PhoneClass.MOBILE
                && !phone.equals(other.phone);
    }

    @Override
    public String toString() {
        return raw.describe();
    }
}
