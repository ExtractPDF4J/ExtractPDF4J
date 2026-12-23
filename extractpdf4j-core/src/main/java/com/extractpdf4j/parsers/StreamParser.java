package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.PageRange;
import com.extractpdf4j.helpers.Table;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * StreamParser
 *
 * <p>Extracts tables from digitally generated PDFs by reading text positions via
 * PDFBox and grouping glyphs into rows and columns. This strategy works best
 * when a reliable text layer exists (non-scanned documents).</p>
 *
 * <h3>High-level steps</h3>
 * <ol>
 *   <li>Collect glyphs on the page using PDFBox ({@code PDFTextStripper}).</li>
 *   <li>Group glyphs into visual rows using Y proximity.</li>
 *   <li>Within each row, merge adjacent glyphs into word spans; sort by X.</li>
 *   <li>Infer column boundaries from persistent gaps across rows.</li>
 *   <li>Assign spans to columns to build a {@link Table} grid.</li>
 * </ol>
 */

public class StreamParser extends BaseParser {
    /** Logger for stream parser events. */
    private static final Logger LOGGER = LoggerFactory.getLogger(StreamParser.class);
    
    private static final List<String> STATEMENT_HEADER = List.of(
            "date", "value date", "description", "reference no.", "debit (inr)", "credit (inr)", "balance (inr)");
    private static final Pattern STATEMENT_DATE = Pattern.compile("\\d{2}[-/]\\d{2}[-/]\\d{4}");
    private static final Pattern STATEMENT_AMOUNT = Pattern.compile("[+-]?\\d[\\d,]*\\.\\d{2}");

    public StreamParser(String filepath){ super(filepath); }

    /**
     * Creates a {@code StreamParser} for in-memory processing.
     * The PDF document must be passed to the parse() method.
     */
    public StreamParser() {
        super();
    }

    /**
     * @deprecated This method loads the document from disk on every call.
     *             Prefer loading the PDDocument once and using {@link #parse(PDDocument)}.
     */
    @Override
    @Deprecated
    protected List<Table> parsePage(int page) throws IOException {
        try (PDDocument doc = PDDocument.load(new java.io.File(filepath))) {
            List<Table> out = new ArrayList<>();
            List<Integer> pages = PageRange.parse(this.pages);
            if (pages.size() == 1 && pages.get(0) == -1) {
                for (int p=1; p<=doc.getNumberOfPages(); p++) out.add(extractFromPage(doc, p));
            } else {
                if (!pages.contains(page)) return Collections.emptyList();
                out.add(extractFromPage(doc, page));
            }
            return out;
        }
    }
    
    @Override
    public List<Table> parse(PDDocument document) throws IOException {
        List<Table> tables = new ArrayList<>();

        List<Integer> selectedPages = PageRange.parse(this.pages);

        // Check for the "all pages" case
        if (selectedPages.size() == 1 && selectedPages.get(0) == -1) {
            // If "all", iterate from page 1 to the last page
            for (int i = 1; i <= document.getNumberOfPages(); i++) {
                Table table = extractFromPage(document, i);
                if (table != null && table.nrows() > 0) {
                    tables.add(table);
                }
            }
        } else {
            // Otherwise, iterate through the explicitly selected pages
            for (int pageNum : selectedPages) {
                // Ensure the page number is valid
                if (pageNum >= 1 && pageNum <= document.getNumberOfPages()) {
                    Table table = extractFromPage(document, pageNum);
                    if (table != null && table.nrows() > 0) {
                        tables.add(table);
                    }
                }
            }
        }
        return tables;
    }

