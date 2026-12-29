# How It Works

ExtractPDF4J supports multiple extraction strategies because no single parser works well for every PDF layout.

Some PDFs contain a clean text layer. Others are scanned images. Some have clear ruled tables. Others are visually tabular but structurally inconsistent.

That is why ExtractPDF4J provides multiple parser modes and a coordinating hybrid strategy.

## High-level pipeline

```text
PDF (text-based) ──► PDFBox text positions ─┐
                                            ├─► StreamParser ──► Table (cells)
PDF (scanned)    ──► Render to image ───────┼─► LatticeParser ─► Table
                                            └─► OCR ───────────► OcrStreamParser

HybridParser ──► chooses / coordinates strategies and returns List<Table>

OCR (2.4.0 candidate) ──► source text / prepared image ──► recognition
    ──► layout + reading order ──► semantic candidates + validation ──► OcrDocument
```

# Core parser roles

## BaseParser

`BaseParser` provides the shared workflow used by all concrete parsers.

It typically manages:

- file path input
- page selection
- parser configuration
- the common `parse()` pipeline
- returning `List<Table>`

## StreamParser

Uses PDF text positions to infer tabular structure from text layout.

**Best when:**

- the PDF has a real text layer
- rows and columns can be inferred from alignment
- no OCR is needed

## LatticeParser

Works by detecting visible table lines and constructing a grid.

**Best when:**

- table borders are drawn
- the document is scanned
- a structured grid is visually present

## OcrStreamParser

Uses OCR to recover text from image-based documents, then applies table-oriented interpretation.

**Best when:**

- the document has no usable text layer
- OCR can recover readable text
- you still want row/column-style extraction

## HybridParser

Combines or coordinates parser strategies.

**Best when:**

- the document type is mixed
- you want a strong default
- production input varies across files

**Why multiple parsers matter**

Real-world PDFs vary by:

- source system
- scan quality
- border visibility
- text encoding
- page complexity
- OCR recoverability

A single extraction strategy often fails across a mixed batch. Multiple parser modes improve practical reliability.

## IntelligentOcrParser (unified OCR, 2.4.0 candidate)

Document OCR uses source text and OCR observations, page/region preparation,
geometry and optional operator-provisioned recognition/layout/semantic adapters.
It returns source-backed text, ordered layout, actual detected tables and
review candidates; it does not infer missing content or certify accuracy.
See [Unified OCR](../advanced-usage/unified-ocr.md) and [OCR engines](../advanced-usage/ocr-engines.md).

## Output model

All parsers expose a common table projection through `parse()`:

```java
List<Table>
```

This gives table consumers a consistent contract. Unified OCR additionally provides `parseDocument()` returning an `OcrDocument` with page outputs, validation and source provenance.

## Typical decision flow

**Use StreamParser when**

- the PDF is digitally generated
- you can select text in a PDF viewer
- the layout is text-aligned

**Use LatticeParser when**

- cell borders are visible
- the table is ruled
- line-based structure is strong

**Use OcrStreamParser when**

- the PDF is scanned
- the text layer is missing or unusable
- OCR recovery is required

**Use IntelligentOcrParser when**

- full document OCR, recognised text and semantic/layout candidates are needed
- image input or non-tabular scanned forms must be processed

**Use HybridParser when**

- you are unsure
- the batch contains mixed document types
- you want the safest general-purpose default

## Related pages

[Stream Parser](stream.md)

[Lattice Parser](lattice.md)

[OCR Stream Parser](ocr-stream.md)

[Hybrid Parser](hybrid.md)

[Quickstart](../quickstart.md)

[CLI](../cli.md)
