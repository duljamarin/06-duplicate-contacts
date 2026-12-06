package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DisjointSet (the clustering primitive)")
class DisjointSetTest {

    @Test
    void startsWithEveryElementAlone() {
        DisjointSet set = new DisjointSet(3);
        assertFalse(set.connected(0, 1));
        assertEquals(1, set.componentSize(0));
    }

    @Test
    @DisplayName("merging is transitive: A-B and B-C means A-C")
    void isTransitive() {
        DisjointSet set = new DisjointSet(4);
        set.union(0, 1);
        set.union(1, 2);
        assertTrue(set.connected(0, 2));
        assertEquals(3, set.componentSize(2));
        assertFalse(set.connected(0, 3));
    }

    @Test
    @DisplayName("union reports whether it actually merged anything")
    void unionIsIdempotent() {
        DisjointSet set = new DisjointSet(2);
        assertTrue(set.union(0, 1));
        assertFalse(set.union(0, 1));
        assertFalse(set.union(1, 0));
        assertEquals(2, set.componentSize(0));
    }

    @Test
    @DisplayName("a long chain stays correct and keeps one root")
    void handlesLongChains() {
        int n = 100_000;
        DisjointSet set = new DisjointSet(n);
        for (int i = 1; i < n; i++) {
            set.union(i - 1, i);
        }
        assertEquals(n, set.componentSize(0));
        assertEquals(set.find(0), set.find(n - 1));
        assertTrue(set.connected(7, n - 7));
    }

    @Test
    void rejectsNegativeSize() {
        assertThrows(IllegalArgumentException.class, () -> new DisjointSet(-1));
    }

    @Test
    void emptySetIsConstructible() {
        assertDoesNotThrow(() -> new DisjointSet(0));
    }
}
