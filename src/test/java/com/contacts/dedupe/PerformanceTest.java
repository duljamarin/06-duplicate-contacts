package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Scalability of the matcher.
 *
 * <p>The argument these tests make is simple: the naive all-pairs matcher needs n(n-1)/2
 * comparisons, which at 200 000 rows is about 2*10^10 pairs — physically impossible inside the
 * time bounds asserted here. Completing them is therefore evidence that the blocking + union-find
 * design really is near-linear, not merely "fast enough on 20 rows".
 */
@Tag("performance")
@DisplayName("Performance")
class PerformanceTest {

    private static final String[] FIRST_NAMES =
            {"maria", "jose", "ana", "javier", "lucia", "carlos", "elena", "sergio"};
    private static final String[] SURNAMES =
            {"garcia", "ruiz", "fernandez", "molina", "torres", "perez", "lopez", "vega"};
    private static final String[] CITIES =
            {"Madrid", "Barcelona", "Valencia", "Sevilla", "Bilbao", "Zaragoza", "Girona"};

    /**
     * {@code people} distinct people, each written twice in a different style, so the expected
     * answer is exactly {@code people} groups of two.
     */
    private static List<Contact> addressBook(int people) {
        List<Contact> contacts = new ArrayList<>(people * 2);
        for (int p = 0; p < people; p++) {
            String first = FIRST_NAMES[p % FIRST_NAMES.length];
            String last = SURNAMES[(p / FIRST_NAMES.length) % SURNAMES.length];
            String name = first + p + " " + last + p;
            String email = first + "." + last + p + "@example.com";
            String phone = String.format(Locale.ROOT, "6%08d", p % 100_000_000);
            String city = CITIES[p % CITIES.length];

            contacts.add(new Contact("a" + p, name, email, "+34 " + phone, city));
            // The same person, written the way a different colleague would have typed it.
            contacts.add(new Contact("b" + p, "  " + name.toUpperCase(Locale.ROOT) + " ",
                    email.toUpperCase(Locale.ROOT), "0034" + phone, city.toUpperCase(Locale.ROOT)));
        }
        return contacts;
    }

    @Test
    @DisplayName("200 000 rows are matched correctly in seconds, not in 2*10^10 comparisons")
    void handlesTwoHundredThousandRows() {
        List<Contact> contacts = addressBook(100_000);
        DedupeResult result = new DuplicateFinder().find(contacts);

        assertEquals(200_000, result.totalContacts());
        assertEquals(100_000, result.groups().size());
        assertEquals(100_000, result.distinctPeople());
        assertTrue(result.suggestions().isEmpty(), "no pair should be left ambiguous");
        assertTrue(result.elapsedMillis() < 15_000,
                "matching took " + result.elapsedMillis() + " ms, expected well under 15 s");
        System.out.printf(Locale.ROOT, "200 000 rows matched in %d ms%n", result.elapsedMillis());
    }

    @Test
    @DisplayName("doubling the input does not quadruple the work")
    void scalesLinearly() {
        // Warm the JIT up so the two measurements are comparable.
        new DuplicateFinder().find(addressBook(5_000));

        long small = time(addressBook(25_000));
        long large = time(addressBook(50_000));

        System.out.printf(Locale.ROOT, "50 000 rows: %d ms -> 100 000 rows: %d ms%n", small, large);
        // Quadratic growth would be ~4x per doubling before constants; linear is ~2x. The bound is
        // deliberately loose so the test is about the growth curve, not about machine speed.
        assertTrue(large < Math.max(small * 3, 1_000),
                "doubling the rows multiplied the time by " + (small == 0 ? "?" : large / small)
                        + " (" + small + " ms -> " + large + " ms)");
    }

    @Test
    @DisplayName("a degenerate block cannot drag the run into quadratic time")
    void survivesAPathologicalBlock() {
        // 50 000 rows with the very same name and city: the worst case for any pairwise rule.
        List<Contact> contacts = new ArrayList<>();
        for (int i = 0; i < 50_000; i++) {
            contacts.add(new Contact("x" + i, "Cliente Nuevo", null, null, "Madrid"));
        }
        DedupeResult result = new DuplicateFinder().find(contacts);

        // Rule A still merges them (it is a pure hash bucket, so it stays linear), but the
        // pairwise rules refuse the block and say so instead of comparing 1.2*10^9 pairs.
        assertEquals(1, result.groups().size());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("skipped")),
                "expected a skipped-block warning, got " + result.warnings());
        assertTrue(result.elapsedMillis() < 10_000,
                "matching took " + result.elapsedMillis() + " ms");
    }

    private static long time(List<Contact> contacts) {
        return new DuplicateFinder().find(contacts).elapsedMillis();
    }
}
