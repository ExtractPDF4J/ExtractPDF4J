package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.Table;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class StreamLedgerRegionTest {
    @TempDir Path temporaryDirectory;

    @Test
    void fictionalNzdStatementExcludesProseAndPreservesEveryCell() throws Exception {
        try (var input = getClass().getResourceAsStream("/statements/fictional-nzd-statement.pdf");
             var document = PDDocument.load(input)) {
            var tables = new StreamParser().parse(document);
            assertEquals(1, tables.size());
            Table table = tables.get(0);
            assertEquals(5, table.ncols());
            assertEquals(21, table.nrows());
            assertEquals(List.of("Date", "Transaction description", "Withdrawals", "Deposits", "Balance"), table.asList().get(0));
            String[][] expected = {
                {"01 Nov", "Opening balance", "-", "-", "1,250.00"},
                {"01 Nov", "Salary credit", "-", "3,200.00", "4,450.00"},
                {"02 Nov", "Rent payment", "650.00", "-", "3,800.00"},
                {"03 Nov", "Supermarket groceries", "87.45", "-", "3,712.55"},
                {"04 Nov", "Public transport", "25.00", "-", "3,687.55"},
                {"05 Nov", "Electricity bill", "112.60", "-", "3,574.95"},
                {"07 Nov", "Cafe purchase", "14.50", "-", "3,560.45"},
                {"09 Nov", "Online shopping", "49.95", "-", "3,510.50"},
                {"10 Nov", "Transfer received", "-", "175.00", "3,685.50"},
                {"12 Nov", "Mobile plan", "35.00", "-", "3,650.50"},
                {"14 Nov", "Fuel purchase", "78.20", "-", "3,572.30"},
                {"15 Nov", "Salary credit", "-", "3,200.00", "6,772.30"},
                {"16 Nov", "Rent payment", "650.00", "-", "6,122.30"},
                {"18 Nov", "Pharmacy purchase", "23.80", "-", "6,098.50"},
                {"20 Nov", "Restaurant payment", "64.90", "-", "6,033.60"},
                {"22 Nov", "Internet bill", "85.00", "-", "5,948.60"},
                {"24 Nov", "Insurance premium", "92.50", "-", "5,856.10"},
                {"26 Nov", "Supermarket groceries", "105.35", "-", "5,750.75"},
                {"28 Nov", "Savings transfer", "1,000.00", "-", "4,750.75"},
                {"30 Nov", "Interest credit", "-", "2.45", "4,753.20"}
            };
            for (int i = 0; i < expected.length; i++) assertEquals(List.of(expected[i]), table.asList().get(i + 1));
            Path file = temporaryDirectory.resolve("statement.pdf");
            document.save(file.toFile());
            assertEquals(table.asList(), new StreamParser(file.toString()).parse().get(0).asList());
        }
    }

    @Test
    void recognizesHeaderAliasesNumericDatesAndRightAlignedAmounts() throws Exception {
        try (var document = ledger("01/11/2026", "debit", "credit", "12.50")) {
            Table table = new StreamParser().parse(document).get(0);
            assertEquals(3, table.nrows());
            assertEquals(List.of("01/11/2026", "Coffee", "12.50", "-", "987.50"), table.asList().get(1));
        }
    }

    @Test
    void ambiguousAmountFallsBackWithoutDroppingAnyPageText() throws Exception {
        try (var document = ledger("01/11/2026", "debit", "credit", "pending")) {
            String csv = new StreamParser().parse(document).get(0).toCSV(',');
            assertTrue(csv.contains("SAMPLE BANK"));
            assertTrue(csv.contains("pending"));
            assertTrue(csv.contains("Footer"));
        }
    }

    @Test
    void interruptedLedgerDoesNotSilentlyDiscardLaterTransactions() throws Exception {
        try (var document = ledger("01/11/2026", "debit", "credit", "12.50")) {
            try (var content = new PDPageContentStream(document, document.getPage(0),
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                text(content, 135, 620, "Wrapped transaction details");
            }
            String csv = new StreamParser().parse(document).get(0).toCSV(',');
            assertTrue(csv.contains("Wrapped transaction details"));
            assertTrue(csv.contains("Salary"));
            assertTrue(csv.contains("SAMPLE BANK"));
        }
    }

    private static PDDocument ledger(String date, String debit, String credit, String amount) throws Exception {
        var document = new PDDocument();
        var page = new PDPage();
        document.addPage(page);
        try (var content = new PDPageContentStream(document, page)) {
            text(content, 40, 740, "SAMPLE BANK");
            String[][] rows = {{"Date", "Details", debit, credit, "Balance"},
                {date, "Coffee", amount, "-", "987.50"},
                {date, "Salary", "-", "200.00", "1,187.50"}};
            float[] x = {40, 135, 330, 420, 520};
            for (int r = 0; r < rows.length; r++) for (int col = 0; col < 5; col++) {
                float position = x[col];
                if (col >= 2) position -= PDType1Font.HELVETICA.getStringWidth(rows[r][col]) / 1000 * 8;
                text(content, position, 650 - r * 20, rows[r][col]);
            }
            text(content, 40, 500, "Footer");
        }
        return document;
    }
    private static void text(PDPageContentStream content, float x, float y, String value) throws Exception {
        content.beginText(); content.setFont(PDType1Font.HELVETICA, 8);
        content.newLineAtOffset(x, y); content.showText(value); content.endText();
    }
}
