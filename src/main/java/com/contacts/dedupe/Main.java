package com.contacts.dedupe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * CLI entry point.
 *
 * <pre>
 *   java -cp target/classes com.contacts.dedupe.Main [contacts.csv] [--exact-only]
 *                                                    [--require-identifier] [--quiet]
 * </pre>
 */
public final class Main {

    private static final String DEFAULT_CSV = "06-duplicate-contacts/contacts.csv";

    private static final String USAGE = """
            usage: Main [contacts.csv] [options]
              --exact-only          only rule A (all four fields equal)
              --require-identifier  do not merge rows that have neither e-mail nor phone
              --quiet               print the summary only""";

    public static void main(String[] args) throws IOException {
        Path path = null;
        boolean exactOnly = false;
        boolean requireIdentifier = false;
        boolean quiet = false;

        for (String arg : args) {
            switch (arg) {
                case "--exact-only" -> exactOnly = true;
                case "--require-identifier" -> requireIdentifier = true;
                case "--quiet" -> quiet = true;
                case "-h", "--help" -> {
                    System.out.println(USAGE);
                    return;
                }
                default -> {
                    if (arg.startsWith("-")) {
                        System.err.println("unknown option: " + arg + "\n\n" + USAGE);
                        System.exit(2);
                        return;
                    }
                    path = Path.of(arg);
                }
            }
        }
        if (path == null) {
            path = Path.of(DEFAULT_CSV);
            if (!Files.exists(path)) {
                path = Path.of("contacts.csv");
            }
        }
        if (!Files.exists(path)) {
            System.err.println("no such file: " + path.toAbsolutePath());
            System.exit(2);
            return;
        }

        List<Contact> contacts = CsvContactReader.read(path);
        DedupeConfig config = (exactOnly ? DedupeConfig.exactOnly() : DedupeConfig.defaults())
                .withRequireIdentifierForNameAndCity(requireIdentifier);
        DedupeResult result = new DuplicateFinder(config).find(contacts);

        if (quiet) {
            System.out.printf("%d rows, %d duplicate groups, %d distinct people, %d to review (%d ms)%n",
                    result.totalContacts(), result.groups().size(), result.distinctPeople(),
                    result.suggestions().size(), result.elapsedMillis());
        } else {
            System.out.println(ReportPrinter.render(result));
        }
    }
}
