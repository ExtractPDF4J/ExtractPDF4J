# Live demo and public API

[Open the ExtractPDF4J live demo](https://extractpdf4j.github.io/ExtractPDF4J-WebReact/#demo).
The browser interface uses a separate Java/Spring Boot backend on Oracle Cloud.
On 29 December 2026 the live HTTPS health endpoint confirmed the original 2.4.0
source build at `0e6d2495b09a8e647174dc2ad7263c3579410fc3`; [release status](release-status.md) distinguishes it from
Maven Central's published artifacts. The separate business-intelligence backend and frontend pull requests must be merged and deployed before this guide can claim that the hosted demo supports the refreshed 2.4.0 business schema. Check health for the actual deployed version.

## Try it

1. Select a synthetic sample, or a **non-sensitive** PDF. For a PNG/JPEG image,
   select OCR mode first.
2. Choose STREAM (text tables), LATTICE (ruled tables), HYBRID (automatic table
   extraction), or OCR (recognised document text and structured candidates).
3. Click Extract. Selecting a document or changing mode does not submit it.
   The capability-check button explicitly requests available modes.
4. Inspect the table results, or OCR text, structured document pages and
   available semantic fields, review flags and source evidence. Download detected
   tables as CSV, or download the OCR document JSON or text.
5. Compare the result with the original preview. No tables does not mean no
   text; a no-readable-text warning does not establish that a page is blank.

The site's configured limits are 5 MiB and two PDF pages; the server may impose
additional limits. The public service processes one extraction at a time and may
return HTTP 429 when busy. This is a small demonstration host, not an enterprise
processing SLA. It uses local printed OCR, not the optional handwriting/neural
workers. Do not upload patient records, real claims, bank statements, credentials
or other confidential material. Documents are sent to the server for processing.

## Public demo API (separate from the library service)

Base: `https://161-33-83-98.sslip.io`.

```bash
curl -fsS https://161-33-83-98.sslip.io/api/v1/health
curl -fsS https://161-33-83-98.sslip.io/api/v1/modes
curl -fsS --max-time 190 \\
  -H 'Content-Type: application/json' \\
  -d '{"sample":"scanned","mode":"OCR"}' \\
  https://161-33-83-98.sslip.io/api/v1/extract
```

Use the example above to extract the built-in fictional scanned statement.
The OCR result includes `document` (structured OCR output), `tables`,
`seconds`, `mode`, `source`, `libraryVersion`, `resultStatus` and
`warnings`. Examples of result status are `TEXT_AND_TABLES`, `TEXT_ONLY`,
`TABLES_ONLY`, `NO_TEXT_OR_TABLES` or table-mode `NO_TABLES`. An explicit
`PAGE_NO_TEXT` warning identifies a page with no recognised text.

For a privately created, non-sensitive test image:

```bash
curl -fsS --max-time 190 \\
  -F file=@synthetic-receipt.png -F mode=OCR \\
  https://161-33-83-98.sslip.io/api/v1/extract/upload
```

Legacy clients can still request OCRSTREAM when the API advertises it; new
document workflows should use OCR. The API health response reports the actual
library version and core source revision. For integration and private
processing, use the [Java API](api/overview.md) or the separate
[standalone service](advanced-usage/unified-ocr.md#service), which has
different endpoints, limits and operator configuration.

Deployment and acceptance evidence:
[Web API repository](https://github.com/ExtractPDF4J/ExtractPDF4J-Web),
[API build and extraction tests](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452645098),
[restricted runtime acceptance](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452307230),
[React demo repository](https://github.com/ExtractPDF4J/ExtractPDF4J-WebReact).
The CI synthetic OCR checks are not independent accuracy evidence or a guarantee
that every live document will extract successfully.
