package com.contacts.dedupe;

import java.util.List;

/** Renders a {@link DedupeResult} as plain text for the console or a log. */
public final class ReportPrinter {

    private ReportPrinter() {
    }

    public static String render(DedupeResult result) {
        StringBuilder out = new StringBuilder();
        out.append("Duplicate contacts report\n");
        out.append("=========================\n");
        out.append("rows examined .......... ").append(result.totalContacts()).append('\n');
        out.append("duplicate groups ....... ").append(result.groups().size()).append('\n');
        out.append("rows a merge removes ... ").append(result.redundantRows()).append('\n');
        out.append("distinct people ........ ").append(result.distinctPeople()).append('\n');
        out.append("needs review ........... ").append(result.suggestions().size()).append(" pair(s)\n");
        out.append("matching time .......... ").append(result.elapsedMillis()).append(" ms\n");

        out.append("\nMERGE — same person, enough evidence to merge automatically\n");
        if (result.groups().isEmpty()) {
            out.append("  (none)\n");
        }
        int n = 0;
        for (DuplicateGroup group : result.groups()) {
            Contact primary = group.primary();
            out.append("\n  Group ").append(++n)
                    .append(" [").append(group.confidence()).append("] ")
                    .append(group.members().size()).append(" rows, keep #")
                    .append(primary.id()).append('\n');
            for (Contact member : group.members()) {
                out.append("    ")
                        .append(member.id().equals(primary.id()) ? "* " : "  ")
                        .append(member.describe()).append('\n');
            }
            for (Match match : group.evidence()) {
                out.append("      because: ").append(match).append('\n');
            }
        }

        out.append("\nREVIEW — plausible, not merged automatically\n");
        if (result.suggestions().isEmpty()) {
            out.append("  (none)\n");
        }
        for (Match suggestion : result.suggestions()) {
            out.append("  ").append(suggestion).append('\n');
            out.append("      ").append(suggestion.left().describe()).append('\n');
            out.append("      ").append(suggestion.right().describe()).append('\n');
        }

        List<String> warnings = result.warnings();
        if (!warnings.isEmpty()) {
            out.append("\nDATA QUALITY\n");
            for (String warning : warnings) {
                out.append("  - ").append(warning).append('\n');
            }
        }
        return out.toString();
    }
}
