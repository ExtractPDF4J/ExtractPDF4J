# Models

This page describes the core output model used by ExtractPDF4J.

Table extraction returns `Table` objects. Unified OCR in the [2.4.0 source candidate](../release-status.md) additionally exposes `OcrDocument`.

## `Table`

All parser flows typically return:

```java
List<Table>
```

Each `Table` represents one extracted table from the PDF.

A `Table` is the bridge between extraction and downstream use cases such as:

- CSV export
- data normalization
- validation
- ingestion into applications or services

## `OcrDocument` (2.4.0 candidate)

Full document results expose document type, recognised text, page outputs and
actual detected tables. A page includes its classification, fields, validations,
visual artifacts, preparation and OCR evidence, including raw observations,
source geometry, layout and review-only alternate attempts where available.
Each field has a source-linked key/label/value, token indices, confidence and
review flag. Original observations are retained; a missing field is not
synthesised and a provider score is not a calibrated probability.

Use `IntelligentOcrParser.parseDocument()` and `OcrDocumentJson.export(document)`
for full JSON. See [result structure](../advanced-usage/unified-ocr.md#result-structure)
and [semantic exports](../advanced-usage/unified-ocr.md#semantic-exports-and-schemas).
The table projection remains backward compatible.

## Common usage pattern

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.HybridParser;

import java.util.List;

public class ModelsExample {
    public static void main(String[] args) throws Exception {
        List<Table> tables = new HybridParser("sample.pdf")
                .pages("all")
                .dpi(300f)
                .parse();

        if (!tables.isEmpty()) {
            Table first = tables.get(0);
            System.out.println(first.toCSV(','));
        }
    }
}
```

## CSV export

A common operation on a `Table` is:

```java
table.toCSV(',')
```

This is useful for:

- quick manual review
- writing to files
- testing extraction quality
- feeding CSV-based downstream pipelines

## Example: writing CSV

```java
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.StreamParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class TableCsvExample {
    public static void main(String[] args) throws Exception {
        List<Table> tables = new StreamParser("statement.pdf")
                .pages("1")
                .parse();

        if (!tables.isEmpty()) {
            Files.writeString(Path.of("statement.csv"), tables.get(0).toCSV(','));
        }
    }
}
```

## Cells and structure

Depending on parser mode and configuration, a `Table` may reflect:

- inferred row/column structure
- explicit cell-grid structure
- OCR-backed text grouping
- lattice-detected cell boundaries

When using options like:

```java
.keepCells(true)
```

the parser may preserve more explicit cell-level structure where supported.

## CSV export with a custom delimiter

Use `Table.toCSV(';')` for one table or `CsvExporter` to append the rows of
multiple tables with the same delimiter.

```java
import com.extractpdf4j.helpers.CsvExporter;

CsvExporter exporter = new CsvExporter();
exporter.setDelimiter(";");
String csv = exporter.export(tables);
```

`CsvExporter` defaults to commas and accepts one character as its delimiter.

## Downstream normalization

After extraction, it is common to normalize:

- header names
- date formats
- numeric formatting
- empty values
- column ordering

Typical examples:

- mapping `Txn Date` → `Date`
- trimming whitespace
- standardizing currency columns
- dropping noise rows

## Defensive handling

Always handle:

- empty result sets
- multiple tables
- partial or noisy tables

Example:

```java
if (tables.isEmpty()) {
    System.out.println("No tables found.");
} else {
    for (Table table : tables) {
        System.out.println(table.toCSV(','));
    }
}
```

## Related model usage patterns

A `Table` is often used together with:

- parser configuration methods
- CSV file writing
- template validation logic
- downstream mappers and schema normalizers

## Javadocs

For exact type details and method signatures, use:

- [Javadocs](https://extractpdf4j.github.io/ExtractPDF4J/apidocs/index.html)

## Related pages

- [API Overview](overview.md)
- [Extractor](extractor.md)
- [Parsers](parsers.md)
- [Quickstart](../quickstart.md)


For the additive strict evidence, semantic and financial projections, see the [business intelligence API](../advanced-usage/business-intelligence.md). Legacy parser methods remain unchanged.
