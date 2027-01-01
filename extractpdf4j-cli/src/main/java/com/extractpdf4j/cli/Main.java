package com.extractpdf4j.cli;

import com.extractpdf4j.helpers.JsonExporter;
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.BaseParser;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;
import com.extractpdf4j.parsers.HybridParser;
import com.extractpdf4j.parsers.LatticeParser;
import com.extractpdf4j.parsers.OcrStreamParser;
import com.extractpdf4j.parsers.StreamParser;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Main
 *
 * <p>
 * CLI entry point for ExtractPDF4J. Parses command-line flags, constructs the
 * appropriate parser (stream / lattice / ocrstream / hybrid), runs extraction,
 * and writes CSV, JSON, JSON Lines, or XLSX output.
 * </p>
 *
 * <h3>Synopsis</h3>
 * 
 * <pre>{@code
 * java -jar extractpdf4j-cli-1.0.0.jar <pdf>
 *      [--mode stream|lattice|ocrstream|hybrid]
 *      [--pages 1|all|1,3-5]
 *      [--sep ,]
 *      [--out out.csv]
 *      [--format csv|jsonl|xlsx | --json]
 *      [--debug]
 *      [--dpi 300]
 *      [--ocr auto|cli|bytedeco]
 *      [--keep-cells]
 *      [--debug-dir <dir>]
 *      [--min-score 0-1]
 *      [--require-headers Date,Description,Balance]
 * }</pre>
 *
 * <h3>Notes</h3>
 * <ul>
 * <li>When <code>--out</code> is omitted, tables are printed to STDOUT in the
 * selected text output format. XLSX requires <code>--out</code>.</li>
 * <li>When multiple tables are exported as CSV and <code>--out</code> is provided, files
 * are
 * numbered by suffix (e.g., <code>out-1.csv</code>,
 * <code>out-2.csv</code>).</li>
 * <li><code>--pages</code> accepts <code>"1"</code>, <code>"2-5"</code>,
 * <code>"1,3-4"</code>, or <code>"all"</code>.</li>
 * <li><code>--ocr</code> sets a system property read by the OCR helpers;
 * values: <i>auto</i>, <i>cli</i>, or <i>bytedeco</i>.</li>
 * </ul>
 *
 * <p>
 * The process returns a non-zero exit status when Picocli reports an error.
 * </p>
 *
 * @author Mehuli Mukherjee
 * @since 2025
 */
@Command(name = "extractpdf4j", mixinStandardHelpOptions = true, description = "%nExtract PDF tables or use unified OCR for document text, layout and source-linked fields from PDF/PNG/JPEG.%n", footer = {
        "%nExamples:%n",
        "  Extract all tables from a PDF using default (hybrid) mode:",
        "    extractpdf4j document.pdf%n",
        "  Extract tables from specific pages and save to a file:",
        "    extractpdf4j invoice.pdf --pages 1,3-5 --out tables.csv%n",
        "  Export all detected tables as JSON:",
        "    extractpdf4j invoice.pdf --json --out tables.json%n",
        "  Use lattice mode for PDFs with visible table borders:",
        "    extractpdf4j report.pdf --mode LATTICE --dpi 150%n",
        "  Use unified OCR for a scanned document or image:",
        "    extractpdf4j receipt.png --mode OCR --out document.json%n",
        "  Use legacy OCRSTREAM for scanned tables with custom headers:",
        "    extractpdf4j scanned.pdf --mode OCRSTREAM --require-headers Date,Amount%n",
        "%nFor more information, visit: https://github.com/extractpdf4j/ExtractPDF4J"
})
public class Main implements Runnable {

    @Spec
    private CommandSpec spec;

    @Parameters(index = "0", description = "Path to the input PDF (or PNG/JPEG in OCR mode).")
    private String pdf;

