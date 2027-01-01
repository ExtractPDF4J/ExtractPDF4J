# ExtractPDF4J

Open-source Java document intelligence, OCR and PDF table extraction. Extract structured tables from digital and scanned PDFs, and use the 2.4.0 source candidate for document text, layout, semantic field candidates and source-linked review evidence from PDFs and images.

!!! info "Refreshed 2.4.0 release candidate"
    Maven Central currently publishes **2.3.2**. The refreshed **2.4.0** candidate can be built locally; the public demo remains a separate deployment. New neural-model adapters are opt-in source features, not enabled on the small public demo. [Release status and source build](release-status.md).

<div class="extract-home">
  <div class="extract-hero">
    <video controls playsinline preload="none" poster="images/extractpdf4j-banner-light.png" aria-label="ExtractPDF4J PDF-to-CSV walkthrough and Java tool comparison">
      <source src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/extractpdf4j-banner-motion.mp4" type="video/mp4">
      <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/extractpdf4j-banner-motion.mp4">Download the banner video</a>
    </video>
    <div class="extract-actions">
      <a class="md-button md-button--primary" href="#watch-the-four-parsing-demos">Watch the parsing demos</a>
      <a class="md-button" href="getting-started/">Get started</a>
      <a class="md-button" href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo">Try live OCR</a>
      <a class="md-button" href="apidocs/index.html">Java API docs</a>
    </div>
  </div>
</div>

The [live demo](https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo) sends documents to the separately hosted Java API only when you request extraction. Try the synthetic scanned statement or a non-sensitive PDF, PNG or JPEG in OCR mode. See [live demo instructions](live-demo.md) and [backend source](https://github.com/ExtractPDF4J/ExtractPDF4J-Web).

## Document intelligence in 2.4.0

| Capability | Learn more |
|---|---|
| Unified OCR: recognised text, layout, tables, fields and validation evidence | [Unified OCR](advanced-usage/unified-ocr.md) |
| Optional handwriting, region routing, neural layout and multimodal adapters | [OCR engines and review](advanced-usage/ocr-engines.md) |
| GP receipts, insurance claims, medical and financial records | [Business intelligence](advanced-usage/business-intelligence.md) · [Document use cases](advanced-usage/document-intelligence.md) |
| Isolated processing, deadlines and authenticated operation | [Enterprise service](advanced-usage/enterprise-service.md) |
| Java, CLI and bounded service workflows | [Quickstart](quickstart.md) · [CLI](cli.md) |
| Benchmarks and ABBYY comparison: measured results and open gates | [Benchmark evidence](benchmarks.md) |

The candidate is experimental where noted. Review extracted data against original documents; no independent ABBYY parity or production accuracy certification is claimed.

## Watch the four parsing demos

These earlier videos demonstrate table extraction, including legacy OCRSTREAM; they are not recordings of the refreshed 2.4.0 build. See the [new recording plan](demo-recordings.md). Use unified OCR for document JSON. Each demo shows the source PDF, the CLI command, and rows from the generated CSV. [Get the sample PDFs, expected CSVs, and commands on GitHub](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/examples/parsing-modes).

<div class="extract-home">
  <div class="extract-gallery">
    <article class="extract-demo">
      <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/statement-to-csv-demo.gif"><img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/statement-to-csv-demo.gif" width="1440" height="530" loading="lazy" alt="STREAM exports the text-based bank statement into two CSVs"></a>
      <div class="extract-demo-body">
        <h3>STREAM</h3>
        <p>Group selectable text into columns. The two-page example exports 29 transactions.</p>
        <p class="extract-media-link"><a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/statement-to-csv-demo.gif">Open animation</a> · <a href="how-it-works/stream/">How STREAM works</a></p>
      </div>
    </article>
    <article class="extract-demo">
      <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/lattice-parsing-demo.gif"><img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/lattice-parsing-demo.gif" width="1440" height="530" loading="lazy" alt="LATTICE extracts four columns from a ruled invoice"></a>
      <div class="extract-demo-body">
        <h3>LATTICE</h3>
        <p>Follow visible grid lines to recover the cells of an invoice table.</p>
        <p class="extract-media-link"><a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/lattice-parsing-demo.gif">Open animation</a> · <a href="how-it-works/lattice/">How LATTICE works</a></p>
      </div>
    </article>
    <article class="extract-demo">
      <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/ocrstream-parsing-demo.gif"><img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/ocrstream-parsing-demo.gif" width="1440" height="530" loading="lazy" alt="OCRSTREAM reads five transactions from an image-only statement"></a>
      <div class="extract-demo-body">
        <h3>OCRSTREAM</h3>
        <p>Use Tesseract to recognize text and recover columns from an image-only PDF.</p>
        <p class="extract-media-link"><a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/ocrstream-parsing-demo.gif">Open animation</a> · <a href="how-it-works/ocr-stream/">How OCRSTREAM works</a></p>
      </div>
    </article>
    <article class="extract-demo">
      <a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/hybrid-parsing-demo.gif"><img src="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/hybrid-parsing-demo.gif" width="1440" height="530" loading="lazy" alt="HYBRID exports the same verified bank statement transactions as STREAM"></a>
      <div class="extract-demo-body">
        <h3>HYBRID</h3>
        <p>Compare extraction strategies when you are unsure how the PDF represents its table.</p>
        <p class="extract-media-link"><a href="https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/hybrid-parsing-demo.gif">Open animation</a> · <a href="how-it-works/hybrid/">How HYBRID works</a></p>
      </div>
    </article>
  </div>
</div>

## Compare Java PDF tools

- **ExtractPDF4J** extracts structured tables from text-based and scanned PDFs; the 2.4.0 source candidate adds unified document OCR with optional providers.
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

[Try the ExtractPDF4J parsing demos](#watch-the-four-parsing-demos) to see the sample inputs and generated outputs.

## Use the Java API

Start with `HybridParser` when the layout is mixed or unknown.

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;

import java.util.List;

public class QuickStart {
    public static void main(String[] args) throws Exception {
        List<Table> tables = new HybridParser("sample.pdf")
                .pages("all")
                .dpi(300f)
                .parse();

        if (!tables.isEmpty()) {
            System.out.println(tables.get(0).toCSV(','));
        }
    }
}
```

See the [Java quickstart](quickstart.md), [installation guide](installation.md), or [CLI reference](cli.md) to run your first extraction.

## Contribute

If ExtractPDF4J helps you, [star the project](https://github.com/ExtractPDF4J/ExtractPDF4J) so more Java developers can find it. [Open an issue](https://github.com/ExtractPDF4J/ExtractPDF4J/issues/new/choose) to share a bug or an idea, or [fork the repository](https://github.com/ExtractPDF4J/ExtractPDF4J/fork) and follow the [contributing guide](contributing.md).