    /**
     * Extracts a {@link Table} from a single page using text positions.
     *
     * <p>Collects glyphs, groups them into rows, merges into spans within rows,
     * infers column boundaries from gaps, and assigns spans to columns.</p>
     *
     * @param doc            open document
     * @param pageOneIndexed 1-based page index
     */
    private Table extractFromPage(PDDocument doc, int pageOneIndexed) throws IOException {
        class Collector extends PDFTextStripper {
            final List<Glyph> glyphs = new ArrayList<>();
            Collector() throws IOException { setSortByPosition(true); setStartPage(pageOneIndexed); setEndPage(pageOneIndexed); }
            @Override protected void processTextPosition(TextPosition text) {
                String s = text.getUnicode();
                if (s == null || s.isEmpty()) return;
                Glyph glyph = new Glyph(s, text.getXDirAdj(), text.getYDirAdj(), text.getWidthDirAdj());
                glyph.space = text.getWidthOfSpace();
                glyphs.add(glyph);
            }
        }
        Collector stripper = new Collector();
        stripper.getText(doc);

        // Group into lines by Y
        double yTol = 2.0;
        Map<Integer, List<Glyph>> lines = new TreeMap<>();
        for (Glyph g : stripper.glyphs) {
            int bucket = (int)Math.round(g.y / yTol);
            lines.computeIfAbsent(bucket, k->new ArrayList<>()).add(g);
        }
        // Sort and form spans
        List<Row> rows = new ArrayList<>();
        for (List<Glyph> gs : lines.values()) {
            gs.sort(Comparator.comparingDouble(a->a.x));
            rows.add(new Row(gs));
        }
        Table transactions = extractStatementTransactions(rows);
        if (transactions != null) {
            return transactions;
        }
        Table wrappedLedger = extractWrappedLedger(rows);
        if (wrappedLedger != null) return wrappedLedger;
        Table ledger = extractFiveColumnLedger(rows);
        if (ledger != null) return ledger;
        List<Double> bounds = inferColumnBounds(rows);
        LOGGER.debug("Inferred column bounds: {}", bounds);
        LOGGER.debug("Detected {} rows on page {}", rows.size(), pageOneIndexed);
        List<List<String>> grid = new ArrayList<>();
        for (Row r : rows) {
            List<String> row = assignColumns(r.spans(), bounds);
            if (stripText) for (int i=0;i<row.size();i++) row.set(i, row.get(i).trim());
            grid.add(row);
        }
        List<Double> rowBounds = new ArrayList<>();
        for (List<Glyph> gs : lines.values()) rowBounds.add(gs.stream().mapToDouble(g->g.y).average().orElse(0));
        LOGGER.debug("Final table size: {} rows x {} cols", grid.size(), bounds.size()-1);
        LOGGER.info("Table detected on page {} with {} rows and {} columns",
          pageOneIndexed, grid.size(), bounds.size()-1);
        return new Table(grid, bounds, rowBounds);
    }

    /**
     * Uses the printed column starts for a recognized transaction ledger. Page-level
     * gap inference can merge columns when summary text crosses their whitespace.
     */
    private static Table extractStatementTransactions(List<Row> rows) {
        List<Double> bounds = new ArrayList<>();
        List<List<String>> grid = new ArrayList<>();
        List<Double> rowBounds = new ArrayList<>();
        for (Row row : rows) {
            List<Span> spans = row.spans();
            if (spans.stream().map(span -> span.text.toLowerCase(Locale.ROOT)).toList().equals(STATEMENT_HEADER)) {
                if (bounds.isEmpty()) {
                    for (Span span : spans) {
                        // Allow a small tolerance for changes in left cell padding.
                        bounds.add(span.x - 1.0);
                    }
                    bounds.add(1e9);
                    grid.add(spans.stream().map(Span::text).toList());
                    rowBounds.add(row.glyphs.get(0).y);
                }
                continue;
            }
            if (bounds.isEmpty() || spans.isEmpty() || !STATEMENT_DATE.matcher(spans.get(0).text).matches()) {
                continue;
            }

            List<String> cells = assignColumns(spans, bounds);
            if (!STATEMENT_DATE.matcher(cells.get(1)).matches()
                    || cells.get(2).isBlank()
                    || cells.get(3).isBlank()
                    || !STATEMENT_AMOUNT.matcher(cells.get(6)).matches()
                    || !(isStatementAmountOrBlank(cells.get(4)) && isStatementAmountOrBlank(cells.get(5)))
                    || !(STATEMENT_AMOUNT.matcher(cells.get(4)).matches() || STATEMENT_AMOUNT.matcher(cells.get(5)).matches())) {
                return null;
            }
            grid.add(cells);
            rowBounds.add(row.glyphs.get(0).y);
        }
        return grid.size() > 1 ? new Table(grid, bounds, rowBounds) : null;
    }