    @Option(names = { "-m", "--mode" }, description = "Extraction mode: STREAM, LATTICE, HYBRID, OCR (legacy OCRSTREAM also accepted).%n" +
            "  STREAM    - Text-based PDFs (invisible table structure)%n" +
            "  LATTICE   - PDFs with visible table borders/lines%n" +
            "  OCR       - Full document OCR (JSON by default; optional table export)%n" +
            "  OCRSTREAM - Legacy scanned table extraction%n" +
            "  HYBRID    - Auto-selects best mode per page (default)", defaultValue = "HYBRID")
    private Mode mode;

    @Option(names = { "-p", "--pages" }, description = "Pages to extract tables from.%n" +
            "  Examples: '1' (first page), '1,3-5' (pages 1 and 3-5), 'all' (all pages)%n" +
            "  Default: ${DEFAULT-VALUE}", defaultValue = "all")
    private String pages;

    @Option(names = { "-s",
            "--sep" }, description = "Field separator character for CSV output. Default: '${DEFAULT-VALUE}'", defaultValue = ",")
    private String sep;

    @Option(names = { "-o", "--out" }, description = "Output file path. Required for XLSX.%n" +
            "  Without it, text formats are printed to STDOUT.%n" +
            "  For multiple CSV tables, files are numbered (e.g., out-1.csv, out-2.csv).")
    private String out;

    @Option(names = "--json", description = "Output all detected tables as one JSON document. " +
            "When used with --out, writes a single JSON file.")
    private boolean json;

    @Option(names = "--format", description = "Export format: csv (default), jsonl, or xlsx. "
            + "Use --json separately for a JSON document.")
    private String format;

    @Option(names = { "-d", "--debug" }, description = "Enable debug mode to output diagnostic information.")
    private boolean debug;

    @Option(names = "--dpi", description = "Resolution (DPI) for rendering PDF pages during OCR/lattice detection.%n" +
            "  Higher values improve accuracy but increase processing time.%n" +
            "  Default: ${DEFAULT-VALUE}", defaultValue = "300")
    private float dpi;

    @Option(names = "--ocr", description = "OCR engine selection:%n" +
            "  auto     - Automatically select available engine (default)%n" +
            "  cli      - Use Tesseract command-line tool%n" +
            "  bytedeco - Use Tesseract via Bytedeco native bindings")
    private String ocrMode;

    @Option(names = "--ocr-engine", description = "OCR provider ID: tesseract, paddleocr (experimental, opt-in), trocr (English handwriting), or an installed ServiceLoader provider")
    private String ocrEngineId;

    @Option(names = "--ocr-language", description = "OCR language(s), for example eng+hin (installed provider language models required)")
    private String ocrLanguage;

    @Option(names="--ocr-dewarp",description="OCR: conservative curved-page rectification with source geometry")
    private boolean dewarp;
    @Option(names="--ocr-adaptive",description="OCR: detect a prominent photographic page boundary and normalize its illumination")
    private boolean adaptivePreparation;
    @Option(names="--ocr-auto-orient",description="OCR: bounded local Tesseract orientation probe")
    private boolean autoOrientation;
    @Option(names="--ocr-mrz-retry",description="OCR: attempt a dedicated printed MRZ crop when primary identity-document recognition is incomplete")
    private boolean mrzRetry;
    @Option(names="--ocr-calibration-profile",description="OCR: independently fitted field confidence profile CSV; does not change observed values")
    private String calibrationProfile;
    @Option(names="--ocr-no-recovery",description="OCR: disable adaptive low-quality page recovery")
    private boolean noRecovery;
    @Option(names="--ocr-neural-recovery",description="OCR: allow experimental provisioned local PaddleOCR for weak-page and region recovery")
    private boolean neuralRecovery;
    @Option(names="--ocr-region-routing",description="OCR: experimental region routing, off by default. Consensus also requires -Dextractpdf4j.ocr.ensemble=true") private boolean regionRouting;
    @Option(names="--ocr-hierarchical-layout",description="OCR: nested ruled-table proposals") private boolean hierarchicalLayout;
    @Option(names="--ocr-neural-layout",description="OCR: provisioned neural layout and optional table structure proposals") private boolean neuralLayout;
    @Option(names="--ocr-multimodal",description="OCR: provisioned multimodal semantic token classifier (review-only)") private boolean multimodal;
    @Option(names="--ocr-no-artifacts",description="OCR: skip local barcode and checkbox candidate detection")
    private boolean noArtifacts;
    @Option(names="--document-fields",description="OCR: export semantic fields/records/artifacts as a long-form CSV or XLSX instead of detected tables")
    private boolean documentFields;
    @Option(names="--require-fields",description="OCR: comma-separated semantic keys required somewhere in selected pages")
    private String requireFields;
    @Option(names="--unique-fields",description="OCR: comma-separated semantic keys which must not have conflicting observed values")
    private String uniqueFields;
    @Option(names="--searchable-pdf",description="OCR: write an invisible text layer to a separate copy of the input PDF")
    private String searchablePdf;
    @Option(names="--ocr-font",description="TrueType Unicode font path for searchable PDF text (must cover recognized scripts)")
    private String ocrFont;

