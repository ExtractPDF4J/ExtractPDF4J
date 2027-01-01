# Changelog

All notable changes to **ExtractPDF4J** will be documented in this file.

The project follows **Semantic Versioning** and this changelog format is inspired by **Keep a Changelog**.

---

## [2.4.0] — refreshed release candidate (first Maven Central publication planned)

### Added
- Immutable evidence catalog and document graph; separate observed, derived and unresolved values, source-linked fields, cells and records with versioned JSON.
- Opt-in advanced spatial layout: orientation, multi-column and nested reconstruction, row/column spans and verified cross-page associations.
- Semantic document projection with section context, unfamiliar labelled attributes, scientific notation, logical records and separate confidence dimensions.
- Evidence-first business projection for insurance and financial documents, signed transactions, record origins, claim/receipt links and exact reconciliation with abstention.
- Standalone service `format=business` and an opt-in authenticated, isolated JVM processing profile with hard worker deadlines, readiness and private fixed-cardinality metrics.
- Paired field/record/exact-cell evaluator for independently supplied licensed ABBYY exports, with locked unseen-corpus protocol and reproducible developer reports.

### Fixed
- Recover signed cross-page totals and insurance allocation without changing source values.
- Close temporary-directory traversal handles and retry bounded transient cleanup failures after Windows worker termination, preserving fail-closed behavior and timeout semantics.

### Compatibility and release evidence
- Legacy Java APIs, table extraction and JSON schemas retained; advanced capabilities are additive.
- Release candidate requires full CI on its exact revision, including API snapshots, container tests, scan/SBOM, Javadocs and thin Maven bundle audit.
- First-party synthetic development results are not independent accuracy, ABBYY parity or security certification. Natural handwriting, difficult scans, independently reviewed corpus acceptance and separate web rollout remain outstanding.

### Documentation
- Update source and local Maven instructions, Java and service contracts, release status, benchmark interpretation, and the demo recording plan.

### Foundation from the earlier GitHub-only 2.4.0 build

The 29 December 2026 GitHub release pointed at commit `0e6d2495b09a8e647174dc2ad7263c3579410fc3`; its Maven publication failed. The repository owner has selected a one-time replacement of the GitHub-only release under the same version. This entry covers both the original unified OCR foundation and the subsequent engineering phases. The earlier build and refreshed candidate are different artifacts; distinguish them by full commit SHA and checksum.

### Release packaging
- Publish thin core, CLI and service libraries with sources, Javadoc and POMs to Maven Central; retain all Java/native dependency declarations and extraction code.
- Standalone portable and platform-specific CLI/service JARs are GitHub Release downloads (or default source builds), rather than Maven Central artifacts. Existing Maven coordinates remain unchanged.
- Build a local signed Publisher Portal bundle, reject unexpected dependencies or files and enforce a 5 MB aggregate size budget before uploading those exact bytes.

### Unified OCR
- Add one document-level OCR mode with source-backed text, layout, domain classification, semantic fields, review status and exports. Preserve legacy OCRSTREAM as a compatibility mode.
- Recover photographed-page boundaries under smooth background shadows; guard against cropping clean scans.
- Propose faint-ink and fragmented strokes for optional mixed-content neural recognition; preserve review-only observations.
- Support short multi-token learned field candidates from repeated labelled contexts with source token provenance.
- Add upload admission, resource/time budgets, restricted Docker runtime and automated security and endurance gates.
- Introduce development layout/domain measurement and independently reviewed corpus/ABBYY comparison tooling. Actual independent evidence is still required; this release is not an ABBYY parity or independent security certification claim.

### Added

- Engine-neutral OCR SPI, optional local PaddleOCR command adapter and explicit printed/handwritten/mixed capabilities.
- Opt-in deskew, financial-table region proposals, bounded recognition-region retries and JSON review evidence with source coordinates and disagreements.
- Paired OCR benchmark harness with hashed scans, human-verification gates and explicit missing-engine/coverage reporting. ABBYY results require authorised external execution.

### Fixed

- Preserve fractional Tesseract TSV confidence; bound subprocess lifetime/output and keep diagnostics separate from recognition text.
- Release OCR preprocessing native temporaries and retain raw evidence when retry engines disagree.
- Make macOS CI language-data paths follow Homebrew's prefix and prevent matrix fail-fast cancellation.

### Documentation

- Document the live 2.4.0 source preview separately from published 2.3.2 Maven coordinates.
- Update onboarding, CLI and Java API references, domain use cases, and benchmark evidence; retain legacy table-extraction videos and compatibility guidance.
- Document the separate public API, source build and remaining accuracy/release gates.

## [2.3.2] - 2026-12-23

### Added

- Export tables as JSON Lines or Excel workbooks using CLI `--format jsonl|xlsx`, alongside CSV.
- Add `Table.toJsonLines()` for row-oriented JSON export.

### Fixed

