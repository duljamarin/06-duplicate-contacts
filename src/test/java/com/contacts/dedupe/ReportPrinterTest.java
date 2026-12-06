package com.contacts.dedupe;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ReportPrinter")
class ReportPrinterTest {

    @Test
    @DisplayName("states the verdict, the rows involved and the rule that fired")
    void explainsEveryDecision() {
        DedupeResult result = TestSupport.runAllRules(
                TestSupport.contact("1", "María García", "maria.garcia@gmail.com",
                        "+34 612 345 678", "Madrid"),
                TestSupport.contact("6", "Maria Garcia", "MARIA.GARCIA@GMAIL.COM ",
                        "612345678", "Madrid"),
                TestSupport.contact("5", "Carlos Pérez", "carlos@hotmail.com",
                        "+34 91 555 12 34", "Madrid"),
                TestSupport.contact("9", "Elena Pérez", "elena@gmail.com",
                        "+34 91 555 12 34", "Madrid"));

        String report = ReportPrinter.render(result);
        assertTrue(report.contains("rows examined .......... 4"), report);
        assertTrue(report.contains("distinct people ........ 3"), report);
        assertTrue(report.contains("MERGE"), report);
        assertTrue(report.contains("#1 María García"), report);
        assertTrue(report.contains("all four fields equal after normalization"), report);
        assertTrue(report.contains("REVIEW"), report);
        assertTrue(report.contains("possibly a shared household/office number"), report);
    }

    @Test
    @DisplayName("says so plainly when there is nothing to merge")
    void handlesACleanAddressBook() {
        String report = ReportPrinter.render(TestSupport.runAllRules(
                TestSupport.contact("1", "Ana Pons", "ana@acme.es", "612345678", "Madrid")));
        assertTrue(report.contains("duplicate groups ....... 0"), report);
        assertTrue(report.contains("(none)"), report);
    }
}
