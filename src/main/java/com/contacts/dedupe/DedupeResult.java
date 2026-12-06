package com.contacts.dedupe;

import java.util.List;

/**
 * Outcome of a run.
 *
 * @param totalContacts rows examined
 * @param groups        clusters of rows merged automatically (CERTAIN/STRONG evidence)
 * @param suggestions   pairs that look related but were not merged; for human review
 * @param warnings      data-quality and safety-valve notes (oversized blocks, unusable fields)
 * @param elapsedMillis wall-clock duration of the matching run
 */
public record DedupeResult(int totalContacts,
                           List<DuplicateGroup> groups,
                           List<Match> suggestions,
                           List<String> warnings,
                           long elapsedMillis) {

    public DedupeResult {
        groups = List.copyOf(groups);
        suggestions = List.copyOf(suggestions);
        warnings = List.copyOf(warnings);
    }

    /** Rows that are a duplicate of an earlier row, i.e. how many rows a merge would remove. */
    public int redundantRows() {
        int total = 0;
        for (DuplicateGroup group : groups) {
            total += group.members().size() - 1;
        }
        return total;
    }

    public int distinctPeople() {
        return totalContacts - redundantRows();
    }
}
