# Parsers

ExtractPDF4J provides multiple parser implementations because different PDF layouts require different extraction strategies.

Each parser targets a different document structure; their common `parse()` contract returns:

```java
List<Table>
```

## Available parsers

### StreamParser

Use `StreamParser` for text-based PDFs where the text layer is present and usable.

Best for:

- digital statements
- generated reports
- exported text-based PDFs

Example:

```java
import com.extractpdf4j.parsers.StreamParser;

new StreamParser("statement.pdf")
    .pages("1-3")
    .parse();
```

### LatticeParser

Use `LatticeParser` for ruled or grid-based tables with visible borders.

Best for:

- boxed invoices
- structured forms
- scanned tables with clear lines

Example:

```java
import com.extractpdf4j.parsers.LatticeParser;

new LatticeParser("scan.pdf")
    .pages("1")
    .dpi(300f)
    .keepCells(true)
    .parse();
```

### OcrStreamParser (legacy table compatibility)

Use `OcrStreamParser` when the PDF is scanned or image-heavy and text must be recovered via OCR.

Best for:

- scanned statements
- image-only PDFs
- OCR recovery use cases

Example:

```java
import com.extractpdf4j.parsers.OcrStreamParser;

new OcrStreamParser("scan.pdf")
    .pages("1-2")
    .dpi(400f)
    .parse();
```

### HybridParser

Use `HybridParser` when:

- the document type is uncertain
- the batch is mixed
- you want a strong production default

Best for:

- unknown input
- mixed text/scanned pipelines
- general-purpose extraction

Example:

```java
import com.extractpdf4j.parsers.HybridParser;

new HybridParser("mixed.pdf")
    .pages("all")
    .dpi(300f)
    .parse();
```

### IntelligentOcrParser (2.4.0 candidate)

Use this for unified OCR, including full recognised text, document classification,
source-backed field candidates, layout and detected tables, from PDF, PNG or JPEG.

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocument;
import com.extractpdf4j.ocr.OcrDocumentJson;

OcrDocument document = new IntelligentOcrParser("scan.png")
    .dpi(300f)
    .language("eng")
    .parseDocument();
String json = OcrDocumentJson.export(document);
```

The `parse()` method returns only detected tables, which may be empty on
non-tabular documents; use `parseDocument()` for the full result. Review flags
and raw evidence should be preserved. Only the 2.4.0 candidate exposes this API;
see [release status](../release-status.md) and [Unified OCR](../advanced-usage/unified-ocr.md).

## Comparison table

| Parser | Best for | Needs OCR? | Best default? |
|---|---|---:|---:|
| StreamParser | Text-based PDFs | No | No |
| LatticeParser | Ruled/grid tables | Sometimes | No |
| OcrStreamParser | Scanned image-heavy PDFs | Yes | No |
| HybridParser | Mixed/unknown input, tables | As needed | Yes, for tables |
| IntelligentOcrParser | Full document OCR (2.4.0 candidate) | As needed | Yes, for document OCR |

## How to choose

### Choose StreamParser when
- text is selectable
- alignment is stable
- OCR is unnecessary

### Choose LatticeParser when
- borders define the table
- line structure is visually strong
- cell grids are clear

### Choose OcrStreamParser when
- there is no reliable text layer
- OCR must recover content
- border structure is weak or secondary

### Choose IntelligentOcrParser when
- you need recognised text and reviewable semantic/layout information
- you have scanned forms, receipts, photos or images
- you want actual detected tables alongside document JSON

### Choose HybridParser when
- you are unsure
- multiple templates are involved
- you want a safer default route

## Parser tuning examples

### Stream-focused run

```java
new StreamParser("report.pdf")
    .pages("2-4")
    .parse();
```

### Lattice-focused run

```java
new LatticeParser("invoice.pdf")
    .pages("1")
    .dpi(300f)
    .debug(true)
    .keepCells(true)
    .parse();
```

### OCR-focused run

```java
new OcrStreamParser("archive_scan.pdf")
    .pages("all")
    .dpi(400f)
    .parse();
```

### Hybrid default run

```java
new HybridParser("unknown.pdf")
    .pages("all")
    .dpi(300f)
    .parse();
```

## Practical recommendation

For new implementations:

1. start with `HybridParser` for tables or `IntelligentOcrParser` for full document OCR
2. inspect output on real samples
3. switch to a specialized parser only when a document family is stable and predictable

## Related pages

- [API Overview](overview.md)
- [Extractor](extractor.md)
- [Models](models.md)
- [How It Works](../how-it-works/overview.md)

## Statement layouts

The current source tree improves visual row ordering and column alignment
for text-based statements with variable-width descriptions. Lattice parsing
keeps separate ruled tables, such as a summary grid above a transaction grid,
as separate results. Hybrid confidence scores are bounded to 0–1.

## Extraction diagnostics

Call `parseResult()` with diagnostics enabled to retrieve tables and structured
metadata in one call.

```java
import com.extractpdf4j.helpers.ExtractionResult;
import com.extractpdf4j.parsers.HybridParser;

ExtractionResult result = new HybridParser("statement.pdf")
    .pages("all")
    .diagnostics(true)
    .parseResult();

System.out.println(result.diagnostics());
```

Use `result.tables()` to access the extracted tables. Hybrid diagnostics include
the selected parser, selection reason, page and table counts, timing, warnings,
and fallback actions. `result.diagnostics()` returns `null` when diagnostics are disabled.

For an optional local model integration in the current source tree, see
[Experimental ML fallback](../advanced-usage/ml-fallback.md).


For the additive strict evidence, semantic and financial projections, see the [business intelligence API](../advanced-usage/business-intelligence.md). Legacy parser methods remain unchanged.