    @Option(names = "--ocr-quality", description = "Opt in to small-angle deskew, table-region proposals and bounded uncertain-region retries")
    private boolean ocrQuality;

    @Option(names = "--ocr-content", defaultValue = "PRINTED", description = "Content: PRINTED, HANDWRITTEN or MIXED; provider must support it")
    private com.extractpdf4j.ocr.OcrEngine.Content ocrContent;

    @Option(names = "--ocr-evidence", description = "Write raw OCR text, source boxes, confidence and review decisions as a separate JSON file")
    private String ocrEvidencePath;

    @Option(names = "--rotate",defaultValue="0",description="Explicit clockwise image rotation: 0, 90, 180 or 270 degrees")
    private int imageRotation;
    @Option(names = "--normalize-illumination",description="Opt in to background illumination normalization for photographed scans")
    private boolean normalizeIllumination;
    @Option(names = "--document-corners",description="Eight comma-separated source-pixel coordinates: TLx,TLy,TRx,TRy,BRx,BRy,BLx,BLy")
    private String documentCorners;
    @Option(names = "--ledger-columns",description="Validate decimal-dot ledger balances; zero-based debit,credit,balance columns (enables OCR quality layout)")
    private String ledgerColumns;
    @Option(names = "--ledger-first-row",defaultValue="1",description="Zero-based first data row for ledger validation; default skips one header row")
    private int ledgerFirstRow;

    @Option(names = "--keep-cells", description = "Preserve individual cell boundaries in lattice/hybrid modes.%n" +
            "  Useful for debugging cell detection issues.")
    private boolean keepCells;

    @Option(names = "--debug-dir", description = "Directory path for saving debug artifacts (images, overlays).%n" +
            "  Default: ./debug")
    private String debugDirPath;

    @Option(names = "--min-score", description = "Minimum confidence score (0.0-1.0) for hybrid mode table detection.%n"
            +
            "  Tables below this threshold are discarded. Default: ${DEFAULT-VALUE}", defaultValue = "0")
    private double minScore;

    @Option(names = "--require-headers", description = "Comma-separated list of required column headers for OCR stream mode.%n"
            +
            "  Example: --require-headers Date,Description,Amount")
    private String requiredHeadersCsv;

    /** Prints CLI usage and examples to STDOUT. */
    private static void usage() {
        CommandLine.usage(new Main(), System.out);
    }

