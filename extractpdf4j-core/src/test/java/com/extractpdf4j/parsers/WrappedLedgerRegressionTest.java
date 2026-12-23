package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.Table;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic layouts only: no customer documents or transactions. */
class WrappedLedgerRegressionTest {
    @TempDir Path directory;

    @Test
    void preservesWrappedDetailsAndCarriedBalanceAcrossPages() throws Exception {
        try (PDDocument document = ledger(false)) {
            var parser = new StreamParser();
            parser.pages("all");
            List<Table> tables = parser.parse(document);
            assertEquals(2, tables.size());
            for (Table table : tables) assertEquals(5, table.ncols());
            assertEquals(List.of(
                    List.of("Date", "Transactiontypeanddetails", "Withdrawals", "Deposits", "Balance"),
                    List.of("01 Jan", "Opening balance", "", "", "1,000.00"),
                    List.of("02 Jan", "VT Fictional merchant\nCard reference SYNTHETIC-001", "10.00", "", "990.00"),
                    List.of("03 Jan", "DC Example credit", "", "100.00", "1,090.00"),
                    List.of("04 Jan", "VT Demo purchase\n(fee included)\nCard reference SYNTHETIC-002", "25.00", "", "1,065.00")
            ), tables.get(0).asList());
            assertEquals(List.of(
                    List.of("Date", "Transactiontypeanddetails", "Withdrawals", "Deposits", "Balance"),
                    List.of("", "Balance brought forward from previous page", "", "", "1,065.00"),
                    List.of("05 Jan", "VT Example shop", "12.34", "", "1,052.66"),
                    List.of("06 Jan", "DC Demo credit", "", "50.00", "1,102.66"),
                    List.of("07 Jan", "BP Example payment", "20.00", "", "1,082.66")
            ), tables.get(1).asList());
            for (Table table : tables) {
                assertFalse(table.toCSV(',').contains("Totals at end of page"));
                assertFalse(table.toCSV(',').contains("Account summary"));
                assertFalse(table.toCSV(',').contains("Footer legend"));
            }
            Path file = directory.resolve("fictional.pdf");
            document.save(file.toFile());
            assertEquals(tables.stream().map(Table::asList).toList(),
                    new StreamParser(file.toString()).pages("all").parse().stream().map(Table::asList).toList());
        }
    }

    @Test
    void ambiguousRowsFallBackInsteadOfDroppingLaterTransactions() throws Exception {
        try (PDDocument document = ledger(true)) {
            var parser = new StreamParser();
            parser.pages("all");
            String csv = parser.parse(document).get(0).toCSV(',');
            assertTrue(csv.contains("Unrecognized content"));
            assertTrue(csv.contains("Example credit"));
            assertTrue(csv.contains("Account summary"));
        }
    }

    @Test
    void restoresWordSpacesWhenPdfPositionsWordsWithoutSpaceGlyphs() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream c = new PDPageContentStream(document, page)) {
                text(c, 45, 700, "Hello");
                float x = 45 + PDType1Font.HELVETICA.getStringWidth("Hello ") / 1000 * 8;
                text(c, x, 700, "world");
            }
            assertEquals("Hello world", new StreamParser().parse(document).get(0).cell(0, 0));
        }
    }

    @Test
    void bundledFictionalPdfMatchesTheGeneratedRegressionLayout() throws Exception {
        try (var input = getClass().getResourceAsStream("/statements/fictional-wrapped-ledger.pdf");
             PDDocument fixture = PDDocument.load(input);
             PDDocument generated = ledger(false)) {
            assertEquals(2, fixture.getNumberOfPages());
            var parser = new StreamParser();
            parser.pages("all");
            assertEquals(parser.parse(generated).stream().map(Table::asList).toList(),
                    parser.parse(fixture).stream().map(Table::asList).toList());
        }
    }

    private static PDDocument ledger(boolean ambiguous) throws Exception {
        PDDocument document = new PDDocument();
        for (int pageNumber = 0; pageNumber < 2; pageNumber++) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream c = new PDPageContentStream(document, page)) {
                text(c, 45, 780, "FICTIONAL TEST DATA - NOT A BANK-ISSUED DOCUMENT");
                text(c, 45, 760, "Account summary: fictional data only");
                text(c, 45, 740, "Upcoming automatic payments: demonstration");
                text(c, 45, 700, "Date");
                text(c, 82, 700, "Transactiontypeanddetails");
                text(c, 338, 700, "Withdrawals");
                text(c, 425, 700, "Deposits");
                text(c, 500, 700, "Balance");
                if (pageNumber == 0) {
                    row(c, 680, "01 Jan", "", "Opening balance", "", "", "1,000.00");
                    row(c, 660, "02 Jan", "VT", "Fictional merchant", "10.00", "", "990.00");
                    text(c, 100, 650, "Card reference SYNTHETIC-001");
                    if (ambiguous) text(c, 45, 640, "Unrecognized content");
                    row(c, 620, "03 Jan", "DC", "Example credit", "", "100.00", "1,090.00");
                    row(c, 600, "04 Jan", "VT", "Demo purchase", "25.00", "", "1,065.00");
                    text(c, 100, 590, "(fee included)");
                    text(c, 100, 580, "Card reference SYNTHETIC-002");
                    row(c, 550, "Totals at end of page", "", "", "$35.00", "$100.00", "$1,065.00");
                } else {
                    row(c, 680, "Balance brought forward from previous page", "", "", "", "", "1,065.00");
                    row(c, 660, "05 Jan", "VT", "Example shop", "12.34", "", "1,052.66");
                    row(c, 640, "06 Jan", "DC", "Demo credit", "", "50.00", "1,102.66");
                    row(c, 620, "07 Jan", "BP", "Example payment", "20.00", "", "1,082.66");
                    row(c, 550, "Totals at end of page", "", "", "$32.34", "$50.00", "$1,082.66");
                }
                text(c, 45, 530, "Footer legend - not a transaction");
            }
        }
        return document;
    }
    private static void row(PDPageContentStream c, float y, String date, String code, String details,
                            String debit, String credit, String balance) throws Exception {
        text(c, 45, y, date); text(c, 82, y, code); text(c, 100, y, details);
        right(c, 387, y, debit); right(c, 459, y, credit); right(c, 531, y, balance);
    }
    private static void right(PDPageContentStream c, float right, float y, String value) throws Exception {
        text(c, right - PDType1Font.HELVETICA.getStringWidth(value) / 1000 * 8, y, value);
    }
    private static void text(PDPageContentStream c, float x, float y, String value) throws Exception {
        if (value.isEmpty()) return;
        c.beginText(); c.setFont(PDType1Font.HELVETICA, 8); c.newLineAtOffset(x, y);
        c.showText(value); c.endText();
    }
}