- Detect contiguous five-column statement ledgers before page-wide whitespace inference so titles, account details, summaries and footers do not become transaction rows.
- Preserve all five columns and all 20 data rows in the fictional NZD statement regression fixture; fall back to the existing parser for invalid or interrupted layouts.

### Documentation

- Update Maven/Gradle coordinates, CLI filenames and runnable examples to 2.3.2.

## [2.3.1]

### Added

- Document a reproducible synthetic bank statement example with its source PDF and two verified CSVs.

### Fixed

- Preserve seven transaction columns and source row order for the supported INR statement layout, including separate Value Date, Description, Debit, and Credit fields.
- Write CLI CSV files in UTF-8.

## [2.3.0]

### Added

- Export all detected tables as one JSON document with the CLI's `--json` flag.
- Add experimental, opt-in local ML fallback through `HybridMlParser` and the `MlTableExtractor` SPI.
- Add a runnable Maven example that processes a folder of PDFs and writes one CSV per detected table.
- Add a dedicated Docker image build for the CLI.

### Changed

- Align JavaCPP, OpenCV, Tesseract, and Leptonica on Bytedeco 1.5.14. Update PDFBox, Spring Boot, Picocli, Lombok, JUnit, and Maven Surefire.

### Fixed

- Preserve visual row order and column alignment in statement extraction, keep distinct ruled grids separate, and bound hybrid confidence scores to 0–1.
- Improve OCR stream normalization for locale-specific amounts, accounting signs, credit markers, and month-name dates.

- Include the Maven reactor module descriptors required to build the CLI and service Docker images.

## [2.2.0]

### Added

- Support custom, single-character delimiters in `CsvExporter`.
- Add opt-in extraction diagnostics for parser selection, timing, warnings, and fallback actions.

## [2.1.0] - 2026

### Added
- Introduced **`extractpdf4j-bom`** module for centralized dependency management.
- Added support for importing ExtractPDF4J dependencies via **Maven BOM**.
- Simplified dependency alignment across all ExtractPDF4J modules.
- Introduces a full documentation site powered by MkDocs.

Example:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.extractpdf4j</groupId>
      <artifactId>extractpdf4j-bom</artifactId>
      <version>2.1.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

### Improved
- Improved **multi-module Maven project structure**.
- Improved dependency management across:
    - `extractpdf4j-core`
    - `extractpdf4j-service`
    - `extractpdf4j-cli`
- Improved Maven Central publishing workflow.

### Fixed
- Corrected **SCM metadata configuration** in the root POM.

---

## [2.0.0] - 2025

Major release introducing a **production-grade Java table extraction engine**.

### Added
- Hybrid table extraction engine combining:
    - **Stream parsing** for text-based PDFs
    - **Lattice parsing** for grid-based tables
    - **OCR fallback** for scanned documents
- Native OCR integration via **Tesseract and OpenCV**.
- **Command-line interface (CLI)** for batch extraction.
- **Spring Boot service module** for REST-based document processing.
- CSV export support for extracted tables.
- Configurable OCR DPI settings and extraction modes.

### Improved
- Improved extraction reliability for complex PDF layouts.
- Enhanced handling of multi-page tables.
- Improved OCR detection strategies for scanned documents.

---

## [0.1.2] - 2025

### Added
- CLI quality gates:
    - `--min-score`
    - `--require-headers`
- REST extraction endpoint:

```
POST /api/extract
```

- Asynchronous document extraction using `@Async`.
- Docker multi-stage build support.

### Improved
- OCR strategy improvements including:
    - automatic Tesseract PSM selection
    - support for multi-language OCR (`eng+fra`, etc.)
- Improved logging and extraction diagnostics.

---

## [0.1.1] - 2025

### Improved
- Improved table detection reliability.
- Minor improvements in parsing accuracy.

---

## [0.1.0] - 2025

Initial public release of **ExtractPDF4J**.

### Added
- Java-native PDF table extraction library.
- Stream-based parsing for text-based PDFs.
- Lattice-based parsing for structured tables.
- OCR integration using **Tesseract**.
- Support for multi-page table extraction.
- CSV export of extracted tables.

---

## About ExtractPDF4J

**ExtractPDF4J** is an open-source Java library designed to extract structured tables from both:

- text-based PDFs
- scanned PDFs

The library combines:

- layout-aware parsing
- lattice grid detection
- OCR-based extraction
- hybrid parsing strategies

to reliably extract tabular data from real-world documents such as:

- bank statements
- invoices
- financial reports
- operational documents

---

## Links

[2.3.1]: https://github.com/ExtractPDF4J/ExtractPDF4J/compare/v2.3.0...v2.3.1
[2.3.0]: https://github.com/ExtractPDF4J/ExtractPDF4J/compare/v2.2.0...v2.3.0
[2.2.0]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v2.2.0
[2.1.0]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v2.1.0
[2.0.0]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v2.0.0
[0.1.2]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v0.1.2
[0.1.1]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v0.1.1
[0.1.0]: https://github.com/ExtractPDF4J/ExtractPDF4J/releases/tag/v0.1.0  