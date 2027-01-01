[![GitHub stars](https://img.shields.io/github/stars/ExtractPDF4J/ExtractPDF4J?style=social)](https://github.com/ExtractPDF4J/ExtractPDF4J)

---
<br />

<p align="center">
  <a href="https://extractpdf4j.github.io/ExtractPDF4J/">
    <picture>
      <source media="(prefers-reduced-motion: reduce) and (prefers-color-scheme: dark)" srcset="./docs/images/extractpdf4j-banner-dark.png">
      <source media="(prefers-reduced-motion: reduce)" srcset="./docs/images/extractpdf4j-banner-light.png">
      <source media="(prefers-color-scheme: dark)" srcset="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/extractpdf4j-banner-dark-motion.gif">
      <img
        alt="Open the ExtractPDF4J website. Animated banner: A ₹10,000 ATM withdrawal from a synthetic PDF appears in the Debit column of the exported CSV, followed by a comparison of ExtractPDF4J, Tabula Java, Apache PDFBox, and Aspose.PDF for Java."
        width="100%"
        src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/extractpdf4j-banner-light-motion.gif"
      />
    </picture>
  </a>
</p>

<p align="center">
  <a href="https://extractpdf4j.github.io/ExtractPDF4J/" target="_blank">→ extractpdf4j.github.io/ExtractPDF4J ←</a>
  ·
  <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/extractpdf4j-banner-motion.mp4">Watch the banner video</a>
  ·
  <a href="#compare-java-pdf-tools">Compare Java PDF tools</a>
</p>

<p align="center">
  Open-source Java document intelligence, OCR and table extraction for digital PDFs, scanned documents and images.
  <br />
  <br />
  <a href="https://search.maven.org/search?q=io.github.extractpdf4j">
    <img src="https://img.shields.io/badge/Maven%20Central-io.github.extractpdf4j-1565C0?style=for-the-badge" alt="Maven Central" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J">
    <img src="https://img.shields.io/badge/Java-17%2B-1976D2?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17+" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J/releases/latest">
  <img src="https://img.shields.io/github/v/release/ExtractPDF4J/ExtractPDF4J?style=for-the-badge" alt="Latest published release" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J">
    <img src="https://img.shields.io/badge/OCR-supported-5E35B1?style=for-the-badge" alt="OCR Supported" />
  </a>
  <a href="https://extractpdf4j.github.io/ExtractPDF4J/">
    <img src="https://img.shields.io/badge/Docs-live-1E88E5?style=for-the-badge" alt="Docs" />
  </a>
  <a href="https://extractpdf4j.github.io/ExtractPDF4J/apidocs/index.html">
    <img src="https://img.shields.io/badge/Javadocs-API%20Reference-3949AB?style=for-the-badge" alt="Javadocs API reference" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J/stargazers">
    <img src="https://img.shields.io/github/stars/ExtractPDF4J/ExtractPDF4J?style=for-the-badge" alt="GitHub Stars" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J/network/members">
    <img src="https://img.shields.io/github/forks/ExtractPDF4J/ExtractPDF4J?style=for-the-badge" alt="GitHub Forks" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J/actions">
    <img src="https://img.shields.io/github/actions/workflow/status/ExtractPDF4J/ExtractPDF4J/ci.yml?style=for-the-badge&label=build" alt="Build Status" />
  </a>
  <a href="https://github.com/ExtractPDF4J/ExtractPDF4J">
    <img src="https://img.shields.io/badge/Downloads-4K%2B-3949AB?style=for-the-badge" alt="Downloads" />
  </a>
</p>

<br />

# ExtractPDF4J

**ExtractPDF4J** is an open-source, Java-first document intelligence library for digital PDFs, scans and images. It combines stable table-extraction APIs with unified OCR, spatial reconstruction, source-grounded semantic and financial records, and an opt-in enterprise processing service.

**[Try unified OCR in the live demo](https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo)** · [Java quickstart](#java-quickstart) · [Document intelligence use cases](docs/advanced-usage/document-intelligence.md) · [Four table-extraction video demos](#try-it-pdf-to-csv-in-four-parsing-modes)

If ExtractPDF4J saves you time, [give it a star](https://github.com/ExtractPDF4J/ExtractPDF4J) to help other Java developers find it. Found a bug or have an idea? [Open an issue](https://github.com/ExtractPDF4J/ExtractPDF4J/issues/new/choose). Want to contribute? [Fork the repo](https://github.com/ExtractPDF4J/ExtractPDF4J/fork) and follow the [contributing guide](CONTRIBUTING.md).

## Unified OCR and document intelligence (2.4.0 candidate)

`OCR` now returns complete document JSON (raw text, semantic field candidates,
detected tables, source coordinates and validation evidence). `OCRSTREAM`
remains available for existing scanned-table integrations. See the
[unified OCR guide](docs/advanced-usage/unified-ocr.md) and the
[ABBYY scope and remaining gaps](benchmarks/ocr/ABBYY_GAP_REGISTER.md).
The new semantic and layout heuristics are experimental; no ABBYY parity is claimed.

**Release status (2 January 2027):** The refreshed 2.4.0 candidate will replace the earlier GitHub-only build; the two builds have different commit SHAs and checksums. Maven Central metadata still lists **2.3.2**. The separate public demo was deployed from the original 2.4.0 commit; check health for its actual source revision. See [release status and source installation](docs/release-status.md).

| Capability in the 2.4.0 source candidate | Status and scope |
|---|---|
| Unified OCR for PDF/PNG/JPEG | Implemented; text, actual detected tables, source-linked fields, review flags and explicit empty results. |
| Intelligent routing and handwriting | PaddleOCR and region consensus are experimental and off by default. Handwriting requires review. |
| Advanced layout and tables | Opt-in rotated/irregular regions, verified label/header associations, nested grids, merged-cell spans and guarded cross-page records. Real-world accuracy remains unverified. |
| Semantic intelligence | Immutable evidence, observed/derived/unresolved values, section and unfamiliar-label associations, scientific notation, distinct confidence dimensions. Optional learned classifiers remain review-only. |
| Medical, insurance and financial documents | Business projection for claims, receipts, invoices and signed bank transactions, cross-page reconciliation and explicit mismatches. No claims, coverage or payment decisions are automated. |
| Enterprise processing | Optional authenticated isolated JVM, hard worker deadline, bounded scratch, readiness and private metrics. Restricted-container soak and security gates; not an OS sandbox or independent audit. |

See [OCR engines and review](docs/advanced-usage/ocr-engines.md) for optional model setup, and [benchmark evidence](docs/benchmarks.md) for measured results, failed gates and ABBYY comparison status. Neural weights are not bundled or enabled in the small public demo.

## Lightweight deployment packages

Use the thin Maven artifacts for Java applications: Maven or Gradle resolves
the existing libraries and native dependencies transitively. Build the 2.4.0 candidate from source until its standalone CLI and service JARs (portable or platform-specific) are published on [GitHub Releases](https://github.com/ExtractPDF4J/ExtractPDF4J/releases),
or build them from source. The planned thin Central CLI and service JARs are not
standalone `java -jar` distributions.
See [platform-specific packaging](docs/installation.md#smaller-platform-specific-builds).
The demonstration videos and animations are hosted by the existing web
demo rather than stored with the Java release source.

## Web interface and documentation

- [Official ExtractPDF4J documentation](https://extractpdf4j.github.io/ExtractPDF4J/)
- [Web interface](https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo) — live Java extraction; check health for the deployed version. Try a synthetic document or a non-sensitive upload; no installation required.
- [React app and local demo project](https://github.com/ExtractPDF4J/ExtractPDF4J-WebReact) — browser interface and local development examples.
- [Live demo API source](https://github.com/ExtractPDF4J/ExtractPDF4J-Web) — separate restricted public API; distinct from the library's embeddable service module.

## Try it: PDF to CSV in four parsing modes

These four existing recordings demonstrate the earlier table-extraction modes, including legacy OCRSTREAM; they are not verification of the refreshed 2.4.0 build. See the [new recording plan](docs/demo-recordings.md). For complete document JSON use unified OCR; the [live demo](https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo) exposes the new OCR mode. [STREAM](#stream) · [LATTICE](#lattice) · [OCRSTREAM](#ocrstream) · [HYBRID](#hybrid)

Build the CLI from the repository root with Java 17 and Maven. Install Tesseract with English language data for OCRSTREAM and HYBRID.

```bash
mvn -pl extractpdf4j-cli -am clean package -DskipTests
cp "$(find extractpdf4j-cli/target -maxdepth 1 -type f -name 'extractpdf4j-cli-*.jar' \
  ! -name '*-sources.jar' ! -name '*-javadoc.jar')" extractpdf4j-cli.jar
```

### STREAM

Use STREAM when the PDF has selectable text and the table columns are separated by spacing.

<img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/statement-to-csv-demo.gif" alt="STREAM extracts the text-based statement into two CSVs" width="100%" />

[Source PDF](examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf) · [Expected page 1 CSV](examples/synthetic-bank-statement/bank_statement_hybrid-1.csv) · [Expected page 2 CSV](examples/synthetic-bank-statement/bank_statement_hybrid-2.csv)

```bash
java -jar extractpdf4j-cli.jar \
  examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf \
  --mode STREAM --pages all --out bank_statement.csv
```

### LATTICE

Use LATTICE when visible horizontal and vertical lines form a grid around the cells.

<img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/lattice-parsing-demo.gif" alt="LATTICE extracts four columns from the ruled invoice" width="100%" />

[Source PDF](examples/parsing-modes/ruled-invoice.pdf) · [Expected CSV](examples/parsing-modes/ruled-invoice.csv)

```bash
java -jar extractpdf4j-cli.jar \
  examples/parsing-modes/ruled-invoice.pdf \
  --mode LATTICE --pages 1 --out lattice.csv
```

### OCRSTREAM

Use OCRSTREAM for existing scanned-table workflows. For new document-intelligence workflows use OCR. Tesseract reads the text in this sample, and the CSV contains five data rows. The parser uses the recognized header to locate columns and omits it from the CSV.

<img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/ocrstream-parsing-demo.gif" alt="OCRSTREAM extracts five transactions from an image-only statement" width="100%" />

[Source PDF](examples/parsing-modes/scanned-statement.pdf) · [Expected CSV](examples/parsing-modes/scanned-statement.csv)

```bash
java -jar extractpdf4j-cli.jar \
  examples/parsing-modes/scanned-statement.pdf \
  --mode OCRSTREAM --pages 1 --out ocrstream.csv
```

### HYBRID

Use HYBRID when you want ExtractPDF4J to compare extraction strategies. On this text-based sample, HYBRID and STREAM generate identical CSVs.

<img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/hybrid-parsing-demo.gif" alt="HYBRID extracts the two-page bank statement" width="100%" />

[Source PDF](examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf) · [Expected page 1 CSV](examples/synthetic-bank-statement/bank_statement_hybrid-1.csv) · [Expected page 2 CSV](examples/synthetic-bank-statement/bank_statement_hybrid-2.csv)

```bash
java -jar extractpdf4j-cli.jar \
  examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf \
  --mode HYBRID --pages all --out hybrid.csv
```

## Java quickstart

For table extraction on the published 2.3.2 version, start with `HybridParser`.

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;
import java.util.List;

public class QuickStart {
  public static void main(String[] args) throws Exception {
    // Works for BOTH text-based and scanned PDFs (OCR fallback)
    List<Table> tables = new HybridParser("scanned_invoice.pdf")
        .dpi(300f)
        .parse();

    if (!tables.isEmpty()) {
      System.out.println(tables.get(0).toCSV(','));
    }
  }
}
```

### Unified document OCR (2.4.0 source candidate)

Build or install the candidate locally as described in [release status](docs/release-status.md) before using the new APIs.

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocument;
import com.extractpdf4j.ocr.OcrDocumentJson;

public class DocumentQuickStart {
  public static void main(String[] args) throws Exception {
    OcrDocument document = new IntelligentOcrParser("receipt.png")
        .dpi(300f)
        .language("eng")
        .parseDocument();
    System.out.println(OcrDocumentJson.export(document));
  }
}
```

Or run the candidate CLI:

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \
  receipt.png --mode OCR --out receipt.json
```

Inspect the observed text, geometry, fields, validations and review flags before
downstream use. A page with no recognised text is not necessarily blank.
For PNG/JPEG, choose OCR; legacy table workflows remain compatible.


### Evidence-based business intelligence

For strict financial and insurance records, opt in to the evidence-first
layout and business projection on the same OCR observation set:

```java
import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;

var document = new IntelligentOcrParser("claim.pdf")
        .advancedLayoutReconstruction(true)
        .dpi(150).language("eng").parseDocument();
var business = document.businessIntelligence();
System.out.println(DocumentIntelligenceJson.export(business));
```

The strict projections distinguish observed, derived and unresolved values;
they preserve source references and flag discrepancies rather than balancing
the source numbers. The standalone REST service supports
`POST /api/extract/document` with `format=business`; ordinary OCR and all
legacy table modes keep their output contracts. Start with the
[business API guide](docs/advanced-usage/business-intelligence.md) and the
[enterprise service guide](docs/advanced-usage/enterprise-service.md).
Development-only results and independent acceptance requirements are documented
in [benchmarks](docs/benchmarks.md).

---

## What problem it solves

Stop hand-retyping tables from scanned invoices, bank statements, or reports.
Extract structured rows and columns even when the PDF has no text layer, and use the source candidate to inspect document text, semantic values and provenance. Quality depends on the document and configured providers.

## Supported Document Types

Target document families include:

- bank statements
- financial reports
- invoices
- operational documents
- structured business reports
- GP receipts, medical invoices, laboratory reports and prescription layouts
- insurance claim forms and supporting documents
- photographed or skewed certificates, application forms and mixed-layout pages

These are target use cases, not blanket accuracy claims. See the [document-type scenarios and acceptance checks](docs/advanced-usage/document-intelligence.md).

## Production Use Cases

ExtractPDF4J targets workflows such as:

- fintech and banking platforms
- document processing pipelines
- analytics platforms
- enterprise ingestion workflows
- AI / ML data preparation pipelines


## Magic snippet

The copy/paste quick start is at the top of this README under the project description.

---

## Install (Maven + Gradle)

The Maven and Gradle examples below target the refreshed 2.4.0 **after local installation** (or once Central publication is verified); rebuild or remove any stale local 2.4.0 artifacts first. The latest independently checked Maven Central version is 2.3.2; use it for published legacy table extraction. The 2.4.0 release profile stages thin JARs with normal transitive dependencies. See [release status](docs/release-status.md).

### **Maven**

### Recommended: Using the BOM

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.extractpdf4j</groupId>
      <artifactId>extractpdf4j-bom</artifactId>
      <version>2.4.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>io.github.extractpdf4j</groupId>
    <artifactId>extractpdf4j-service</artifactId>
  </dependency>
</dependencies>
```

### Direct Module Usage

If you prefer not to use the BOM:

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-core</artifactId>
  <version>2.4.0</version>
</dependency>
```

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-cli</artifactId>
  <version>2.4.0</version>
</dependency>
```

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-service</artifactId>
  <version>2.4.0</version>
</dependency>
```

### **Gradle**

```kotlin
implementation("io.github.extractpdf4j:extractpdf4j-core:2.4.0")
```

```kotlin
implementation("io.github.extractpdf4j:extractpdf4j-cli:2.4.0")
```

```kotlin
implementation("io.github.extractpdf4j:extractpdf4j-service:2.4.0")
```

---


## Documentation

Project documentation lives in [`/docs`](./docs) and is published to GitHub Pages.
For contributor-focused MkDocs workflow details, see [`docs/docs-development.md`](./docs/docs-development.md).

### Build docs locally

```bash
pip install -r docs/requirements.txt
mkdocs build --strict
```

### Serve docs locally

```bash
mkdocs serve
```

Docs dependencies are pinned to MkDocs 1.x in [`docs/requirements.txt`](./docs/requirements.txt) because MkDocs 2.0 currently warns as incompatible with Material for MkDocs.

---

### Compare Java PDF tools

- **ExtractPDF4J** extracts structured tables from text-based and scanned PDFs using stream, lattice, OCR stream, and hybrid modes.
- **Tabula Java** extracts tables from text-based PDFs using stream and lattice modes. [Tabula Java CLI and API](https://github.com/tabulapdf/tabula-java)
- **Apache PDFBox** creates, edits, renders, and extracts text from PDFs. ExtractPDF4J uses it for PDF processing. [PDFBox features](https://pdfbox.apache.org/) · [Command-line tools](https://pdfbox.apache.org/3.0/commandline.html)
- **Aspose.PDF for Java** creates and edits PDFs and exposes table rows and cells through its `TableAbsorber` API. [Aspose.PDF for Java](https://docs.aspose.com/pdf/java/) · [Table extraction example](https://docs.aspose.com/pdf/java/extract-data-from-table-in-pdf/)

✓ means the named tool provides the feature directly. ✗ means the feature requires other tooling or custom code.

| Capability | ExtractPDF4J | Tabula Java | Apache PDFBox | Aspose.PDF for Java |
| --- | :---: | :---: | :---: | :---: |
| Table extraction API | ✓ | ✓ | ✗ | ✓ |
| OCR to tables in one workflow | ✓ | ✗ | ✗ | ✗ |
| CLI exports tables to both CSV and JSON | ✓ | ✓ | ✗ | ✗ |
| General-purpose PDF creation and editing | ✗ | ✗ | ✓ | ✓ |

For image-only pages, Tabula requires a text layer from an OCR tool. PDFBox can render pages for an external OCR engine, and Aspose provides PDF recognition through a separate Aspose.OCR product. [Tabula scan guidance](https://github.com/tabulapdf/tabula#using-tabula) · [PDFBox rendering](https://pdfbox.apache.org/3.0/commandline.html) · [Aspose.OCR for Java](https://docs.aspose.com/ocr/java/recognition/)

[Try the ExtractPDF4J parsing demos](#try-it-pdf-to-csv-in-four-parsing-modes) to see the sample inputs and generated outputs.

---
## Use cases (3 quick examples)

### Extract from scanned PDF (OCR)

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.OcrStreamParser;
import java.util.List;

List<Table> tables = new OcrStreamParser("scanned_invoice.pdf")
  .dpi(300f)
  .parse();
```

### Extract from text-based PDF (stream/lattice)

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.StreamParser;
import java.util.List;

List<Table> tables = new StreamParser("statement.pdf")
  .pages("1-2")
  .parse();
```

### Batch extraction (folder → CSV)

Runnable Maven example: [`examples/batch-folder-processing`](examples/batch-folder-processing/README.md) (process all PDFs in a directory to CSV).

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

for (File pdf : new File("./invoices").listFiles(f -> f.getName().endsWith(".pdf"))) {
  List<Table> tables = new HybridParser(pdf.getPath())
    .dpi(300f)
    .parse();
  if (!tables.isEmpty()) {
    Files.writeString(Path.of("./out/" + pdf.getName() + ".csv"), tables.get(0).toCSV(','));
  }
}
```

### Custom CSV Delimiter

```java
import com.extractpdf4j.helpers.CsvExporter;

CsvExporter exporter = new CsvExporter();
exporter.setDelimiter(";");
exporter.export(data);
```

---

## Annotation-based configuration

If you prefer declarative configuration, you can annotate a class and build the parser
from that annotation.

```java
import com.extractpdf4j.annotations.ExtractPdfAnnotations;
import com.extractpdf4j.annotations.ExtractPdfConfig;
import com.extractpdf4j.annotations.ParserMode;
import com.extractpdf4j.parsers.BaseParser;

@ExtractPdfConfig(
  parser = ParserMode.HYBRID,
  pages = "all",
  dpi = 300f,
  debug = true
)
class InvoiceParserConfig {}

BaseParser parser = ExtractPdfAnnotations.parserFrom(InvoiceParserConfig.class, "invoice.pdf");
```
---
## Tesseract/OpenCV setup (only what’s necessary)

- **Recommended**: use the Bytedeco `*-platform` artifacts so native binaries are bundled.
- If you bring your own OCR/OpenCV install, ensure native libraries are on the OS path (`LD_LIBRARY_PATH`/`DYLD_LIBRARY_PATH`/`PATH`).
- For OCR, set `TESSDATA_PREFIX` if Tesseract language data is not found.

---

## API reference (Javadocs link)

- Javadocs: [https://extractpdf4j.github.io/ExtractPDF4J/apidocs](https://extractpdf4j.github.io/ExtractPDF4J/apidocs/index.html)
---
## Sample PDFs

The `/examples` directory contains publicly available, non-sensitive PDF files
that can be used to test and understand different extraction scenarios supported
by ExtractPDF4J.

- **sample_utility_bill.pdf**  
  A sample utility bill demonstrating structured text extraction, including
  dates, addresses, account identifiers, and billing totals.

- **sample_monthly_statement.pdf**  
  A multi-page sample financial statement demonstrating table extraction from
  repeated layouts and tabular data. All content is explicitly marked as sample data.

---
## Visual examples

![extractpdf4j-table.png](resources/extractpdf4j-table.png)

![extractpdf4j-visual.png](resources/extractpdf4j-visual.png)

---

# Developer documentation

This section keeps the full project details (architecture, CLI, configuration, and setup) for contributors.

## Architecture

```
PDF (text-based) ──► PDFBox text positions ─┐
                                            ├─► StreamParser ──► Table (cells)
PDF (scanned)    ──► Render to image ──► OpenCV lines/grids ──► LatticeParser ──► Table
                                           └─► OCR (Tesseract) ──────► OcrStreamParser
HybridParser ── coordinates and merges results from the above

Unified OCR (2.4.0) ── PDF/text or image → recognition + layout → OcrDocument
                       optional provisioned models → source-backed review evidence
```

- `BaseParser` provides core workflow (file path, page ranges, `parse()` pipeline).
- `StreamParser` works from PDFBox text coordinates.
- `LatticeParser` runs line detection, grid construction, and cell assignment.
- `OcrStreamParser` adds OCR text where no text layer exists.
- `HybridParser` orchestrates multiple strategies, returning a `List<Table>`.
- `IntelligentOcrParser.parseDocument()` returns an `OcrDocument`; `parse()` remains a table-only projection. See [unified OCR](docs/advanced-usage/unified-ocr.md).

---

## CLI Quickstart

Download the executable CLI from [GitHub Releases](https://github.com/ExtractPDF4J/ExtractPDF4J/releases) (or build it with the default Maven profile), not from Maven Central.

The CLI defaults to **hybrid mode**. If you do not pass `--mode`, it behaves like `--mode HYBRID`.

```bash
java -jar extractpdf4j-cli-<version>.jar input.pdf \
  --pages all \
  --out tables.csv
```

Common flags:

- `--mode STREAM|LATTICE|HYBRID|OCR|OCRSTREAM` (default: HYBRID; OCR is 2.4.0 preview; OCRSTREAM is legacy compatibility)
- `--pages 1|all|1,3-5`
- `--sep ,` (CSV separator)
- `--out out.csv` (omit to print to STDOUT)
- `--format csv|jsonl|xlsx` (CSV is the default for table modes; OCR defaults to document JSON)
- `--json` (table modes: detected tables; OCR: structured document JSON)
- `--dpi 300` (use 300–450 for scans)
- `--debug` and `--debug-dir debug/`
- `--ocr auto|cli|bytedeco`

See the [bank statement demo](#try-it-pdf-to-csv-in-four-parsing-modes) for a complete example.

See also the changelog entry for this documentation pass: [CHANGELOG](CHANGELOG.md).

---

## Project Status

See [release status](docs/release-status.md) for the published version, candidate build and public preview.

- Build tool: **Maven**
- Published coordinates: `io.github.extractpdf4j:extractpdf4j-core:2.3.2`; locally installed candidate: `io.github.extractpdf4j:extractpdf4j-core:2.4.0` (publication pending)
- Java: **17+** (recommended 17+ runtime)

---

## Requirements

- **JDK**: 17+
- **OS**: Linux / macOS / Windows
- **Libraries**:
  - Apache **PDFBox**
  - Bytedeco **OpenCV** (with native binaries)
  - (Optional) Bytedeco **Tesseract** + **Leptonica** for OCR

> Tip: Prefer bytedeco `*-platform` artifacts. They ship native binaries and avoid manual OS setup.

---

## Install (detailed)

### Maven

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-core</artifactId>
  <version>2.4.0</version>
</dependency>
```

### Gradle

```kotlin
implementation("io.github.extractpdf4j:extractpdf4j-core:2.4.0")
```

### Native Notes

- If using bytedeco `*-platform`, you should **not** need extra steps.
- If you bring your own OpenCV/Tesseract:
  - Ensure the native libs are on your OS library path (e.g., `LD_LIBRARY_PATH`, `DYLD_LIBRARY_PATH`, or Windows `PATH`).
  - Set `TESSDATA_PREFIX` to find language data if OCR is enabled.

---

## Quick Start (detailed)

### Stream (Text-based)

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.StreamParser;
import java.nio.file.*;
import java.util.List;

public class StreamQuickStart {
  public static void main(String[] args) throws Exception {
    List<Table> tables = new StreamParser("samples/statement.pdf")
            .pages("1-3")   // or "all"
            .parse();

    if (!tables.isEmpty()) {
      Files.createDirectories(Path.of("out"));
      Files.writeString(Path.of("out/stream_table.csv"), tables.get(0).toCSV(','));
    }
  }
}
```

### Lattice (Ruled/Scanned)

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.LatticeParser;
import java.io.File;
import java.nio.file.*;
import java.util.List;

public class LatticeQuickStart {
  public static void main(String[] args) throws Exception {
    List<Table> tables = new LatticeParser("samples/scanned.pdf")
            .dpi(300f)           // common for scans
            .keepCells(true)     // keep empty cells (if method is present)
            .debug(true)         // write debug artifacts (if method is present)
            .debugDir(new File("out/debug"))
            .pages("all")
            .parse();

    Files.createDirectories(Path.of("out"));
    for (int i = 0; i < tables.size(); i++) {
      Files.writeString(Path.of("out/lattice_table_" + i + ".csv"), tables.get(i).toCSV(','));
    }
  }
}
```

### Hybrid (Mixed Documents)

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;
import java.util.List;

public class HybridQuickStart {
  public static void main(String[] args) throws Exception {
    List<Table> tables = new HybridParser("samples/mixed.pdf")
            .pages("all")
            .parse();
    // process tables as needed
  }
}
```
### Extraction diagnostics

Use `parseResult()` with diagnostics enabled when you need production-friendly timing and parser-selection details without changing the table extraction algorithms.

```java
import com.extractpdf4j.helpers.ExtractionResult;
import com.extractpdf4j.parsers.HybridParser;

ExtractionResult result = new HybridParser("statement.pdf")
    .diagnostics(true)
    .parseResult();

System.out.println(result.diagnostics());
```

Diagnostics report the selected parser, selection reason, pages processed, tables detected, OCR duration, parsing duration, total duration, warnings, and fallback actions.

```text
Parser selected: OCR_STREAM
Reason: No usable text layer detected
Pages processed: 4
Tables detected: 2
OCR duration: 1.74 seconds
Parsing duration: 286 ms
Total duration: 2.11 seconds
Warnings:
- Page 3 required OCR fallback
- Table 2 contains inconsistent row widths
```

### OCR-assisted Stream

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.OcrStreamParser;
import java.util.List;

public class OcrQuickStart {
  public static void main(String[] args) throws Exception {
    List<Table> tables = new OcrStreamParser("samples/scan.pdf")
            .pages("1-2")
            .parse();
  }
}
```

---

## CLI

Run the bundled CLI to extract tables from a PDF. In the 2.4.0 candidate, OCR also supports document JSON from PDF, PNG or JPEG.

Usage:

```bash
java -jar extractpdf4j-cli-<version>.jar <pdf>
     [--mode STREAM|LATTICE|HYBRID|OCR|OCRSTREAM]
     [--pages 1|all|1,3-5]
     [--sep ,]
     [--out out.csv]
     [--format csv|jsonl|xlsx | --json]
     [--debug]
     [--dpi 300]
     [--ocr auto|cli|bytedeco]
     [--keep-cells]
     [--debug-dir <dir>]
     [--min-score 0-1]
     [--require-headers Date,Description,Balance]
```

- **--pages**: page selection. Accepts `"1"`, `"2-5"`, `"1,3-4"`, or `"all"`.
  - Examples:
    - `--pages 1` → only page 1
    - `--pages 1-3` → pages 1,2,3
    - `--pages 1-3,5` → pages 1,2,3 and 5
    - `--pages all` → all pages

Examples:

```bash
java -jar extractpdf4j-cli-<version>.jar scan.pdf --mode LATTICE --pages 1 --dpi 450 --ocr cli --debug --keep-cells --debug-dir debug_out --out p1.csv
java -jar extractpdf4j-cli-<version>.jar statement.pdf --mode HYBRID --pages all --dpi 400 --out tables.csv
java -jar extractpdf4j-cli-<version>.jar invoice.pdf --mode STREAM --format jsonl --out tables.jsonl
java -jar extractpdf4j-cli-<version>.jar invoice.pdf --mode STREAM --format xlsx --out tables.xlsx
java -jar extractpdf4j-cli-<version>.jar examples/Sample_Utility_Bill.pdf --mode STREAM --json --out tables.json
```

Notes:

- Text formats write to STDOUT when `--out` is omitted. XLSX requires an output path.
- CSV uses the first extracted row as-is and numbers the output files when there are multiple tables (e.g., `out-1.csv`, `out-2.csv`).
- JSONL emits one UTF-8 JSON record per extracted row, including headers, for example `{"table":1,"row":1,"cells":["LineID","Amount"]}`. Table and row numbers start at 1.
- XLSX writes one workbook with sheets named `Table 1`, `Table 2`, and so on. Cells are text to preserve values such as `0001` and `-20.25`.
- In table modes, `--json` emits a top-level `tables` array. In OCR mode, it emits structured document JSON. Use it without `--format`. Explicit OCR CSV/JSONL/XLSX exports detected tables; with `--document-fields`, CSV/XLSX instead export semantic fields/records/artifacts.
- `--ocr` sets a system property read by OCR helpers; values: `auto`, `cli`, or `bytedeco`.

---

See the [CLI guide](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/docs/cli.md) for building and running the
dedicated CLI container. The [changelog](CHANGELOG.md#230) lists the
changes in 2.3.0.

## Microservice (via Docker)

This project includes a Spring Boot service for table extraction. The 2.4.0 source candidate adds a separate multipart document OCR endpoint; see the [unified OCR service guide](docs/advanced-usage/unified-ocr.md#service). The public demo uses a different backend. Production suitability requires workload and security validation.

### Requirements

- [Docker](https://www.docker.com/get-started) must be installed and running on your system.

### Building the Docker Image

Navigate to the project's root directory (where the `Dockerfile` is located) and run the following command. This command builds the Docker image using the provided multi-stage `Dockerfile` and tags it with the name `extractpdf4j-service`.

```bash
docker build -t extractpdf4j-service .
```

### Running the Microservice

Once the image has been successfully built, you can run the microservice inside a container using the following command. This will start the service and map the container's internal port 8080 to port 8080 on your local machine, making it accessible.

```bash
docker run -p 8080:8080 extractpdf4j-service
```

Alternatively, download the executable service JAR from GitHub Releases or build with the default Maven profile and run the service directly from the command line.

```bash
java -jar target/extractpdf4j-service-<version>.jar
```

After running either command, you will see the Spring Boot application startup logs in your terminal.

### Using the Endpoint

The service provides a POST endpoint at `/api/extract` for processing PDF files.

Example using curl:

```bash
curl -X POST -F "file=@Scanned_Bank_Statement.pdf" http://localhost:8080/api/extract
```

Expected Response

The service will respond with a 200 OK status and a plain text body containing the extracted table(s) in CSV format.

```
--- Table 1 ---
EXAMPLE BANK,,LID.,,
Statement of Account,,,,Page |
Account Name: Mehuli,Mukherjee,,,Branch: Wellington CBD
Account Number:,,,,01-2345-6789012-000 BIC: EXBKNZ22
bate,Description,,,Debit Credit a Balance
10 Jul 2025 Uber,Trip,,Wellington,"14.18 i 5,407.18"
“aaju 2025 Spotify,,, ,"112.47 5,294.74"
“42 Jul 2025,Electricity,-,Meridian,"332.20 a 4,962.5 |"
43 Jul 2025 Salary,,ACME,Corp,"1,991.95 6,954.46"
“14 jul2025 ATM,,Withdrawal,,"632 6,938.14"
FE Jjul2025 Rent,,Payment,,oe 407000 (stsi<Cs~*st‘is~*«~S BBL
i Jul 2025 POs,,1234,Countdown,"Lambton 253.88 6,577.26"
117 Jul 2025,Groceries,-,New,"World 101.54 | 6,475.72"
“18 jul 2025,Spotify,,,"364.82 6,110.90"
“49 Jul 2025 POS,,1234,Countdown,Lambton 342.19 _ 5768.7 |
"""20 Jul2025.Watercare",,Bill,,"315.07 5,453.64"
2 Jul 2025,Coffee -,Mojo,,"127.21 5,326.4"
“23 4Jul2025,Coffee-Mojo,,,gg 6 4846.83
“24 Jul 2025,Parking -,Wilson,,"2B 4,800.64"
"""25 Jul2025",—Fuel-Z,Energy,,"a72eT 4,527.74"
26 Jul 2025 ATM,,Withdrawal,_ ,"320.19 4,198.58"
27 Jul 2025 Uber,Trip,,Wellington,"437.98 3,760.64"
28 Jul 2025,Parking,-,Wilson,"7 38.22 3,722.38"
29 Jul2025 _,Insurance,-,Tower,"373874 3,348.64"
30 Jul 2025 Fuel,-7,Energy,,261.08 a 3.087.5¢
31 Jul 2025,Salary,ACME,Corp,"385.18 3,472.74"
For queries call,0800 000,000,or visit,examplebank.nz
```

---

## Configuration

- `BaseParser#pages(String)` — set page ranges (e.g., `"1"`, `"2-5"`, `"1,3-4"`, or `"all"`).
- `LatticeParser` chainable options (available in source): `dpi(float)`, `keepCells(boolean)`, `debug(boolean)`, `debugDir(File)`.

> A full `ParserConfig` builder is **not** in this repository. If you want that style, we can add it in a minor release without breaking the current API.

---

## YAML Rules (Normalization)

While extraction focuses on finding table cells, many workflows need consistent headers and typed values. You can maintain a small YAML file to normalize results downstream (header aliases, alignment to canonical names, and date/number formats). Example:

```yaml
headers:
  aliases:
    "Txn Date": ["Transaction Date", "Date"]
    "Description": ["Details", "Narration"]
    "Amount": ["Debit/Credit", "Amt"]

schema:
  align:
    - ["Txn Date", "Description", "Amount"]

formats:
  date:
    input: ["yyyy-MM-dd", "dd/MM/yyyy", "dd-MMM-uuuu"]
    output: "yyyy-MM-dd"
  number:
    decimal_separator: "."
    thousand_separator: ","
    currency_symbols: ["$", "₹", "€"]
```

How to apply:

- Map extracted header texts to canonical names using `headers.aliases`.
- Reorder/ensure columns using `schema.align`.
- Parse and reformat values using `formats.date` and `formats.number`.

Note: The core library does not interpret YAML natively; this pattern keeps normalization explicit in your app while remaining stable across parser updates.

---

## Logging

This project uses [SLF4J](https://www.slf4j.org/). You can bind it to any backend (e.g., Logback, Log4j2, or the simple logger).

- **INFO** logs announce when a table is detected
- **DEBUG** logs provide details:
  - inferred column boundaries
  - detected row positions
  - final grid dimensions

### Enable DEBUG logs

If using the SLF4J Simple backend (`slf4j-simple`), enable debug output with:

```bash
java -Dorg.slf4j.simpleLogger.defaultLogLevel=debug
```

---

## Exports

- **CSV**: `Table#toCSV(char sep)` → returns the CSV as a string.
- **JSON Lines**: `Table#toJsonLines()` → returns one JSON record per row.
- **Programmatic access**: common accessors include `nrows()`, `ncols()`, and `cell(int row, int col)` (if present in your Table class).

**CSV example**

```java
Files.writeString(Path.of("out/table.csv"), table.toCSV(','));
```

(If you want bulk exports, add the optional `Results` helper and use `Results.exportAllCsv(tables, Path.of("out/csv"), ',');`.)

---

## Performance Tips

- Prefer **page ranges** (`pages("1-3")`) over `"all"` when you know where tables are.
- For scans, choose appropriate **DPI** (e.g., 300f). Try `keepCells(true)` to preserve empty grid cells.
- Enable `debug(true)` in `LatticeParser` when tuning; inspect overlays and artifacts in `debugDir`.
- Process files in parallel if you have lots of independent documents.

---

## OCR Preprocessing Tips

For image/scanned PDFs, use lattice or OCR-assisted parsing. Helpful flags and settings:

- `--dpi 300` (try 300–450); higher DPI improves line and OCR accuracy.
- `--ocr auto|cli|bytedeco` to choose OCR backend. Default is `auto`.
- `--debug --debug-dir debug/` to dump intermediate artifacts.
- System properties for OCR CLI fine-tuning:
  - `-Dtess.lang=eng` language
  - `-Dtess.psm=6` page segmentation mode (6 = uniform block)
  - `-Dtess.oem=1` engine mode
  - `-Docr.debug=true` to dump last TSV when no words are detected

Example (lattice, 450 DPI, CLI OCR, debug artifacts):

```bash
java -Dtess.lang=eng -Dtess.psm=6 -Dtess.oem=1 -Docr.debug=true \
  -jar extractpdf4j-cli-<version>.jar scan.pdf \
  --mode LATTICE --dpi 450 --ocr cli --debug --debug-dir debug \
  --out tables.csv
```

Before/after (conceptual):

- Before: low-DPI scan at 150, faint grid → few or no tables detected.
- After: re-run at `--dpi 400` with `--debug` to inspect binarization; switch to `--mode OCRSTREAM` if the text layer is missing.

---

## Error Handling

- `parse()` methods throw `IOException` for file issues.
- When no tables are found, parsers typically return an **empty list** — check `tables.isEmpty()` before writing files.

---

## Known Limitations

- Low-resolution or skewed scans can reduce grid detection and OCR accuracy.
- Handwritten notes/stamps can confuse line detection; crop or pre-process to avoid noisy regions.
- Nested or complex tables work best with lattice. Exports represent the extracted rows as flat cells.

---

## FAQ / Troubleshooting (top 6 issues)

1. **OCR not kicking in on scanned PDFs** → Use `OcrStreamParser` or `HybridParser` and ensure OCR dependencies are available.
2. **UnsatisfiedLinkError for OpenCV/Tesseract** → Switch to `*-platform` dependencies or fix your native library path.
3. **Tables missing in scans** → Increase DPI (300–450) and try lattice/hybrid mode.
4. **Garbled OCR text** → Verify `TESSDATA_PREFIX` and language packs (e.g., `eng`).
5. **Multiple tables per page** → Iterate over results instead of assuming a single table.
6. **Slow extraction** → Limit page ranges and avoid high DPI unless needed.

---

## Roadmap

### Dependency Management & Developer Experience
- Expand BOM-based dependency management for smoother consumer setup.
- Add clearer module-level installation examples for `core`, `service`, and `cli`.
- Improve starter/dependency onboarding documentation for Maven users.

### Parsing & Extraction
- Optional **AutoParser** (delegates to `HybridParser`) as a convenience wrapper.
- Formal `ParserConfig` builder with shared parser options.
- More batch extraction utilities for multi-file workflows.

### Export & Results API
- `Table#toJson()` and `Table#toXlsx(Path)` helpers.
- `Results.exportAllCsv(...)` and `Results.exportAllJson(...)` bulk export helpers.
- Additional structured export formats for downstream processing.

### Documentation & Samples
- More end-to-end examples for text PDFs, scanned PDFs, and OCR workflows.
- Service and CLI usage examples for production-style integration.
- Expanded docs for configuration, tuning, and troubleshooting.

A **stubs & patch** bundle is available to enable these APIs today without breaking changes.

---

## Contributing

PRs welcome! For lattice/OCR changes, include screenshots of debug artifacts if possible. Keep sample PDFs **tiny and sanitized**.
(See `CONTRIBUTING.md`)

---

## Versioning

Semantic Versioning (**SemVer**): MAJOR.MINOR.PATCH.

---

## License

ExtractPDF4J is licensed under Apache-2.0 (See `LICENSE`).

---

## Acknowledgements

- Inspired by **Camelot** (Python) and **Tabula**.
- Built on **Apache PDFBox**, **OpenCV/JavaCV**, and **Tesseract**.
- Thanks to contributors and users who reported edge cases and shared sample PDFs.


### Optional OCR providers and benchmark work (2.4.0 candidate)

PaddleOCR and multi-engine consensus are experimental and disabled by default. No handwriting improvement or calibrated confidence is claimed.

The source tree adds opt-in pluggable OCR providers, an optional local PaddleOCR
adapter for printed/handwritten/mixed content, bounded uncertain-region retries,
and review evidence with source coordinates. Tesseract remains the compatible
default. These changes are present in the 2.4.0 source candidate, but not yet published to Maven Central and do not establish ABBYY parity.
See [OCR engines and review](docs/advanced-usage/ocr-engines.md) and the
[paired benchmark harness](benchmarks/ocr/README.md). Actual ABBYY evaluation needs
an authorised SDK/evaluation or desktop trial and independently verified labels.
