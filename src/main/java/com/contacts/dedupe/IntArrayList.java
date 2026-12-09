package com.contacts.dedupe;

import java.util.Arrays;

/**
 * Minimal growable int list.
 *
 * <p>Blocking allocates one list per distinct key, so there are as many of these as there are
 * distinct values in the data. {@code List<Integer>} would box every row index; this exists only to
 * keep that path free of boxing.
 *
 * <p>Most blocks hold a single row, so the initial capacity is deliberately small.
 */
final class IntArrayList {

    private static final int INITIAL_CAPACITY = 2;

    private int[] items = new int[INITIAL_CAPACITY];
    private int size;

    void add(int value) {
        if (size == items.length) {
            items = Arrays.copyOf(items, items.length * 2);
        }
        items[size++] = value;
    }

    int get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException(index);
        }
        return items[index];
    }

    int size() {
        return size;
    }
}
