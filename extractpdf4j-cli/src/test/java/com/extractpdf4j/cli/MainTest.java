package com.extractpdf4j.cli;

import com.extractpdf4j.helpers.Table;
import picocli.CommandLine;
import java.io.PrintWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Keeps this lightweight: verify usage output with no args. */
class MainTest {
    private final PrintStream origOut = System.out;
    private final PrintStream origErr = System.err;
    private ByteArrayOutputStream out;
    private ByteArrayOutputStream err;

    @BeforeEach
    void capture() {
        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out));
        System.setErr(new PrintStream(err));
    }

    @AfterEach
    void restore() {
        System.setOut(origOut);
        System.setErr(origErr);
    }

    @Test
    void printsUsageOnNoArgs() throws Exception {
        Main.main(new String[]{});
        String stdout = out.toString();
        String stderr = err.toString();
        assertTrue(stdout.contains("Usage:") || stderr.contains("Usage:"));
        assertTrue(stdout.contains("--mode") || stderr.contains("--mode"));
        assertTrue(stdout.contains("--json") || stderr.contains("--json"));
    }

    @Test
    void rejectsHandwritingWithPrintedOnlyProviderBeforeOpeningPdf() {
        CommandLine cli = new CommandLine(new Main());
        cli.setErr(new PrintWriter(err, true));
        assertTrue(cli.execute("missing.pdf", "--mode", "OCRSTREAM", "--ocr-engine", "tesseract",
                "--ocr-content", "HANDWRITTEN") != 0);
        assertTrue(err.toString().contains("does not support HANDWRITTEN"));
    }

    @Test
    void acceptsUnifiedModeAndRejectsIncompatibleHandwritingProvider() {
        CommandLine cli=new CommandLine(new Main());
        cli.setErr(new PrintWriter(err,true));
        assertTrue(cli.execute("missing.pdf","--mode","OCR","--ocr-engine","tesseract","--ocr-content","MIXED")!=0);
        assertTrue(err.toString().contains("does not support MIXED"));
    }

    @Test
    void rejectsMissingProviderWithoutSilentFallback() {
        CommandLine cli = new CommandLine(new Main());
        cli.setErr(new PrintWriter(err, true));
        assertTrue(cli.execute("missing.pdf", "--mode", "OCRSTREAM", "--ocr-engine", "not-installed") != 0);
        assertTrue(err.toString().contains("OCR provider is not installed"));
    }

    @Test
    void rejectsOcrOptionsForTextOnlyMode() {
        CommandLine cli = new CommandLine(new Main());
        cli.setErr(new PrintWriter(err, true));
        assertTrue(cli.execute("missing.pdf", "--mode", "STREAM", "--ocr-quality") != 0);
        assertTrue(err.toString().contains("require OCR, OCRSTREAM or HYBRID"));
    }

    @Test
    void rejectsInvalidRotationAndMalformedDocumentCorners() {
        CommandLine cli=new CommandLine(new Main());cli.setErr(new PrintWriter(err,true));
        assertTrue(cli.execute("missing.pdf","--mode","OCRSTREAM","--rotate","45")!=0);
        assertTrue(err.toString().contains("--rotate must be"));
        err.reset();cli=new CommandLine(new Main());cli.setErr(new PrintWriter(err,true));
        assertTrue(cli.execute("missing.pdf","--mode","OCRSTREAM","--document-corners","1,2")!=0);
        assertTrue(err.toString().contains("eight finite"));
    }

    @Test
    void writesSingleJsonDocumentForAllTables(@TempDir Path temporaryDirectory) throws Exception {
        Path output = temporaryDirectory.resolve("tables.json");
        Table table = new Table(List.of(List.of("Name", "Málaga")), List.of(), List.of());

        Main.writeJson(List.of(table), output.toString());

        assertTrue(Files.exists(output));
        assertEquals("{\"tables\":[{\"rows\":[[\"Name\",\"Málaga\"]]}]}", Files.readString(output));
    }
}
