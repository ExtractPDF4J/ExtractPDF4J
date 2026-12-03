# ExtractPDF4J developer demo

A standalone local browser application and IntelliJ-ready Java project demonstrating STREAM, LATTICE and OCRSTREAM with synthetic PDFs. The browser app runs a new Java CLI extraction for every request, previews the PDF, displays tables and downloads the original CSV. It never serves canned answers.

## Launch the browser app

Install Python 3.10+, Java 17+, and Tesseract with English language data. No Python packages or Maven build are required.

From this directory:

```sh
python3 start_demo.py
```

Windows: double-click `START-DEMO.bat`, or run `py -3 start_demo.py`. macOS/Linux: `sh start-demo.sh`.

The first launch downloads the official **ExtractPDF4J CLI 2.3.1 (about 444 MiB)** from Maven Central and verifies its SHA-256. It then opens **http://127.0.0.1:8765**. Subsequent sample runs work offline. Keep the terminal open; Ctrl+C stops the server.

- Ubuntu/Debian prerequisites: `sudo apt-get install python3 openjdk-17-jre tesseract-ocr tesseract-ocr-eng`.
- macOS with Homebrew: `brew install python openjdk@17 tesseract`; follow Homebrew's Java PATH instructions.
- Windows: install Python, Java 17+, and Tesseract with English data. Ensure `java` and `tesseract` are on PATH; reopen the terminal afterward.

If using a local CLI build, set `EXTRACTPDF4J_JAR` to its absolute path and run `python3 app/server.py` directly. The default setup is pinned to the published 2.3.1 artifact for reproducibility.

## Docker alternative

```sh
docker build -t extractpdf4j-demo app
docker run --rm -p 127.0.0.1:8765:8765 extractpdf4j-demo
```

Open http://127.0.0.1:8765. The image installs Tesseract and the CLI. Docker itself was not available for validation; the same server and CLI were tested directly on Linux.

## Run in IntelliJ IDEA

1. Launch the browser app once to install the CLI.
2. In IntelliJ, open the **java-project** directory as a project.
3. Set **Project SDK** to an installed Java **17 or newer JDK** under File → Project Structure. A JDK, rather than only a JRE, is needed to compile this example.
4. Open **src/ExtractionDemo.java**. The project library points to `../app/engine/extractpdf4j-cli.jar`.
5. Select the **STREAM**, **LATTICE** or **OCRSTREAM** run configuration and click Run. Keep the working directory set to `java-project`.

You can also run the source directly from `java-project` with a JDK:

```sh
java --class-path ../app/engine/extractpdf4j-cli.jar src/ExtractionDemo.java STREAM
java --class-path ../app/engine/extractpdf4j-cli.jar src/ExtractionDemo.java LATTICE
java --class-path ../app/engine/extractpdf4j-cli.jar src/ExtractionDemo.java OCRSTREAM
```

The Java console includes the header row in its reported row count where the parser returns a header. The browser uses display metadata to report data rows separately.

## Included documents

| File | Mode | Structure | Verified data rows |
|---|---|---|---|
| app/samples/statement.pdf | STREAM | Two pages, seven fields, long descriptions, separate debit/credit columns | 20 + 9 |
| app/samples/invoice.pdf | LATTICE | Two ruled pages, multiline descriptions, quantities/prices/totals | 11 + 11 |
| app/samples/scanned.pdf | OCRSTREAM | JPEG-compressed image-only table, five columns | 18 |

All three are synthetic. These are reproducible examples, not a general accuracy benchmark or evidence of adoption. The scanned sample has no text layer; every extracted cell matched `ground-truth.json` in the tested environment. The invoice's numeric cells matched the generating values. Its multiline description text is joined **without a separator at the line break** by the published engine; this known limitation is deliberately visible in the demo and expected CSV.

The statement is copied unchanged from `examples/synthetic-bank-statement/synthetic_bank_statement_text.pdf` at repository commit c6c0c9228541c05df077bea2abb38f6b857046ad. The invoice and scan are generated fixtures; their source values are in `app/samples/ground-truth.json`. To regenerate them, install the optional `reportlab`, `pillow` and `pymupdf` packages and run `python3 generate_samples.py`. Expected exports are under `expected/`.

The scanned CSV has no header row. The app adds labels for display only; downloads remain unchanged. Uploaded PDFs use generic display labels and retain every extracted row. Multi-page results remain separate CSV tables.

## Test

After engine installation:

```sh
python3 -m unittest discover -s . -p test_demo.py -v
```

The tests run real extractions and compare CSV cells with expected results, check OCR against the generation source, exercise PDF uploads and verify input/access errors. Verified directly on Linux with Java 21 and Tesseract. Windows/macOS launchers and IntelliJ GUI configuration are provided but were not exercised in the creation environment.

## Record a real demonstration

Open http://127.0.0.1:8765/?record=1 to expose browser recording controls. Click **Start screen recording**, allow capture of the demo tab, perform the demonstration, then click **Stop and download recording**. This captures the actual shared surface with MediaRecorder; it does not assemble screenshots. Browser support and screen-sharing permission are required. It records video only; add narration afterward.

For a complete IntelliJ-and-browser recording, use your computer's screen recorder or OBS and follow `recording/SHOT-GUIDE.md`. The cloud environment cannot control local IntelliJ. Keep recordings out of Git; the supplied .gitignore excludes large video/audio files.

## Local app limits

The server binds to localhost by default, accepts PDFs up to 20 MiB, allows one extraction at a time and limits it to 180 seconds with a 768 MiB Java heap. Input/output temporary files are deleted after a request. Tesseract is required for OCR. It is a local demo app, not a production public upload service.

PDFs stay on the machine running the server. If embedding PDF preview is disabled by your browser, use Open PDF; extraction still works. File downloads, paths and ports can be adjusted locally. No changes to the library or parent Maven modules are needed.

Engine SHA-256: `dbffa579544b6ee20665dbbe3e34ebb0c1986bac6ba3851ce40b34117f6a6fed`.
