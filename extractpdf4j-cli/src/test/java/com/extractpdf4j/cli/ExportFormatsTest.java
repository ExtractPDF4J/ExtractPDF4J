package com.extractpdf4j.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class ExportFormatsTest {
    @TempDir Path temporaryDirectory;

    @Test
    void exportsBothPagesAndPreservesExistingFormats() throws Exception {
        Path pdf = temporaryDirectory.resolve("invoice.pdf");
        try (InputStream fixture = getClass().getResourceAsStream("/fictional-invoice-lines.pdf")) {
            Files.copy(fixture, pdf);
        }
        String expectedJsonLines = """
                {"table":1,"row":1,"cells":["LineID","Description","Amount"]}
                {"table":1,"row":2,"cells":["0001","Field kit","120.50"]}
                {"table":1,"row":3,"cells":["0002","Installation","84.00"]}
                {"table":2,"row":1,"cells":["LineID","Description","Amount"]}
                {"table":2,"row":2,"cells":["0003","Credit, \\"return\\"","-20.25"]}
                {"table":2,"row":3,"cells":["0004","Cable set","15.75"]}
                """;

        Path csv = temporaryDirectory.resolve("tables.csv");
        assertEquals(0, new CommandLine(new Main()).execute(
                pdf.toString(), "--mode", "STREAM", "--format", "csv", "--out", csv.toString()));
        assertEquals(List.of("LineID,Description,Amount", "0001,Field kit,120.50", "0002,Installation,84.00"),
                Files.readAllLines(temporaryDirectory.resolve("tables-1.csv")));
        assertEquals(List.of("LineID,Description,Amount", "0003,\"Credit, \"\"return\"\"\",-20.25", "0004,Cable set,15.75"),
                Files.readAllLines(temporaryDirectory.resolve("tables-2.csv")));

        Path jsonl = temporaryDirectory.resolve("tables.jsonl");
        assertEquals(0, new CommandLine(new Main()).execute(
                pdf.toString(), "--mode", "STREAM", "--format", "jsonl", "--out", jsonl.toString()));
        assertEquals(expectedJsonLines, Files.readString(jsonl));

        PrintStream originalOut = System.out;
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        try (PrintStream captured = new PrintStream(stdout, false, StandardCharsets.UTF_8)) {
            System.setOut(captured);
            assertEquals(0, new CommandLine(new Main()).execute(
                    pdf.toString(), "--mode", "STREAM", "--format", "jsonl"));
        } finally {
            System.setOut(originalOut);
        }
        assertEquals(expectedJsonLines, stdout.toString(StandardCharsets.UTF_8));

        Path xlsx = temporaryDirectory.resolve("tables.xlsx");
        assertEquals(0, new CommandLine(new Main()).execute(
                pdf.toString(), "--mode", "STREAM", "--format", "xlsx", "--out", xlsx.toString()));
        try (InputStream input = Files.newInputStream(xlsx); XSSFWorkbook workbook = new XSSFWorkbook(input)) {
            assertEquals(2, workbook.getNumberOfSheets());
            assertEquals("Table 1", workbook.getSheetName(0));
            assertEquals("Table 2", workbook.getSheetName(1));
            assertEquals(3, workbook.getSheetAt(0).getPhysicalNumberOfRows());
            assertEquals(3, workbook.getSheetAt(1).getPhysicalNumberOfRows());
            assertEquals("Amount", workbook.getSheetAt(0).getRow(0).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, workbook.getSheetAt(0).getRow(1).getCell(0).getCellType());
            assertEquals("0001", workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
            assertEquals("Credit, \"return\"", workbook.getSheetAt(1).getRow(1).getCell(1).getStringCellValue());
            assertEquals("-20.25", workbook.getSheetAt(1).getRow(1).getCell(2).getStringCellValue());
        }

        Path legacyJson = temporaryDirectory.resolve("legacy.json");
        assertEquals(0, new CommandLine(new Main()).execute(
                pdf.toString(), "--mode", "STREAM", "--json", "--out", legacyJson.toString()));
        assertEquals("""
                {"tables":[{"rows":[["LineID","Description","Amount"],["0001","Field kit","120.50"],["0002","Installation","84.00"]]},{"rows":[["LineID","Description","Amount"],["0003","Credit, \\"return\\"","-20.25"],["0004","Cable set","15.75"]]}]}"""
                .strip(), Files.readString(legacyJson));
    }

    @Test
    void writesDebugDiagnosticsToStderrWhileHybridExportsJsonLines() throws Exception {
        Path pdf = temporaryDirectory.resolve("invoice.pdf");
        try (InputStream fixture = getClass().getResourceAsStream("/fictional-invoice-lines.pdf")) {
            Files.copy(fixture, pdf);
        }
        Path debugDirectory = temporaryDirectory.resolve("debug");
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        try (PrintStream capturedOut = new PrintStream(stdout, false, StandardCharsets.UTF_8);
                PrintStream capturedErr = new PrintStream(stderr, false, StandardCharsets.UTF_8)) {
            System.setOut(capturedOut);
            System.setErr(capturedErr);
            assertEquals(0, new CommandLine(new Main()).execute(
                    pdf.toString(), "--format", "jsonl", "--pages", "1", "--dpi", "150",
                    "--debug", "--debug-dir", debugDirectory.toString()));
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }

        assertEquals("""
                {"table":1,"row":1,"cells":["LineID","Description","Amount"]}
                {"table":1,"row":2,"cells":["0001","Field kit","120.50"]}
                {"table":1,"row":3,"cells":["0002","Installation","84.00"]}
                """, stdout.toString(StandardCharsets.UTF_8));
        Path overlay = debugDirectory.resolve("debug_lattice_grid_page1_table1.png");
        assertTrue(Files.size(overlay) > 0);
        assertTrue(stderr.toString(StandardCharsets.UTF_8).contains("Wrote debug grid: " + overlay));
    }

    @Test
    void rejectsInvalidOutputOptionsBeforeOpeningPdf() {
        assertInvalidOutput("--format xlsx requires --out", "missing.pdf", "--format", "xlsx");
        assertInvalidOutput("Use either --json or --format", "missing.pdf", "--format", "csv", "--json");
        assertInvalidOutput("Choose csv, jsonl, or xlsx.", "missing.pdf", "--format", "xml");
    }

    private static void assertInvalidOutput(String expected, String... args) {
        StringWriter errors = new StringWriter();
        CommandLine command = new CommandLine(new Main()).setErr(new PrintWriter(errors));
        assertNotEquals(0, command.execute(args));
        assertTrue(errors.toString().contains(expected), errors::toString);
    }
}
