package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.ExtractionDiagnostics;
import com.extractpdf4j.helpers.ExtractionResult;
import com.extractpdf4j.helpers.ParserSelection;
import com.extractpdf4j.helpers.Table;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * HybridParser
 *
 * <p>A high-level parser that tries multiple underlying strategies and returns
 * the best table set for the requested page(s). Specifically, it runs:
 * <ul>
 *   <li>{@link StreamParser} — text-position based parsing (good for digitally created PDFs)</li>
 *   <li>{@link LatticeParser} — grid/line detection using OpenCV (good for ruled or scanned PDFs)</li>
 *   <li>{@link OcrStreamParser} — OCR-backed stream parsing (good for image PDFs without text layer)</li>
 * </ul>
 * and chooses the result using a simple heuristic scoring function (see {@link #score(Table)}).</p>
 *
 * <h3>Usage</h3>
 * <pre>{@code
 * List<Table> tables = new HybridParser("path/to/file.pdf")
 *     .dpi(300f)       // optional, helps scans
 *     .debug(true)     // optional, write lattice/ocr debug artifacts
 *     .pages("all")    // "1", "2-5", "1,3-4", or "all"
 *     .parse();
 * }</pre>
 *
 * <h3>Page selection contract</h3>
 * <p>Inherits the {@link BaseParser} convention: if {@link #parsePage(int)} is invoked with
 * {@code -1}, the implementation must parse <strong>all</strong> pages. For any non-negative
 * value, only that page is parsed. This class narrows its internal subparsers accordingly.</p>
 *
 * <h3>Thread-safety</h3>
 * <p>Instances are not inherently thread-safe. Create one instance per input file or perform
 * external synchronization if sharing across threads.</p>
 *
 * @author Mehuli Mukherjee
 * @since 2025
 */
public class HybridParser extends BaseParser {
    /** Underlying text-position parser (digitally created PDFs). */
    private final StreamParser stream;
    /** Underlying grid/line parser (ruled or scanned PDFs). */
    private final LatticeParser lattice;
    /** Underlying OCR-enabled parser (image PDFs without text layer). */
    private final OcrStreamParser ocrstream;
    /** Minimum allowed score for a table (default: 0.0) */
    private double minScore = 0.0;
    private boolean qualityRouting;
    private boolean requiresStructuredValidation;
    private com.extractpdf4j.ocr.OcrEngine.Content content=com.extractpdf4j.ocr.OcrEngine.Content.PRINTED;
    private final List<com.extractpdf4j.ocr.OcrRoutingDecision> routingDecisions=new ArrayList<>();
    private Duration routedOcrTime=Duration.ZERO;
    private final java.util.Map<Integer, com.extractpdf4j.ocr.OcrEvidence> ocrEvidence = new java.util.LinkedHashMap<>();

    /**
     * Creates a {@code HybridParser} for the given PDF file path.
     *
     * @param filepath path to the PDF file
     */
    public HybridParser(String filepath){
        super(filepath);
        this.stream    = new StreamParser(filepath);
        this.lattice   = new LatticeParser(filepath);
        this.ocrstream = new OcrStreamParser(filepath);
    }

    /**
     * Creates a {@code HybridParser} for in-memory processing.
     * The PDF document must be passed to the new parse() method.
     */
    public HybridParser() {
        super(); // Calls the empty constructor of BaseParser
        
        // These lines will cause errors until we add empty constructors
        // to the other parser classes.
        this.stream = new StreamParser();
        this.lattice = new LatticeParser();
        this.ocrstream = new OcrStreamParser();
    }

    // ---------------------------------------------------------------------
    // Configuration passthrough (chainable)
    // ---------------------------------------------------------------------

    /** Configure the OCR strategy without coupling Hybrid to a recognition vendor. */
    public HybridParser ocrEngine(com.extractpdf4j.ocr.OcrEngine engine) { ocrstream.ocrEngine(engine); return this; }
    public HybridParser ocrOptions(com.extractpdf4j.ocr.OcrOptions options) { ocrstream.ocrOptions(options);content=options.content();qualityRouting=options.tableRegions();return this; }
    public HybridParser tableValidators(List<com.extractpdf4j.ocr.OcrTableValidator> values) {ocrstream.tableValidators(values);requiresStructuredValidation=!values.isEmpty();qualityRouting=true;return this;}
    public HybridParser imagePreparation(com.extractpdf4j.ocr.OcrImageOptions options) {ocrstream.imagePreparation(options);return this;}
    public HybridParser layoutEngine(com.extractpdf4j.ocr.OcrLayoutEngine engine) {ocrstream.layoutEngine(engine);qualityRouting=true;return this;}
    public HybridParser retryEngines(java.util.List<com.extractpdf4j.ocr.OcrEngine> engines) { ocrstream.retryEngines(engines); return this; }
    public java.util.List<com.extractpdf4j.ocr.OcrEvidence> ocrEvidence() { return java.util.List.copyOf(ocrEvidence.values()); }

    public HybridParser qualityRouting(boolean enabled){qualityRouting=enabled;return this;}
    public List<com.extractpdf4j.ocr.OcrRoutingDecision> routingDecisions(){return List.copyOf(routingDecisions);}

    private void collectOcrEvidence() {
        for (var page : ocrstream.ocrEvidence()) ocrEvidence.put(page.page(), page);
    }

    @Override
    public List<Table> parse() throws IOException {
        ocrEvidence.clear();routingDecisions.clear();
        if(qualityRouting){try(PDDocument doc=PDDocument.load(new File(filepath))){return finalizeResults(parseQuality(doc),filepath);}}
        return super.parse();
    }

    /**
     * Sets DPI for image-based parsing (used by lattice + OCR strategies).
     * @param dpi dots per inch used for rasterization (e.g., 300f for scans)
     * @return this parser
     */
    public HybridParser dpi(float dpi){
        lattice.dpi(dpi);
        ocrstream.dpi(dpi);
        return this;
    }

    /**
     * Enables or disables debug outputs for lattice/OCR strategies.
     * @param on {@code true} to enable, {@code false} to disable
     * @return this parser
     */
    public HybridParser debug(boolean on){
        lattice.debug(on);
        ocrstream.debug(on);
        return this;
    }

    /**
     * Whether to preserve empty cells when reconstructing grids (lattice only).
     * @param on {@code true} to keep empty cells
     * @return this parser
     */
    public HybridParser keepCells(boolean on){
        lattice.keepCells(on);
        return this;
    }

    /**
     * Directory where debug artifacts should be written (lattice + OCR).
     * @param dir destination directory
     * @return this parser
     */
    public HybridParser debugDir(File dir){
        lattice.debugDir(dir);
        ocrstream.debugDir(dir);
        return this;
    }

    /**
     * Sets the minimum allowed average score across a list of tables. If the
     * list's average score is below this threshold, it will be rejected.
     * @param score minimal score in [0, 1]
     * @return this parser
     */
    public HybridParser minScore(double score){
        this.minScore = score;
        return this;
    }

    @Override
    public HybridParser diagnostics(boolean enabled) {
        super.diagnostics(enabled);
        return this;
    }

    /**
     * Sets the page selection for this parser and propagates the same selection
     * to all underlying strategies.
     *
     * @param pages page selection string (e.g., {@code "all"}, {@code "1"}, {@code "2-5"}, {@code "1,3-4"})
     * @return this parser
     */
    @Override
    public BaseParser pages(String pages){
        super.pages(pages);
        stream.pages(pages);
        lattice.pages(pages);
        ocrstream.pages(pages);
        return this;
    }

    /**
     * Enables or disables text normalization for stream-style extraction across
     * all underlying strategies.
     *
     * @param strip {@code true} to normalize/strip text, {@code false} to keep raw text
     * @return this parser (for chaining)
     */
    @Override
    public HybridParser stripText(boolean strip) {
        super.stripText(strip);
        stream.stripText(strip);
        lattice.stripText(strip);
        ocrstream.stripText(strip);
        return this;
    }

    @Override
    public ExtractionResult parseResult() throws IOException {
        if (!diagnosticsEnabled) {
            return new ExtractionResult(parse(), null);
        }

        if(qualityRouting) {
            long start=System.nanoTime();var tables=parse();var total=Duration.ofNanos(System.nanoTime()-start);
            var warnings=routingDecisions.stream().flatMap(d->d.warnings().stream()).distinct().toList();
            return new ExtractionResult(tables,new ExtractionDiagnostics(ParserSelection.HYBRID,"Per-page native-text/structured-OCR routing",total,routedOcrTime,total.minus(routedOcrTime),routingDecisions.size(),tables.size(),warnings,List.of()));
        }
        long totalStart = System.nanoTime();
        TimedTables streamTimed = parseTimed(stream);
        TimedTables latticeTimed = parseTimed(lattice);
        TimedTables ocrTimed = parseTimed(ocrstream);
        ocrEvidence.clear(); collectOcrEvidence();

        double streamScore = scoreAll(streamTimed.tables);
        double latticeScore = scoreAll(latticeTimed.tables);
        double ocrScore = scoreAll(ocrTimed.tables);
        double bestScore = Math.max(streamScore, Math.max(latticeScore, ocrScore));

        List<Table> selectedTables;
        ParserSelection selectedParser;
        String reason;
        List<String> fallbackActions = new ArrayList<>();

        if (streamTimed.tables.isEmpty() && latticeTimed.tables.isEmpty() && ocrTimed.tables.isEmpty()) {
            selectedTables = Collections.emptyList();
            selectedParser = ParserSelection.HYBRID;
            reason = "No parser detected tables";
        } else if (latticeScore >= streamScore && latticeScore >= ocrScore) {
            selectedTables = latticeTimed.tables;
            selectedParser = ParserSelection.LATTICE;
            reason = "Lattice strategy produced the highest table score";
        } else if (ocrScore >= streamScore && ocrScore >= latticeScore) {
            selectedTables = ocrTimed.tables;
            selectedParser = ParserSelection.OCR_STREAM;
            reason = streamTimed.tables.isEmpty() ? "No usable text layer detected" : "OCR strategy produced the highest table score";
            fallbackActions.add("Used OCR stream fallback");
        } else {
            selectedTables = streamTimed.tables;
            selectedParser = ParserSelection.STREAM;
            reason = "Text stream strategy produced the highest table score";
        }

        if (bestScore < minScore) {
            selectedTables = Collections.emptyList();
            reason = "Best average score was lower than the configured minimum";
        }

        List<String> warnings = collectWarnings(selectedTables);
        if (selectedParser == ParserSelection.OCR_STREAM) {
            warnings.add("OCR fallback was required for the selected result");
        }

        Duration total = Duration.ofNanos(System.nanoTime() - totalStart);
        Duration parsing = streamTimed.duration.plus(latticeTimed.duration);
        ExtractionDiagnostics diagnostics = new ExtractionDiagnostics(selectedParser, reason, total, ocrTimed.duration, parsing,
                pagesProcessedCount(), selectedTables.size(), warnings, fallbackActions);
        return new ExtractionResult(finalizeResults(selectedTables, this.filepath), diagnostics);
    }

    private static TimedTables parseTimed(BaseParser parser) throws IOException {
        long start = System.nanoTime();
        List<Table> tables = parser.parse();
        return new TimedTables(tables == null ? Collections.emptyList() : tables, Duration.ofNanos(System.nanoTime() - start));
    }

    private static class TimedTables {
        final List<Table> tables;
        final Duration duration;

        TimedTables(List<Table> tables, Duration duration) {
            this.tables = tables;
            this.duration = duration;
        }
    }

    // ---------------------------------------------------------------------
    // Parsing
    // ---------------------------------------------------------------------

    /**
     * Runs stream, lattice, and OCR-backed stream for the requested page(s) and
     * returns the best-scoring set of tables.
     *
     * <p>If {@code page == -1}, each strategy is run across <em>all pages</em>.
     * Otherwise, each strategy is temporarily narrowed to the single requested
     * page (restoring the original page spec afterward).</p>
     *
     * @param page page index to parse, or {@code -1} to parse all pages
     * @return the winning list of {@link Table} objects (possibly empty)
     * @throws IOException if an underlying parser fails
     */
    @Override
    protected List<Table> parsePage(int page) throws IOException {
        // Handle "all pages" case: run each strategy across the entire document.
        if (page == -1) {
            List<Table> a = stream.parse();
            List<Table> b = lattice.parse();
            List<Table> c = ocrstream.parse();
            collectOcrEvidence();

            if (a.isEmpty() && b.isEmpty() && c.isEmpty()) {
                return Collections.emptyList();
            }
            double sa = scoreAll(a), sb = scoreAll(b), sc = scoreAll(c);
            double avgScore = Math.max(sa, Math.max(sb, sc));
            if (avgScore < minScore){
                System.err.printf("Average score of tables (%f) is lower than minimum allowed(%f)", avgScore, minScore);
                return Collections.emptyList();
            }
            return (sb >= sa && sb >= sc) ? b : (sc >= sa && sc >= sb) ? c : a;
        }

        // Narrow subparsers to a single page, run them, then restore the original spec.
        String prev = this.pages;
        try {
            String one = String.valueOf(page);
            stream.pages(one);
            lattice.pages(one);
            ocrstream.pages(one);

            List<Table> a = stream.parse();
            List<Table> b = lattice.parse();
            List<Table> c = ocrstream.parse();
            collectOcrEvidence();

            if (a.isEmpty() && b.isEmpty() && c.isEmpty()) {
                return Collections.emptyList();
            }
            double sa = scoreAll(a), sb = scoreAll(b), sc = scoreAll(c);
            double avgScore = Math.max(sa, Math.max(sb, sc));
            if (avgScore < minScore){
                System.err.printf("Average score of tables (%f) is lower than minimum allowed(%f)", avgScore, minScore);
            }
            return (sb >= sa && sb >= sc) ? b : (sc >= sa && sc >= sb) ? c : a;
        } finally {
            // Always restore original page specification on subparsers.
            stream.pages(prev);
            lattice.pages(prev);
            ocrstream.pages(prev);
        }
    }
    
    @Override
    public List<Table> parse(PDDocument document) throws IOException {
        if(qualityRouting)return parseQuality(document);
        ocrEvidence.clear();
        // Run each strategy using the provided PDDocument
        List<Table> streamResults = stream.parse(document);
        List<Table> latticeResults = lattice.parse(document);
        List<Table> ocrResults = ocrstream.parse(document);
        collectOcrEvidence();

        if (streamResults.isEmpty() && latticeResults.isEmpty() && ocrResults.isEmpty()) {
            return Collections.emptyList();
        }
        
        double streamScore = scoreAll(streamResults);
        double latticeScore = scoreAll(latticeResults);
        double ocrScore = scoreAll(ocrResults);

        double bestScore = Math.max(streamScore, Math.max(latticeScore, ocrScore));

        if (bestScore < minScore) {
            System.err.printf("Best average score (%f) is lower than minimum allowed (%f)%n", bestScore, minScore);
    
            return Collections.emptyList();
        }

        if (latticeScore >= streamScore && latticeScore >= ocrScore) {
            return latticeResults;
        } else if (ocrScore >= streamScore && ocrScore >= latticeScore) {
            return ocrResults;
        } else {
            return streamResults;
        }
    }

    private List<Table> parseQuality(PDDocument document) throws IOException {
        ocrEvidence.clear();routingDecisions.clear();routedOcrTime=Duration.ZERO;
        var selected=com.extractpdf4j.helpers.PageRange.parse(pages);
        List<Integer> pageNumbers=selected.size()==1&&selected.get(0)==-1
                ? java.util.stream.IntStream.rangeClosed(1,document.getNumberOfPages()).boxed().toList():selected;
        String previous=pages;List<Table> result=new ArrayList<>();
        try {
            for(int page:pageNumbers) {
                if(page<1||page>document.getNumberOfPages())continue;
                String one=String.valueOf(page);stream.pages(one);lattice.pages(one);ocrstream.pages(one);
                List<Table> nativeTables=stream.parse(document);List<String> warnings=new ArrayList<>();
                List<com.extractpdf4j.ocr.OcrRoutingDecision.Candidate> alternatives=new ArrayList<>();
                org.apache.pdfbox.text.PDFTextStripper stripper=new org.apache.pdfbox.text.PDFTextStripper();stripper.setStartPage(page);stripper.setEndPage(page);
                String nativeText=stripper.getText(document);
                long usable=nativeText.codePoints().filter(c->!Character.isISOControl(c)&&!Character.isWhitespace(c)&&c!=0xfffd).count();
                boolean cleanNative=usable>=20 && nativeText.indexOf('\ufffd')<0 && !nativeTables.isEmpty();
                List<Table> chosen;ParserSelection parser;String reason;
                if(content==com.extractpdf4j.ocr.OcrEngine.Content.PRINTED&&cleanNative&&!requiresStructuredValidation) {
                    chosen=nativeTables;parser=ParserSelection.STREAM;reason="Usable native text; skipped image recognition";
                } else {
                    long ocrStart=System.nanoTime();List<Table> recognized=ocrstream.parse(document);
                    routedOcrTime=routedOcrTime.plusNanos(System.nanoTime()-ocrStart);collectOcrEvidence();
                    if(!recognized.isEmpty() && (!ocrstream.ocrEvidence().stream().allMatch(e->e.layout().tables().isEmpty())
                            ||content!=com.extractpdf4j.ocr.OcrEngine.Content.PRINTED)) {
                        chosen=recognized;parser=ParserSelection.OCR_STREAM;reason="Selected structured OCR or explicitly requested handwriting/mixed recognition";
                        for(var evidence:ocrstream.ocrEvidence())if(evidence.requiresReview())warnings.add("OCR fields or layout on this page require review");
                        if(cleanNative && !signature(nativeTables).equals(signature(recognized))) {
                            warnings.add("Native-text and OCR table results disagree; OCR retained for the explicitly requested structured/mixed analysis");
                            alternatives.add(new com.extractpdf4j.ocr.OcrRoutingDecision.Candidate(ParserSelection.STREAM,rawCsv(nativeTables)));
                            alternatives.add(new com.extractpdf4j.ocr.OcrRoutingDecision.Candidate(ParserSelection.OCR_STREAM,rawCsv(recognized)));
                        }
                    } else {
                        List<Table> ruled=lattice.parse(document);double a=scoreAll(nativeTables),b=scoreAll(ruled),c=scoreAll(recognized);
                        chosen=b>=a&&b>=c?ruled:c>=a?recognized:nativeTables;parser=b>=a&&b>=c?ParserSelection.LATTICE:c>=a?ParserSelection.OCR_STREAM:ParserSelection.STREAM;
                        reason="No structured OCR table; legacy density fallback";warnings.add("Fallback table selection is a heuristic and requires review");
                    }
                }
                if(scoreAll(chosen)<minScore){chosen=List.of();warnings.add("Selected table score below configured minimum");}
                result.addAll(chosen);routingDecisions.add(new com.extractpdf4j.ocr.OcrRoutingDecision(page,parser,reason,warnings,alternatives));
            }
        } finally {stream.pages(previous);lattice.pages(previous);ocrstream.pages(previous);}
        return result;
    }
    private static String rawCsv(List<Table> tables){return tables.stream().map(t->t.toCSV(',')).collect(java.util.stream.Collectors.joining("\n\n"));}
    private static String signature(List<Table> tables){return tables.stream().map(t->t.toCSV(',').replaceAll("\\s+"," ").trim()).collect(java.util.stream.Collectors.joining("\n"));}

    // ---------------------------------------------------------------------
    // Scoring (heuristic)
    // ---------------------------------------------------------------------

    /**
     * Computes the average score of a list of tables.
     * @param ts tables to score
     * @return average score in [0, 1], or 0 if list is null/empty
     */
    private static double scoreAll(List<Table> ts){
        if (ts == null || ts.isEmpty()) return 0.0;
        double sum = 0;
        for (Table t : ts) {
            sum += score(t);
        }
        return sum / ts.size();
    }

    /**
     * Scores a single table using simple quality indicators:
     * <ul>
     *   <li><b>Fill ratio</b> — fraction of non-empty cells (encourages informative tables)</li>
     *   <li><b>Row structure</b> — fraction of rows with more than one non-empty cell
     *       (penalizes sparse line noise)</li>
     *   <li><b>Richness</b> — a mild preference for wider tables</li>
     * </ul>
     * The final score is a weighted sum: {@code 0.6*fill + 0.3*structure + 0.1*richness}.
     *
     * @param t table to score
     * @return score in [0, 1]
     */
    private static double score(Table t){
        int rows = t.nrows(), cols = t.ncols();
        if (rows == 0 || cols == 0) return 0.0;

        int total = rows * cols;
        int nonEmpty = 0;
        int multiColRows = 0;

        for (int r = 0; r < rows; r++){
            int rowNE = 0;
            for (int c = 0; c < cols; c++){
                String v = t.cell(r, c);
                if (v != null && !v.isBlank()){
                    nonEmpty++;
                    rowNE++;
                }
            }
            if (rowNE > 1) multiColRows++;
        }

        double fill = (double) nonEmpty / total;
        double structure = (double) multiColRows / rows;
        double richness = Math.min(1.0, Math.log(1 + cols) / Math.log(4)); // grows slowly with #cols

        return 0.6 * fill + 0.3 * structure + 0.1 * richness;
    }
}