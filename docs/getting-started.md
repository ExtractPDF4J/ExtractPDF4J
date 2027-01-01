# Getting Started

This guide helps you understand what ExtractPDF4J is for, when to use each parser, and how to get your first successful extraction.

## What ExtractPDF4J solves

Many PDF extraction tools work for ideal documents, but real-world files are messy:

- scanned pages with no text layer
- inconsistent column alignment
- wrapped descriptions
- mixed structured and unstructured sections
- partial tables across multiple pages

ExtractPDF4J targets these scenarios using multiple parsing strategies. The 2.4.0 candidate adds [unified document OCR](advanced-usage/unified-ocr.md) for recognised text, layout and semantic candidates. Build the [candidate from source](release-status.md) to try strict business intelligence; the [live demo](live-demo.md) has a separate deployed version. Published Maven installations use 2.3.2 until the new artifact is available.

## Supported document types

ExtractPDF4J is useful for:

- invoices
- bank statements
- utility bills
- transaction reports
- financial statements
- tabular operational reports
- mixed scanned + text PDFs
- GP receipts, insurance claim forms, lab reports, prescriptions and photographed certificates (2.4.0 candidate; see [document-specific validation](advanced-usage/document-intelligence.md))

## Parser overview

### StreamParser
Use this when the PDF has a clean text layer and the table structure can be inferred from text positions.

Best for:
- digital statements
- generated reports
- text-based exports

### LatticeParser
Use this when the PDF contains visible table borders, ruled cells, or grid-like structure.

Best for:
- boxed invoices
- ruled statements
- scanned forms with table lines

### OcrStreamParser (legacy table compatibility)
Use this for table extraction when the document is scanned and lacks a usable text layer, but OCR can recover readable text.

Best for:
- scanned statements
- photographed PDFs
- image-heavy pages

### HybridParser
Use this when:
- the document type is mixed,
- you are unsure which strategy fits,
- or you want a strong default for production.

Best for:
- unknown PDFs
- mixed text/scanned batches
- automation pipelines

### IntelligentOcrParser (2.4.0 candidate)
Use this for full document OCR of PDFs and PNG/JPEG images, including recognised
text, layout, detected tables and review-only semantic suggestions. Optional
provisioned neural providers expand the content types; handwriting and layout
accuracy are not independently established.

## Recommended first run

For table extraction, start with `HybridParser` on the published version or
candidate:

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;

import java.util.List;

public class FirstRun {
    public static void main(String[] args) throws Exception {
        List<Table> tables = new HybridParser("sample.pdf")
                .pages("all")
                .dpi(300f)
                .parse();

        System.out.println("Tables found: " + tables.size());
    }
}
```

For document intelligence, use the 2.4.0 source candidate instead:

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;

var document = new IntelligentOcrParser("receipt.png")
        .dpi(300f).language("eng").parseDocument();
System.out.println(OcrDocumentJson.export(document));
```

The snippet belongs inside a Java method. A text-only result can be valid with
no detected tables. Treat no-text and review warnings as diagnostic evidence,
not proof that a document is blank or correct.

## Sample PDFs

The project includes sample PDFs in `/examples` to help you test extraction behavior safely.

To batch-process every PDF in a folder to CSV, use the runnable example at
[`examples/batch-folder-processing`](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/examples/batch-folder-processing/README.md).

**Examples include:**

- **utility-bill** style extraction
- **multi-page statement-style** extraction

## These are intended to help you understand:

- page structure
- table repetition
- realistic output formatting

## What success looks like

A successful extraction typically means:
- the expected number of tables is found
- rows and columns are aligned correctly
- CSV output is usable downstream
- headers are readable enough for normalization
- scanned pages return stable OCR-backed content

## Next steps

- Go to [Installation](installation.md) to set up dependencies
- Then use [Quickstart](quickstart.md) for real code examples
- If you prefer terminal-based use, go to [CLI](cli.md)


- See [benchmark evidence](benchmarks.md) for measured limitations and remaining validation.