    /**
     * Recognizes a date/description/debit/credit/balance ledger before page-wide
     * whitespace inference. Header and footer prose must not vote on its columns.
     * Unsupported or ambiguous layouts retain the existing page-wide fallback.
     */
    private static Table extractFiveColumnLedger(List<Row> rows) {
        Pattern date = Pattern.compile("(?:\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}|\\d{1,2}\\s+[A-Za-z]{3,9}(?:\\s+\\d{4})?)");
        for (int start = 0; start < rows.size(); start++) {
            List<Span> header = rows.get(start).spans();
            if (header.size() != 5) continue;
            List<String> labels = header.stream()
                    .map(span -> span.text.toLowerCase(Locale.ROOT).trim()).toList();
            if (!labels.get(0).equals("date")
                    || !Set.of("description", "transaction description", "details").contains(labels.get(1))
                    || !Set.of("withdrawals", "debit", "debits", "money out").contains(labels.get(2))
                    || !Set.of("deposits", "credit", "credits", "money in").contains(labels.get(3))
                    || !labels.get(4).equals("balance")) continue;

            List<Row> region = new ArrayList<>();
            region.add(rows.get(start));
            for (int i = start + 1; i < rows.size(); i++) {
                List<Span> spans = rows.get(i).spans();
                if (spans.isEmpty() || !date.matcher(spans.get(0).text).matches()) break;
                region.add(rows.get(i));
            }
            if (region.size() < 3) continue;
            // Do not return only a prefix when wrapped descriptions, repeated
            // headers or another ledger interrupt the dated rows.
            boolean laterDatedRow = rows.subList(start + region.size(), rows.size()).stream()
                    .map(Row::spans).anyMatch(spans -> !spans.isEmpty()
                            && date.matcher(spans.get(0).text).matches());
            if (laterDatedRow) return null;
            List<Double> bounds = inferColumnBounds(region);
            if (bounds.size() != 6) continue;
            List<List<String>> grid = new ArrayList<>();
            List<Double> rowBounds = new ArrayList<>();
            boolean valid = true;
            for (int i = 0; i < region.size(); i++) {
                Row row = region.get(i);
                List<String> cells = assignColumns(row.spans(), bounds);
                if (i > 0 && (!date.matcher(cells.get(0)).matches()
                        || cells.get(1).isBlank()
                        || !isStatementAmountOrBlank(cells.get(2))
                        || !isStatementAmountOrBlank(cells.get(3))
                        || !STATEMENT_AMOUNT.matcher(cells.get(4)).matches())) {
                    valid = false;
                    break;
                }
                grid.add(cells);
                rowBounds.add(row.glyphs.get(0).y);
            }
            if (valid) return new Table(grid, bounds, rowBounds);
        }
        return null;
    }

    /** Header-guided ledger extraction for transaction details with continuation lines. */
    private static Table extractWrappedLedger(List<Row> rows) {
        Pattern date = Pattern.compile("(?:\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}|\\d{1,2}\\s*[A-Za-z]{3,9}(?:\\s+\\d{4})?)");
        for (int start = 0; start < rows.size(); start++) {
            Row heading = rows.get(start);
            List<Span> header = heading.spans();
            List<String> labels = header.stream().map(span -> span.text
                    .toLowerCase(Locale.ROOT).replaceAll("\\s+", "")).toList();
            if (labels.size() != 5 || !labels.get(0).equals("date")
                    || !Set.of("transactiontypeanddetails", "transactiondetails").contains(labels.get(1))
                    || !labels.get(2).equals("withdrawals") || !labels.get(3).equals("deposits")
                    || !labels.get(4).equals("balance")) continue;

            // Put separators in header whitespace, not at left-aligned header starts:
            // right-aligned balances can start to the left of their heading.
            List<Double> bounds = new ArrayList<>();
            bounds.add(0.0);
            for (int col = 0; col < 4; col++) {
                double left = header.get(col).x;
                double right = header.get(col + 1).x;
                double end = heading.glyphs.stream().filter(g -> g.x >= left && g.x < right)
                        .mapToDouble(g -> g.x + g.w).max().orElse(left);
                bounds.add((end + right) / 2.0);
            }
            bounds.add(1e9);
            List<List<String>> grid = new ArrayList<>();
            grid.add(header.stream().map(Span::text).toList());
            List<Double> rowBounds = new ArrayList<>();
            rowBounds.add(heading.glyphs.get(0).y);
            boolean stopped = false;
            for (int i = start + 1; i < rows.size(); i++) {
                Row row = rows.get(i);
                List<String> cells = assignColumns(row.spans(), bounds);
                String leading = cells.get(0).toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
                if (leading.startsWith("totalsatendofpage") || leading.startsWith("totalatendofpage")) {
                    stopped = true;
                    break;
                }
                boolean carried = leading.startsWith("balancebroughtforward")
                        || leading.startsWith("balancecarriedforward");
                if (carried) {
                    if (grid.size() != 1 || !cells.get(2).isBlank() || !cells.get(3).isBlank()
                            || !STATEMENT_AMOUNT.matcher(cells.get(4)).matches()) return null;
                    cells.set(1, cells.get(0) + (cells.get(1).isBlank() ? "" : " " + cells.get(1)));
                    cells.set(0, "");
                } else if (date.matcher(cells.get(0)).matches()) {
                    if (cells.get(1).isBlank() || !isStatementAmountOrBlank(cells.get(2))
                            || !isStatementAmountOrBlank(cells.get(3))
                            || !STATEMENT_AMOUNT.matcher(cells.get(4)).matches()) return null;
                } else if (cells.get(0).isBlank() && !cells.get(1).isBlank()
                        && cells.subList(2, 5).stream().allMatch(String::isBlank) && grid.size() > 1) {
                    List<String> previous = grid.get(grid.size() - 1);
                    previous.set(1, previous.get(1) + "\n" + cells.get(1));
                    continue;
                } else {
                    // Unknown content could be a split transaction; never return only a prefix.
                    return null;
                }
                grid.add(new ArrayList<>(cells));
                rowBounds.add(row.glyphs.get(0).y);
            }
            if (stopped && grid.size() > 2) return new Table(grid, bounds, rowBounds);
        }
        return null;
    }

