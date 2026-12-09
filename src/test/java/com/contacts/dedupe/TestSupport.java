package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Shared fixtures and assertions, so each test reads as rules-in / verdict-out. */
final class TestSupport {

    private TestSupport() {
    }

    /** A contact row; {@code null} is allowed anywhere except the id. */
    static Contact contact(String id, String name, String email, String phone, String city) {
        return new Contact(id, name, email, phone, city);
    }

    static DedupeResult run(DedupeConfig config, Contact... rows) {
        return new DuplicateFinder(config).find(List.of(rows));
    }

    static DedupeResult runAllRules(Contact... rows) {
        return run(DedupeConfig.defaults(), rows);
    }

    /** Group memberships as sorted id sets, so assertions do not depend on ordering. */
    static List<Set<String>> groupIds(DedupeResult result) {
        List<Set<String>> groups = new ArrayList<>();
        for (DuplicateGroup group : result.groups()) {
            Set<String> ids = new TreeSet<>();
            group.members().forEach(member -> ids.add(member.id()));
            groups.add(ids);
        }
        return groups;
    }

    static Set<String> ids(String... values) {
        return new TreeSet<>(Arrays.asList(values));
    }

    /** Asserts the exact set of merged groups, ignoring their order. */
    @SafeVarargs
    static void assertGroups(DedupeResult result, Set<String>... expected) {
        assertEquals(new LinkedHashSet<>(Arrays.asList(expected)),
                new LinkedHashSet<>(groupIds(result)),
                "merged groups differ\n" + ReportPrinter.render(result));
    }

    static void assertNoGroups(DedupeResult result) {
        assertTrue(result.groups().isEmpty(),
                "expected no merges but got\n" + ReportPrinter.render(result));
    }

    /** Asserts that exactly one review suggestion links the two ids, under the given rule. */
    static void assertSuggested(DedupeResult result, NameMatcher.MatchRule rule, String idA, String idB) {
        assertEquals(1, suggestionsFor(result, idA, idB).stream()
                        .filter(match -> match.rule() == rule).count(),
                "expected a " + rule + " suggestion for " + idA + "/" + idB + "\n"
                        + ReportPrinter.render(result));
    }

    static void assertNotSuggested(DedupeResult result, String idA, String idB) {
        assertTrue(suggestionsFor(result, idA, idB).isEmpty(),
                "expected no suggestion for " + idA + "/" + idB + "\n"
                        + ReportPrinter.render(result));
    }

    /** Asserts the two ids are not linked <em>under this rule</em>; another rule may still link them. */
    static void assertNotSuggested(DedupeResult result, String idA, String idB, NameMatcher.MatchRule rule) {
        assertTrue(suggestionsFor(result, idA, idB).stream().noneMatch(m -> m.rule() == rule),
                "expected no " + rule + " suggestion for " + idA + "/" + idB + "\n"
                        + ReportPrinter.render(result));
    }

    static List<Match> suggestionsFor(DedupeResult result, String idA, String idB) {
        List<Match> found = new ArrayList<>();
        for (Match match : result.suggestions()) {
            Set<String> pair = ids(match.left().id(), match.right().id());
            if (pair.equals(ids(idA, idB))) {
                found.add(match);
            }
        }
        return found;
    }

    static List<Contact> loadResource(String name) {
        try (InputStream in = TestSupport.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("test resource not found: " + name);
            }
            return CsvContactReader.read(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + name, e);
        }
    }
}
