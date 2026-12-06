package com.contacts.dedupe;

/**
 * Union-find over dense int ids, with union-by-size and path compression.
 *
 * <p>Clustering duplicates is a connected-components problem: if A matches B and B matches C, all
 * three are one person even though A and C may share nothing directly. Union-find gives that
 * transitive closure in effectively O(1) amortized per operation (inverse-Ackermann), so the
 * clustering step never dominates the runtime.
 */
public final class DisjointSet {

    private final int[] parent;
    private final int[] size;
    private int componentCount;

    public DisjointSet(int elements) {
        if (elements < 0) {
            throw new IllegalArgumentException("elements must be >= 0");
        }
        parent = new int[elements];
        size = new int[elements];
        for (int i = 0; i < elements; i++) {
            parent[i] = i;
            size[i] = 1;
        }
        componentCount = elements;
    }

    /** Representative of {@code x}'s component, compressing the path on the way up. */
    public int find(int x) {
        int root = x;
        while (parent[root] != root) {
            root = parent[root];
        }
        while (parent[x] != root) {
            int next = parent[x];
            parent[x] = root;
            x = next;
        }
        return root;
    }

    /** Merges the two components. Returns {@code false} if they were already the same. */
    public boolean union(int a, int b) {
        int rootA = find(a);
        int rootB = find(b);
        if (rootA == rootB) {
            return false;
        }
        if (size[rootA] < size[rootB]) {
            int swap = rootA;
            rootA = rootB;
            rootB = swap;
        }
        parent[rootB] = rootA;
        size[rootA] += size[rootB];
        componentCount--;
        return true;
    }

    public boolean connected(int a, int b) {
        return find(a) == find(b);
    }

    public int componentSize(int x) {
        return size[find(x)];
    }

    public int componentCount() {
        return componentCount;
    }
}
