package com.contacts.dedupe;

import java.util.Arrays;

/**
 * Minimal growable int list.
 *
 * <p>Blocking allocates one list per distinct key — hundreds of thousands of them on a real import.
 * Using {@code List<Integer>} there would box every row index and triple the allocation churn, so
 * this exists purely to keep the hot path free of boxing.
 */
final class IntArrayList {

    private int[] items;
    private int size;

    IntArrayList() {
        this(4);
    }

    IntArrayList(int capacity) {
        items = new int[Math.max(1, capacity)];
    }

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
