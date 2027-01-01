# CLI

ExtractPDF4J includes CLI support for running table extraction from the terminal.
For the `java -jar` examples below, use the executable CLI from
[GitHub Releases](https://github.com/ExtractPDF4J/ExtractPDF4J/releases)
or build it from source using the default Maven profile. The thin Maven Central
CLI artifact from 2.4.0 requires its transitive runtime classpath.

## Default behavior

If you do not pass `--mode`, the CLI defaults to:

- `hybrid`

That means it behaves like:

```bash
--mode HYBRID
```

## Basic usage

```bash
java -jar extractpdf4j-cli-<version>.jar input.pdf \
  --pages all \
  --out tables.csv
```

## Supported modes

```bash
--mode STREAM|LATTICE|HYBRID|OCR|OCRSTREAM
```

## Mode guidance

- `stream` → text-based PDFs
- `lattice` → ruled/grid tables
- `OCR` → full document OCR (PDF, PNG, JPEG), recognised text, layout, tables, field and review evidence (2.4.0 source candidate)
- `OCRSTREAM` → legacy scanned-table compatibility; use OCR for new document workflows
- `hybrid` → general-purpose table extraction default

## Common flags

**Page selection**

```bash
--pages 1|all|1,3-5
```

Examples:

- `--pages 1` → page 1 only
- `--pages 1-3` → pages 1, 2, 3
- `--pages 1-3,5` → pages 1, 2, 3, and 5
- `--pages all` → all pages

## CSV separator
CSV defaults to commas. Pass a single separator character, quoted when your shell treats it specially.

```bash
--sep ';'
```

## Output file
```bash
--out out.csv
```

Text formats write to STDOUT if `--out` is omitted. XLSX requires `--out`. Invalid options return a non-zero process exit status.

## Output formats

- `--format csv` is the default for table modes. Each extracted table contains the original rows and cells, with CSV escaping. A multi-table file export numbers the output paths.
- `--format jsonl` writes one UTF-8 JSON object per row, including each table's header rows. Table and row numbers are one-based, and the row number starts again at 1 for each table. These are extraction ordinals. They do not identify PDF pages.
- `--format xlsx` writes one workbook with a worksheet per table in extraction order, named `Table 1`, `Table 2`, and so on. Cell values are text. This keeps leading-zero identifiers, exact decimal text, and formula-like labels intact.
- `--json` writes the table JSON document in table modes, or the full OCR document in OCR mode, and is used without `--format`. OCR defaults to document JSON; explicit CSV/JSONL/XLSX formats export actual detected tables.

```bash
java -jar extractpdf4j-cli-<version>.jar invoice.pdf --mode STREAM --format jsonl --out rows.jsonl
java -jar extractpdf4j-cli-<version>.jar invoice.pdf --mode STREAM --format xlsx --out tables.xlsx
```

Each line of a JSONL export is an independent object:

```json
{"table":1,"row":1,"cells":["LineID","Description","Amount"]}
{"table":1,"row":2,"cells":["0001","Field kit","120.50"]}
```

Use `Table.toJsonLines()` for a single table in Java. Its records use table number 1. Missing cell text is emitted as an empty string.

## Try the synthetic bank statement

Download the [sample PDF](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf) and the expected UTF-8 CSVs for [page 1](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/examples/synthetic-bank-statement/bank_statement_hybrid-1.csv) and [page 2](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/examples/synthetic-bank-statement/bank_statement_hybrid-2.csv). The statement contains fictional data.

From the root of a 2.4.0 checkout, build the CLI with Java 17 and run:

```bash
mvn -pl extractpdf4j-cli -am package -DskipTests
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \
  examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf \
  --mode STREAM --pages all --out bank_statement.csv
```

The CLI creates `bank_statement-1.csv` with 20 transactions and `bank_statement-2.csv` with 9. Both files have seven columns, including separate Value Date, Description, Debit, and Credit fields. STREAM uses the PDF's text layer. HYBRID produces the same CSVs for this sample.

## JSON output

JSON output is available starting in 2.3.0. To build the runnable CLI JAR from source,
run this from the repository root:

```bash
mvn -pl extractpdf4j-cli -am package -DskipTests
```

The JAR is in `extractpdf4j-cli/target/`. Replace `<version>` in the examples
with the version from the source POM.

Use `--json` to produce one structured JSON document for all detected tables.
This is useful when the result is consumed by services, Kafka consumers, or
other JSON-aware pipeline stages.

```bash
java -jar "extractpdf4j-cli/target/extractpdf4j-cli-<version>.jar" examples/Sample_Utility_Bill.pdf \
  --mode STREAM \
  --json \
  --out tables.json
```

The command writes one file even if the PDF contains multiple tables:

```json
{"tables":[{"rows":[["Date","Description","Amount"],["2026-01-01","Example","42.00"]]}]}
```

Omit `--out` to send the same JSON document to STDOUT, for example:

```bash
java -jar "extractpdf4j-cli/target/extractpdf4j-cli-<version>.jar" examples/Sample_Utility_Bill.pdf --mode STREAM --json
```

`--json` requires no additional libraries or environment variables. For scanned
PDFs, use the usual OCR prerequisites: bundled Bytedeco native artifacts are
recommended; otherwise ensure OpenCV/Tesseract libraries are available on the
system `PATH` and set `TESSDATA_PREFIX` when Tesseract language data is not
found. Each cell is emitted as a JSON string. If no tables are detected, the
CLI reports that on standard error and produces no JSON document.

## Run the CLI in Docker

Build the dedicated CLI image from the repository root. The default native
platform is `linux-x86_64`. For a supported alternative, set
`--build-arg JAVACPP_PLATFORM=<platform>` to match the image architecture.

```bash
docker build -f extractpdf4j-cli/Dockerfile -t extractpdf4j-cli:latest .
docker run --rm \
  --mount "type=bind,source=$PWD/examples,target=/app/inputs,readonly" \
  extractpdf4j-cli:latest /app/inputs/Sample_Utility_Bill.pdf --mode STREAM --json
```

To save files directly, mount a writable host directory and pass an `--out`
path inside that mount. See the [CLI Docker guide](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/extractpdf4j-cli/cli-docker-image.md)
for output mounts and Windows commands.

## DPI
```bash
--dpi 300
```

Recommended:

- use 300–450 for scanned PDFs

## Debug output
```bash
--debug
--debug-dir debug_out
```

Use these when you want intermediate artifacts for troubleshooting.

## Unified document OCR (2.4.0 source candidate) { #ocr-mode }

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \
  scan.png --mode OCR --ocr-language eng --out document.json
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar \
  receipt.pdf --mode OCR --document-fields --format xlsx --out fields.xlsx
```

The default OCR JSON (not the strict business projection) includes recognised document text, document/page type,
fields, detected tables, source geometry, validation and review evidence.
Text-only and no-readable-text results are not invented tables, and a page with
no recognized text is not necessarily blank.
Use `--format csv|jsonl|xlsx` for actual detected tables; use
`--document-fields --format csv|xlsx` for semantic fields, records and artifacts.
Optional `--require-fields` and `--unique-fields` report missing/conflicting
keys rather than guessing values.

| OCR option | Purpose |
|---|---|
| `--ocr-language eng` | Choose an installed language model (explicit multilingual model(s) or opt-in auto routing). |
| `--ocr-engine tesseract\|paddleocr\|trocr` | Select an available provisioned provider. Optional neural models and adapters are not bundled. |
| `--ocr-content PRINTED\|HANDWRITTEN\|MIXED` | Declared content; provider must support the requested type. |
| `--ocr-adaptive`, `--ocr-auto-orient`, `--ocr-dewarp` | Opt-in geometric image preparation with conservative fallback. |
| `--ocr-region-routing` | Opt-in bounded region-provider routing with provisioned models. |
| `--ocr-multimodal` | Review-only provisioned semantic classifier. |
| `--searchable-pdf searchable.pdf` | Separate searchable-copy export; see limitations in unified OCR guide. |

See [Unified OCR](advanced-usage/unified-ocr.md), [optional OCR engines and model setup](advanced-usage/ocr-engines.md) and [document use cases](advanced-usage/document-intelligence.md). The older `--ocr auto|cli|bytedeco` flag selects the OCR helper backend; it is not the extraction mode.


For the strict business JSON schema use the [Java API or standalone REST service](advanced-usage/business-intelligence.md); the CLI retains its existing OCR and table-mode output contracts.

## Extra controls
```bash
--keep-cells
--min-score 0-1
--require-headers Date,Description,Balance
```

Use these to tighten output control in more advanced workflows.

## Example: scanned PDF with lattice mode

```bash
java -jar extractpdf4j-cli-<version>.jar scan.pdf \
  --mode LATTICE \
  --pages 1 \
  --dpi 450 \
  --ocr cli \
  --debug \
  --keep-cells \
  --debug-dir debug_out \
  --out p1.csv
```

## Example: full-document hybrid extraction

```bash
java -jar extractpdf4j-cli-<version>.jar statement.pdf \
  --mode HYBRID \
  --pages all \
  --dpi 400 \
  --out tables.csv
```

## Output behavior

**When** `--out` **is omitted:**

Table modes print CSV with a heading for each table unless a different format is requested; OCR defaults to structured document JSON.

**When** `--out` **is provided:**

Output is written to file.

**When multiple tables are exported as CSV:**

The CLI numbers the output files, for example:

- `out-1.csv`
- `out-2.csv`

## When to use the CLI

**The CLI is useful for:**

- ad hoc extraction
- batch processing
- shell scripting
- CI jobs
- pre-ingestion validation
- debugging parser behavior before integrating the Java API
