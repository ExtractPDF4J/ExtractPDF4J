# FAQ

## What kind of PDFs does ExtractPDF4J support?

ExtractPDF4J is designed for:

- text-based PDFs with a usable text layer
- scanned PDFs
- image-heavy PDFs
- ruled tables
- mixed-layout documents

Common examples include:

- invoices
- bank statements
- reports
- forms
- operational documents with tables

## Which parser should I start with?

For table extraction, start with:

- `HybridParser`

It is the safest general-purpose default when:

- you are unsure what kind of PDF you have
- the input batch is mixed
- you want one practical entry point first

If the document family is well understood later, you can switch to a more specialized parser. For full document OCR, use `IntelligentOcrParser` in the [2.4.0 source candidate](release-status.md).

## When should I use StreamParser?

Use `StreamParser` when:

- the PDF is digitally generated
- text is selectable
- the table structure is implied by text alignment

It is usually best for exported reports and text-based statements.

## When should I use LatticeParser?

Use `LatticeParser` when:

- table borders are visible
- rows and columns are clearly ruled
- the layout is grid-based

It is especially useful for boxed invoices and structured scanned forms.

## When should I use OcrStreamParser (legacy table compatibility)?

Use `OcrStreamParser` when:

- the document is scanned
- text cannot be selected
- OCR must recover content from an image-based page

If the scan is readable but the text layer is missing, this is a strong option.

## Does a scanned or photographed page need an embedded text layer?

No. Unified OCR can attempt recognition from an image-only PDF, PNG or JPEG.
The [public demo](live-demo.md) returns explicit no-text/page warnings when no
readable text is recognised; no tables does not imply no text, and no
recognised text does not prove the source is blank. Rotated, skewed, faded,
multilingual or handwritten documents may need better images, provisioned
models and human review.

## Can it recognise handwriting or process medical and insurance records?

The 2.4.0 source candidate supports optional local PaddleOCR/TrOCR handwriting
providers and source-linked semantic patterns for selected medical, GP receipt,
insurance and financial layouts. Models must be provisioned separately, and
these workflows are not independently accuracy-validated. The small live demo
does not run neural workers. Use local processing for sensitive documents.
See [document use cases](advanced-usage/document-intelligence.md) and [OCR engines](advanced-usage/ocr-engines.md).

## Is ExtractPDF4J as accurate as ABBYY?

This has not been established. Development benchmarks include successes and
failed accuracy gates, and no licensed paired ABBYY output was available.
See [benchmark evidence and acceptance criteria](benchmarks.md).

## Which version can I install or try online?

Maven Central metadata currently lists 2.3.2. Build and install the 2.4.0
candidate locally to use the new business intelligence APIs. The hosted demo
has a separate deployment and must not be assumed to run the latest source.
See [release status and source builds](release-status.md).

## Why is OCR slow?

OCR-backed extraction is heavier because it may involve:

- rendering the page to an image
- running OCR over the image
- reconstructing text structure from OCR output

Speed is affected by:

- DPI
- page count
- scan quality
- OCR engine configuration

To reduce cost:

- narrow page ranges
- avoid unnecessary high DPI
- process only the relevant pages

## What DPI should I use?

Recommended starting point:

- `300f`

For more difficult scans:

- `400f`
- `450f`

Higher DPI may improve recognition, but it also increases CPU and memory usage.

## How do I fix native library errors?

If you are not using bundled platform artifacts, make sure native libraries are available on the system path.

Typical environment paths:

- `LD_LIBRARY_PATH` on Linux
- `DYLD_LIBRARY_PATH` on macOS
- `PATH` on Windows

For OCR, also ensure Tesseract language data is available.

## What is `TESSDATA_PREFIX`?

`TESSDATA_PREFIX` tells Tesseract where its language data files live.

If OCR cannot find language data, set:

```bash
export TESSDATA_PREFIX=/path/to/tessdata
```

Without this, OCR may fail or return poor-quality output.

## How do I debug incorrect extraction?

Use:

- debug mode
- page ranges
- higher DPI for scans
- specialized parser selection
- table areas or column hints where supported

Typical debug pattern:

```java
new LatticeParser("scanned.pdf")
    .pages("1")
    .dpi(300f)
    .debug(true)
    .debugDir(new File("out/debug"))
    .parse();
```

Then inspect the debug artifacts.

## What if no tables are found?

Possible causes include:

- wrong parser choice
- scanned input without OCR support
- weak table borders
- noisy or skewed page images
- incorrect page selection

Try:

1. switching to `HybridParser`
2. increasing DPI
3. narrowing page ranges
4. enabling debug mode
5. testing a specialized parser directly

## Can I use this from the command line?

Yes.

ExtractPDF4J includes CLI support for quick runs, scripting, and batch jobs.

Example:

```bash
java -jar extractpdf4j-cli-<version>.jar input.pdf \
  --mode HYBRID \
  --pages all \
  --out output.csv
```

See the [CLI](cli.md) page for more options.

## Can I convert output to CSV?

Yes.

A common pattern is:

```java
table.toCSV(',')
```

You can then:

- print it
- save it to disk
- pass it into downstream workflows

## What if there are multiple tables?

Parsers return:

```java
List<Table>
```

That means a single PDF may produce multiple extracted tables.

You should:

- iterate through all returned tables
- validate which table is relevant
- handle numbered output files when using CLI workflows

## Is this better than a single-parser approach?

For real-world PDFs, yes.

A single extraction strategy often breaks across mixed document types. ExtractPDF4J is designed around multiple strategies because production PDFs vary widely in:

- structure
- scan quality
- borders
- embedded text
- layout consistency

That is why the project supports:

- stream parsing
- lattice parsing
- OCR-backed parsing
- hybrid coordination

## Where do I find exact method signatures?

Use the Javadocs:

- [Javadocs](https://extractpdf4j.github.io/ExtractPDF4J/apidocs/index.html)
