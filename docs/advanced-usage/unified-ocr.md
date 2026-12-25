# Unified OCR document extraction (experimental)

Use **OCR** for document understanding. STREAM, LATTICE and HYBRID remain table
extraction modes. OCRSTREAM remains accepted for existing table consumers and
continues to share the recognition pipeline; its historical table-only fallback
is deliberately not used in OCR mode.

## Java

```java
var parser = new IntelligentOcrParser("receipt.pdf")
        .pages("all")
        .dpi(300)
        .language("eng");

OcrDocument document = parser.parseDocument();
String json = OcrDocumentJson.export(document);
List<Table> tables = document.tables(); // only detected tables
```

Import the parser and OCR types from `com.extractpdf4j.parsers` and
`com.extractpdf4j.ocr`. `parseDocument(PDDocument)` also accepts a loaded PDF;
`parseDocument(BufferedImage, dpi)` accepts an image. PNG/JPEG paths are
supported directly. `parseResult().document()` exposes the full result
through BaseParser; `parse()` remains a table-only projection. Parser
instances are per-document, not thread-safe.

### CLI

```sh
extractpdf4j receipt.pdf --mode OCR --out document.json
extractpdf4j scan.png --mode OCR --ocr-language eng+hin --dpi 150
extractpdf4j document.pdf --mode OCR --format csv --out tables.csv
```

OCR returns document JSON by default (also with `--json`). Explicit
`--format csv|jsonl|xlsx` exports actual detected tables only. The legacy
`OCRSTREAM` mode still produces table output. Multilingual recognition depends
on installed provider models; e.g. install Hindi and English traineddata first.
For neural handwriting recognition, install the optional PaddleOCR adapter and
select `--ocr-engine paddleocr --ocr-content MIXED` (or HANDWRITTEN).
The built-in Tesseract provider declares printed text only. Provider selection
is currently explicit, not automatic.

### Service

The source service adds `POST /api/extract/document` with multipart `file`
(PDF) and optional `language`. The existing `POST /api/extract` CSV contract
is unchanged. The new endpoint has two concurrent document processing slots,
a 50-page limit, no-store response headers and generic error messages. This
is not yet a production deployment of the separately maintained web demo.

## Result structure

- Versioned JSON, full text, document type and per-page classification signals.
- Repeated fields are preserved as a list: canonical key, original label,
  observed value, source box, token indices, minimum OCR confidence, and review flag.
- Page evidence keeps original OCR observations and geometry, layout blocks,
  actual tables and cell spans. Coordinates are rendered-page points (top-left
  origin, 72 points per inch).
- Validation reports an explicit result, not a corrected or fabricated value.
  TD3 MRZ checksums, passport-number comparison and exact same-currency
  subtotal-plus-tax reconciliation are currently implemented. MRZ dates remain
  raw YYMMDD, without guessing the century. Checksums are not identity or
  authenticity verification. Medical content is transcribed, not diagnosed.
- Custom aliases can be supplied via `fieldAliases(Map<String,String>)`.
  Unfamiliar colon-labelled values are discovered without a per-layout template.
  Unlabelled prose is retained; it is not converted into invented fields.
- Geometric and lexical heuristics are experimental. Spatial associations and
  low confidence require review; scores are provider-specific, not calibrated
  probabilities. Forms that resemble borderless two-column tables are
  conservatively filtered. Other false-positive and false-negative layouts
  remain possible.

Default budgets: 300 DPI, 40 million pixels/page, 200 pages, 100,000 document
tokens and eight uncertain-region retries/page. Use selected pages, lower
DPI, or explicit budgets where necessary. For photos, explicit quarter rotation
and document corners, illumination normalization, and deskew are supported by
the shared pipeline. Automatic orientation, perspective discovery, general
security background removal and trained semantic understanding are not yet
delivered.

OCR output contains sensitive data. Use local processors and trusted model
adapters with appropriate access and retention controls. Do not commit genuine
passports, medical records or financial documents as test fixtures. See
[the full scope and gap register](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/feature/unified-intelligent-ocr/benchmarks/ocr/ABBYY_GAP_REGISTER.md)
in the source repository.
