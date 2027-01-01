# API Overview

ExtractPDF4J provides a Java-first API for table extraction and, in the [2.4.0 source candidate](../release-status.md), unified document OCR from PDFs and images.

The API is designed to give you:

- a consistent parser construction pattern
- a common `parse()` workflow
- a stable `List<Table>` output model
- flexibility across text-based, scanned, and mixed-layout PDFs

## Core modules

Depending on how you use the project, you may interact with one or more modules:

- `extractpdf4j-core` — parser implementations, extraction entry points, shared helpers, and core data structures
- `extractpdf4j-cli` — command-line execution layer
- `extractpdf4j-service` — service-oriented integration layer

## Core concepts

### Parser
A parser is the main extraction entry point.

Examples:

- `StreamParser`
- `LatticeParser`
- `OcrStreamParser`
- `HybridParser`
- `IntelligentOcrParser` (2.4.0 candidate: full document API)

Each parser focuses on a different extraction strategy. The common `parse()` returns tables; `IntelligentOcrParser.parseDocument()` returns a richer document result.

### Table
A `Table` represents extracted tabular data.

You typically use it to:

- inspect extracted rows and cells
- convert output to CSV
- feed downstream normalization or ingestion logic

### Fluent configuration
Parsers are typically configured using fluent methods such as:

- `.pages(...)`
- `.dpi(...)`
- `.debug(...)`
- `.keepCells(...)`

This makes parser setup concise and readable.

## Typical API flow

A standard Java API usage pattern looks like this:

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;

import java.util.List;

public class ApiOverviewExample {
    public static void main(String[] args) throws Exception {
        List<Table> tables = new HybridParser("sample.pdf")
                .pages("all")
                .dpi(300f)
                .parse();

        System.out.println("Tables found: " + tables.size());
    }
}
```

## What `parse()` returns

All primary parser flows return:

```java
List<Table>
```

This consistency is important because it means:

- you can swap parser strategies more easily
- downstream code can remain stable
- parser choice does not force a different result model

## Document OCR contract (2.4.0 candidate)

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocument;
import com.extractpdf4j.ocr.OcrDocumentJson;

OcrDocument document = new IntelligentOcrParser("receipt.pdf")
        .dpi(300f).language("eng").parseDocument();
String json = OcrDocumentJson.export(document);
```

`OcrDocument` exposes document type, `text()`, `pages()`, detected
`tables()`, source-backed semantic candidates, validations and review evidence.
`parse()` remains a table-only projection; the full result is accessible
using `parseResult().document()` where supported. A fresh parser per document
is required; parser instances are not thread-safe.

See [Unified OCR](../advanced-usage/unified-ocr.md) for the schema, budgets,
provider selection and source service. The [public demo](../live-demo.md) is
a separate API, not the standalone service contract.

## Recommended starting point

For table extraction:

- start with `HybridParser`
- use `pages("all")` or a narrow page range
- use `dpi(300f)` for scanned or uncertain input
- inspect the first `Table`
- convert to CSV for quick validation

## API reference map

- [Extractor](extractor.md)
- [Parsers](parsers.md)
- [Models](models.md)
- [Unified OCR document result](../advanced-usage/unified-ocr.md#result-structure)
- [Javadocs](https://extractpdf4j.github.io/ExtractPDF4J/apidocs/index.html)

## When to use the Java API instead of CLI

Prefer the Java API when you need:

- application integration
- pipeline orchestration
- custom validation logic
- post-processing in code
- fine-grained control over parser behavior

Prefer the CLI when you need:

- quick terminal execution
- debugging outside code
- batch jobs and scripting
- simple CSV generation without embedding the library


For the additive strict evidence, semantic and financial projections, see the [business intelligence API](../advanced-usage/business-intelligence.md). Legacy parser methods remain unchanged.