    /**
     * Program entry point.
     *
     * <p>
     * Parses flags, constructs a {@link BaseParser} (or subclass), runs extraction,
     * then writes the requested output. Invalid options report usage and return
     * a non-zero exit status.
     * </p>
     *
     * @param args command-line arguments (see {@link #usage()} for details)
     * @throws Exception if an unrecoverable I/O error occurs during parsing/writing
     */
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            usage();
            return;
        }
        int exitCode = new CommandLine(new Main()).execute(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    @Override
    public void run() {
        ExportFormat outputFormat = resolveFormat();
        validateOutputPaths();
        if (outputFormat == ExportFormat.XLSX && (out == null || out.isBlank())) {
            throw new CommandLine.ParameterException(spec.commandLine(), "--format xlsx requires --out");
        }
        if (ocrMode != null) {
            System.setProperty("ocr", ocrMode);
        }

        File dbgDir = (debugDirPath == null) ? new File("debug") : new File(debugDirPath);
        BaseParser parser;
        switch (mode) {
            case STREAM:
                parser = new StreamParser(pdf);
                break;
            case LATTICE:
                parser = new LatticeParser(pdf)
                        .dpi(dpi)
                        .debug(debug)
                        .keepCells(keepCells)
                        .debugDir(dbgDir);
                break;
            case OCR:
                if (requiredHeadersCsv != null && !requiredHeadersCsv.isBlank())
                    throw new CommandLine.ParameterException(spec.commandLine(), "--require-headers is a legacy OCRSTREAM table option");
                parser = new IntelligentOcrParser(pdf).dpi(dpi);
                break;
            case OCRSTREAM:
                parser = new OcrStreamParser(pdf)
                        .dpi(dpi)
                        .debug(debug)
                        .debugDir(dbgDir)
                        .requiredHeaders(parseHeaders(requiredHeadersCsv));
                break;
            case HYBRID:
            default:
                parser = new HybridParser(pdf)
                        .dpi(dpi)
                        .debug(debug)
                        .keepCells(keepCells)
                        .debugDir(dbgDir)
                        .minScore(minScore);
                break;
        }

        if (mode == Mode.OCR || ocrEngineId != null || ocrQuality || ocrContent != com.extractpdf4j.ocr.OcrEngine.Content.PRINTED) {
            var engine = ocrEngineId == null ? (mode == Mode.OCR?com.extractpdf4j.ocr.OcrEngines.forContent(ocrContent):com.extractpdf4j.ocr.OcrEngines.configured())
                    : com.extractpdf4j.ocr.OcrEngines.discover().get(ocrEngineId);
            if (engine == null) throw new CommandLine.ParameterException(spec.commandLine(), "OCR provider is not installed: " + ocrEngineId);
            if (!engine.supportedContent().contains(ocrContent))
                throw new CommandLine.ParameterException(spec.commandLine(), "OCR provider does not support " + ocrContent);
            var options=(ocrQuality || mode == Mode.OCR ? com.extractpdf4j.ocr.OcrOptions.quality() : com.extractpdf4j.ocr.OcrOptions.defaults()).withContent(ocrContent);
            if (parser instanceof IntelligentOcrParser ocr) ocr.ocrEngine(engine).ocrOptions(options);
            else if (parser instanceof OcrStreamParser ocr) ocr.ocrEngine(engine).ocrOptions(options).normalizeText(false);
            else if (parser instanceof HybridParser hybrid) hybrid.ocrEngine(engine).ocrOptions(options);
            else throw new CommandLine.ParameterException(spec.commandLine(), "OCR provider options require OCR, OCRSTREAM or HYBRID");
        }
        if(imageRotation!=0||normalizeIllumination||documentCorners!=null) {
            if(imageRotation!=0&&imageRotation!=90&&imageRotation!=180&&imageRotation!=270)throw new CommandLine.ParameterException(spec.commandLine(),"--rotate must be 0, 90, 180 or 270");
            List<com.extractpdf4j.ocr.OcrImageOptions.Point> corners=new ArrayList<>();
            if(documentCorners!=null) {
                try{String[] values=documentCorners.split(",");if(values.length!=8)throw new IllegalArgumentException();for(int i=0;i<8;i+=2)corners.add(new com.extractpdf4j.ocr.OcrImageOptions.Point(Double.parseDouble(values[i].trim()),Double.parseDouble(values[i+1].trim())));}
                catch(IllegalArgumentException e){throw new CommandLine.ParameterException(spec.commandLine(),"--document-corners requires eight finite comma-separated numbers");}
            }
            var preparation=new com.extractpdf4j.ocr.OcrImageOptions(imageRotation/90,normalizeIllumination,corners);
            if(parser instanceof IntelligentOcrParser ocr)ocr.imagePreparation(preparation);else if(parser instanceof OcrStreamParser ocr)ocr.imagePreparation(preparation);else if(parser instanceof HybridParser hybrid)hybrid.imagePreparation(preparation);
            else throw new CommandLine.ParameterException(spec.commandLine(),"Image preparation options require OCR, OCRSTREAM or HYBRID");
        }
        if(ledgerColumns!=null) {
            try {
                String[] values=ledgerColumns.split(",");if(values.length!=3)throw new IllegalArgumentException();
                var validator=new com.extractpdf4j.ocr.LedgerBalanceValidator(Integer.parseInt(values[0].trim()),Integer.parseInt(values[1].trim()),Integer.parseInt(values[2].trim()),ledgerFirstRow);
                var validators=List.<com.extractpdf4j.ocr.OcrTableValidator>of(validator);
                if(parser instanceof IntelligentOcrParser ocr)ocr.tableValidators(validators);else if(parser instanceof OcrStreamParser ocr)ocr.tableValidators(validators);else if(parser instanceof HybridParser hybrid)hybrid.tableValidators(validators);
                else throw new IllegalArgumentException();
            }catch(IllegalArgumentException e){throw new CommandLine.ParameterException(spec.commandLine(),"--ledger-columns requires distinct zero-based debit,credit,balance columns and OCR, OCRSTREAM or HYBRID");}
        }
        if(ocrLanguage!=null) {
            if(parser instanceof IntelligentOcrParser ocr)ocr.language(ocrLanguage);
            else throw new CommandLine.ParameterException(spec.commandLine(), "--ocr-language requires OCR mode; legacy modes accept tess.lang");
        }
        if(calibrationProfile!=null||dewarp||adaptivePreparation||autoOrientation||mrzRetry||noArtifacts||noRecovery||neuralRecovery||regionRouting||neuralLayout||hierarchicalLayout||multimodal||documentFields||searchablePdf!=null||ocrFont!=null||requireFields!=null||uniqueFields!=null) {
            if(!(parser instanceof IntelligentOcrParser intelligent))
                throw new CommandLine.ParameterException(spec.commandLine(),"Document OCR options require --mode OCR");
            intelligent.adaptivePreparation(adaptivePreparation,autoOrientation).visualArtifacts(!noArtifacts).dedicatedMrzRetry(mrzRetry).pageRecovery(!noRecovery).curvedPageDewarp(dewarp);
            if(regionRouting)intelligent.regionRouting(com.extractpdf4j.ocr.OcrRegionRouter.configured());
            if(neuralLayout)intelligent.layoutEngine(com.extractpdf4j.ocr.NeuralLayoutEngine.configured());
            if(hierarchicalLayout)intelligent.hierarchicalLayout();
            if(multimodal)intelligent.multimodalTagger(com.extractpdf4j.ocr.OcrMultimodalTagger.configured());
            if(neuralRecovery)intelligent.neuralRecovery(new com.extractpdf4j.ocr.PaddleOcrEngine(true)).neuralRegionRecovery(true);
            intelligent.fieldSchema(new com.extractpdf4j.ocr.OcrFieldSchema(new java.util.LinkedHashSet<>(parseHeaders(requireFields)),new java.util.LinkedHashSet<>(parseHeaders(uniqueFields))));
            if(documentFields&&(format==null||!(outputFormat==ExportFormat.CSV||outputFormat==ExportFormat.XLSX)))
                throw new CommandLine.ParameterException(spec.commandLine(),"--document-fields requires --format csv or xlsx");
            if(ocrFont!=null&&searchablePdf==null)throw new CommandLine.ParameterException(spec.commandLine(),"--ocr-font requires --searchable-pdf");
            if(searchablePdf!=null&&!pdf.toLowerCase(Locale.ROOT).endsWith(".pdf"))throw new CommandLine.ParameterException(spec.commandLine(),"--searchable-pdf requires a PDF input");
            if(searchablePdf!=null&&out!=null&&java.nio.file.Path.of(searchablePdf).toAbsolutePath().normalize().equals(java.nio.file.Path.of(out).toAbsolutePath().normalize()))
                throw new CommandLine.ParameterException(spec.commandLine(),"Searchable PDF and other output paths must differ");
        }
        parser.pages(pages);

        List<Table> tables;
        try {
            tables = parser.parse();
        } catch (Exception e) {
            throw new CommandLine.ExecutionException(new CommandLine(this), e.getMessage(), e);
        }

        if (ocrEvidencePath != null) {
            var evidence = parser instanceof IntelligentOcrParser intelligent ? intelligent.ocrEvidence()
                    : parser instanceof OcrStreamParser ocr ? ocr.ocrEvidence()
                    : parser instanceof HybridParser hybrid ? hybrid.ocrEvidence() : java.util.List.<com.extractpdf4j.ocr.OcrEvidence>of();
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of(ocrEvidencePath),
                        com.extractpdf4j.ocr.OcrEvidenceJson.export(evidence,parser instanceof HybridParser hybrid?hybrid.routingDecisions():java.util.List.of()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException e) { throw new CommandLine.ExecutionException(spec.commandLine(), "Could not write OCR evidence", e); }
        }

        if(parser instanceof IntelligentOcrParser intelligent) {
            if(searchablePdf!=null) {
                try {
                    var result=com.extractpdf4j.ocr.SearchablePdfExporter.export(java.nio.file.Path.of(pdf),java.nio.file.Path.of(searchablePdf),
                            intelligent.document(),ocrFont==null?null:java.nio.file.Path.of(ocrFont));
                    System.err.println("Searchable PDF: overlaid "+result.overlaidPages().size()+" pages; skipped "+result.pagesWithExistingText().size()+" with existing text.");
                }catch(IOException e){throw new CommandLine.ExecutionException(spec.commandLine(),"Could not write searchable PDF",e);}
            }
            if(documentFields)tables=List.of(outputFormat==ExportFormat.CSV?com.extractpdf4j.ocr.OcrDocumentExports.spreadsheetSafeTable(intelligent.document()):com.extractpdf4j.ocr.OcrDocumentExports.semanticTable(intelligent.document()));
        }
        if (parser instanceof IntelligentOcrParser intelligent && format == null) {
            com.extractpdf4j.ocr.OcrConfidenceProfile profile=null;
            if(calibrationProfile!=null)try{profile=com.extractpdf4j.ocr.OcrConfidenceProfile.load(java.nio.file.Path.of(calibrationProfile));}
            catch(java.io.IOException e){throw new CommandLine.ExecutionException(spec.commandLine(),"Could not load calibration profile",e);}
            String documentJson=OcrDocumentJson.export(intelligent.document(),profile);
            try {
                if(out==null)System.out.println(documentJson);
                else Files.writeString(java.nio.file.Path.of(out),documentJson,StandardCharsets.UTF_8);
            } catch(IOException e) {
                throw new CommandLine.ExecutionException(spec.commandLine(),"Could not write OCR document",e);
            }
            return;
        }

        if (tables.isEmpty()) {
            System.err.println("No tables detected.");
            return;
        }

        if (json) {
            writeJson(tables, out);
        } else if (outputFormat == ExportFormat.JSONL) {
            writeJsonLines(tables, out);
        } else if (outputFormat == ExportFormat.XLSX) {
            writeWorkbook(tables, out);
        } else if (out == null) {
            int i = 1;
            for (Table table : tables) {
                System.out.println("### Table " + (i++));
                System.out.println(table.toCSV(sep.charAt(0)));
                System.out.println();
            }
        } else {
            writeTables(tables, out, sep.charAt(0));
        }
    }

    private void validateOutputPaths() {
        if(mode!=Mode.OCR)return;
        List<java.nio.file.Path> seen=new ArrayList<>();
        seen.add(java.nio.file.Path.of(pdf).toAbsolutePath().normalize());
        if(calibrationProfile!=null)seen.add(java.nio.file.Path.of(calibrationProfile).toAbsolutePath().normalize());
        for(String path:new String[]{out,ocrEvidencePath,searchablePdf})if(path!=null) {
            var target=java.nio.file.Path.of(path).toAbsolutePath().normalize();
            for(var prior:seen) {
                boolean same=prior.equals(target);
                try{if(!same&&Files.exists(prior)&&Files.exists(target))same=Files.isSameFile(prior,target);}catch(IOException e){throw new CommandLine.ParameterException(spec.commandLine(),"Could not verify OCR output paths");}
                if(same)throw new CommandLine.ParameterException(spec.commandLine(),"OCR source and output paths must all be distinct");
            }
            seen.add(target);
        }
    }

    private ExportFormat resolveFormat() {
        if (format == null) {
            return ExportFormat.CSV;
        }
        if (json) {
            throw new CommandLine.ParameterException(spec.commandLine(), "Use either --json or --format");
        }
        try {
            return ExportFormat.valueOf(format.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CommandLine.ParameterException(spec.commandLine(),
                    "Unknown --format '" + format + "'. Choose csv, jsonl, or xlsx.");
        }
    }

    private static List<String> parseHeaders(String csv) {
        if (csv == null || csv.isBlank()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(csv.toLowerCase().split("\\s*,\\s*")));
    }

    private static void writeTables(List<Table> tables, String outPath, char separator) {
        File outFile = new File(outPath);

        if (tables.size() == 1) {
            try (FileWriter fw = new FileWriter(outFile, StandardCharsets.UTF_8)) {
                fw.write(tables.get(0).toCSV(separator));
            } catch (Exception e) {
                throw new CommandLine.ExecutionException(new CommandLine(new Main()), e.getMessage(), e);
            }
            System.out.println("Wrote " + outFile.getAbsolutePath());
            return;
        }

        String base = outFile.getName();
        String prefix = base;
        String ext = "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            prefix = base.substring(0, dot);
            ext = base.substring(dot);
        }
        File parent = outFile.getParentFile();
        if (parent == null) {
            parent = new File(".");
        }

        int i = 1;
        for (Table table : tables) {
            File file = new File(parent, prefix + "-" + i + ext);
            try (FileWriter fw = new FileWriter(file, StandardCharsets.UTF_8)) {
                fw.write(table.toCSV(separator));
            } catch (Exception e) {
                throw new CommandLine.ExecutionException(new CommandLine(new Main()), e.getMessage(), e);
            }
            System.out.println("Wrote " + file.getAbsolutePath());
            i++;
        }
    }

    static void writeJson(List<Table> tables, String outPath) {
        String output = JsonExporter.export(tables);
        if (outPath == null) {
            System.out.println(output);
            return;
        }

        File outFile = new File(outPath);
        try {
            Files.writeString(outFile.toPath(), output, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CommandLine.ExecutionException(new CommandLine(new Main()), e.getMessage(), e);
        }
        System.out.println("Wrote " + outFile.getAbsolutePath());
    }

    private static void writeJsonLines(List<Table> tables, String outPath) {
        String lines = JsonExporter.exportLines(tables);
        if (outPath == null) {
            System.out.writeBytes(lines.getBytes(StandardCharsets.UTF_8));
            return;
        }
        File outFile = new File(outPath);
        try {
            Files.writeString(outFile.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CommandLine.ExecutionException(new CommandLine(new Main()), e.getMessage(), e);
        }
        System.out.println("Wrote " + outFile.getAbsolutePath());
    }

    private static void writeWorkbook(List<Table> tables, String outPath) {
        File outFile = new File(outPath);
        try {
            XlsxExporter.write(tables, outFile.toPath());
        } catch (IOException | IllegalArgumentException e) {
            throw new CommandLine.ExecutionException(new CommandLine(new Main()),
                    "Could not write XLSX: " + e.getMessage(), e);
        }
        System.out.println("Wrote " + outFile.getAbsolutePath());
    }

    private enum ExportFormat {
        CSV,
        JSONL,
        XLSX
    }

    enum Mode {
        STREAM,
        LATTICE,
        OCRSTREAM,
        HYBRID,
        OCR
    }
}
