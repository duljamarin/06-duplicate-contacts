package com.contacts.dedupe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A small RFC 4180 CSV reader for the address book.
 *
 * <p>Hand-rolled on purpose: the file genuinely needs quote handling — {@code "García López,
 * María"} has a comma inside a quoted field — but pulling in a CSV library for five columns would
 * be the only dependency in the project.
 *
 * <p>Columns are located by header name, so column order does not matter and extra columns are
 * ignored. Rows with no id get a synthetic one so that nothing is silently dropped.
 */
public final class CsvContactReader {

    private CsvContactReader() {
    }

    public static List<Contact> read(Path path) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return read(reader);
        }
    }

    public static List<Contact> read(Reader source) throws IOException {
        List<List<String>> rows = parse(source);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> columns = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            columns.put(Normalizer.collapseAndLower(header.get(i)), i);
        }
        requireColumn(columns, "name");

        List<Contact> contacts = new ArrayList<>(rows.size() - 1);
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() == 1 && row.get(0).isBlank()) {
                continue; // trailing newline
            }
            String id = cell(row, columns.get("id"));
            if (id == null || id.isBlank()) {
                id = "row" + (r + 1);
            }
            contacts.add(new Contact(id,
                    cell(row, columns.get("name")),
                    cell(row, columns.get("email")),
                    cell(row, columns.get("phone")),
                    cell(row, columns.get("city"))));
        }
        return contacts;
    }

    private static void requireColumn(Map<String, Integer> columns, String name) {
        if (!columns.containsKey(name)) {
            throw new IllegalArgumentException("CSV is missing the required '" + name + "' column");
        }
    }

    private static String cell(List<String> row, Integer index) {
        if (index == null || index >= row.size()) {
            return null;
        }
        String value = row.get(index);
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * RFC 4180: comma separated, optional double quotes around a field, {@code ""} for a literal
     * quote inside a quoted field. Implemented as an index-based state machine over the whole
     * text, which keeps the quote/escape handling obvious — address books are megabytes, not
     * gigabytes, so streaming is not worth the extra complexity here.
     */
    static List<List<String>> parse(Reader source) throws IOException {
        String text = readAll(source);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean rowHasContent = false;

        int i = 0;
        int length = text.length();
        while (i < length) {
            char c = text.charAt(i);
            if (c == '"' && field.length() == 0) {
                i++; // opening quote
                while (i < length) {
                    char q = text.charAt(i);
                    if (q == '"') {
                        if (i + 1 < length && text.charAt(i + 1) == '"') {
                            field.append('"');
                            i += 2;
                            continue;
                        }
                        i++; // closing quote
                        break;
                    }
                    field.append(q);
                    i++;
                }
                rowHasContent = true;
                continue;
            }
            if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
                rowHasContent = true;
                i++;
                continue;
            }
            if (c == '\n' || c == '\r') {
                if (rowHasContent || field.length() > 0) {
                    row.add(field.toString());
                    rows.add(new ArrayList<>(row));
                }
                field.setLength(0);
                row.clear();
                rowHasContent = false;
                i++;
                if (c == '\r' && i < length && text.charAt(i) == '\n') {
                    i++;
                }
                continue;
            }
            field.append(c);
            rowHasContent = true;
            i++;
        }
        if (rowHasContent || field.length() > 0) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private static String readAll(Reader source) throws IOException {
        StringBuilder all = new StringBuilder(8192);
        char[] buffer = new char[8192];
        int read;
        while ((read = source.read(buffer)) != -1) {
            all.append(buffer, 0, read);
        }
        return all.toString();
    }

    /** Convenience for tests: parse from a string. */
    public static List<Contact> readString(String csv) {
        try {
            return read(new java.io.StringReader(csv));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