    private static boolean isStatementAmountOrBlank(String value) {
        return value.isBlank() || value.equals("—") || value.equals("–") || value.equals("-")
                || STATEMENT_AMOUNT.matcher(value).matches();
    }

    private static List<String> assignColumns(List<Span> spans, List<Double> bounds) {
        List<String> cells = new ArrayList<>(Collections.nCopies(bounds.size() - 1, ""));
        for (Span span : spans) {
            int col = findCol(bounds, span.x);
            String previous = cells.get(col);
            cells.set(col, previous.isEmpty() ? span.text : previous + " " + span.text);
        }
        return cells;
    }

    /** Returns the column index i where x ∈ [bounds[i], bounds[i+1}), or clamps to last. */
    private static int findCol(List<Double> bounds, double x) {
        for (int i=0;i+1<bounds.size();i++) if (x>=bounds.get(i) && x<bounds.get(i+1)) return i;
        return bounds.size()-2;
    }

    /**
     * Infers column boundary X positions by examining intra-row gaps between spans
     * and keeping separators that persist across multiple rows.
     */
    private static List<Double> inferColumnBounds(List<Row> rows) {
        // Vote for the whole whitespace interval, rather than its midpoint: descriptions
        // have different lengths even when the next column starts at the same X.
        Map<Integer, Integer> support = new TreeMap<>();
        Set<Integer> occupied = new HashSet<>();
        int tabularRows = 0;
        for (Row row : rows) {
            Set<Integer> rowGaps = new HashSet<>();
            int gapCount = 0;
            for (int i = 0; i + 1 < row.glyphs.size(); i++) {
                Glyph left = row.glyphs.get(i), right = row.glyphs.get(i + 1);
                double start = left.x + left.w;
                if (right.x - start <= 12.0) continue;
                gapCount++;
                for (int x = (int) Math.ceil(start + 2); x <= Math.floor(right.x - 2); x++) {
                    rowGaps.add(x);
                }
            }
            if (!rowGaps.isEmpty()) tabularRows++;
            // Empty debit/credit cells can join otherwise distinct whitespace intervals.
            // Text in other table rows must break those intervals into separate columns.
            // Exclude two-field metadata rows from this veto.
            if (gapCount >= 2) {
                for (Glyph glyph : row.glyphs) {
                    for (int x = (int) Math.floor(glyph.x); x <= Math.ceil(glyph.x + glyph.w); x++) {
                        occupied.add(x);
                    }
                }
            }
            for (int x : rowGaps) support.merge(x, 1, Integer::sum);
        }
        int minimumSupport = Math.max(2, (int) Math.ceil(tabularRows * 0.5));
        List<Double> bounds = new ArrayList<>();
        bounds.add(0.0);
        Integer start = null, previous = null;
        for (var entry : support.entrySet()) {
            int x = entry.getKey();
            if (entry.getValue() < minimumSupport || occupied.contains(x)) continue;
            if (previous != null && x > previous + 1) {
                bounds.add((start + previous) / 2.0);
                start = null;
            }
            if (start == null) start = x;
            previous = x;
        }
        if (start != null) bounds.add((start + previous) / 2.0);
        bounds.add(1e9);
        return bounds;
    }

    private static class Glyph { final String s; final double x,y,w; double space; Glyph(String s,double x,double y,double w){this.s=s;this.x=x;this.y=y;this.w=w;} }
    private static class Row {
        final List<Glyph> glyphs;
        Row(List<Glyph> glyphs){ this.glyphs=glyphs; }
        List<Span> spans(){
            List<Span> out = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            double curX = glyphs.isEmpty()?0:glyphs.get(0).x;
            double lastRight = -1e9;
            for (Glyph g : glyphs) {
                double gap = g.x - lastRight;
                if (lastRight > -1e9 && gap > 6.0) {
                    out.add(new Span(curX, sb.toString().trim()));
                    sb.setLength(0);
                    curX = g.x;
                } else if (g.space > 0 && gap > Math.max(0.5, g.space / 2.0)
                        && sb.length() > 0 && !Character.isWhitespace(sb.charAt(sb.length() - 1))
                        && !Character.isWhitespace(g.s.charAt(0))) {
                    // Some PDFs position words separately without encoding a space glyph.
                    sb.append(' ');
                }
                sb.append(g.s);
                lastRight = g.x + g.w;
            }
            if (sb.length()>0) out.add(new Span(curX, sb.toString().trim()));
            return out;
        }
    }
    private static record Span(double x, String text){}
}