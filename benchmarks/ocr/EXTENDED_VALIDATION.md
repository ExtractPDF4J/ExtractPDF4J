# Curved-page, trained local suggestions and service export validation

This is a development increment, not an ABBYY comparison or a release claim.
All document fixtures are fictional. Do not commit genuine identity, medical
or financial documents.

## Implemented and tested in scope

- Opt-in common horizontal text-curvature rectification, with conservative
  fit/edge-ink rejection and inverse source coordinate mapping.
- Locally trainable text document classifier with open-set abstention and
  single-token contextual field tagger. Synthetic training/holdout and
  abstention tests; no production model is shipped. Suggestions always
  require review and never replace confident rule-based classes or fields.
- Bounded weak-token and uncovered ink region proposals for an explicitly
  provisioned mixed-content OCR provider. Test provider verifies exact
  crop-to-source translation and independent observations; actual neural
  inference was not exercised in this increment.
- Colored picture and axis drawing source-linked candidates with review
  flags, without suppression of OCR or inference of visual contents.
- Additional medical, insurance, tax and legal labels; observed claim
  allocation and currency mismatch checks, without inferring eligibility.
- Dependency-free formula-safe semantic XLSX export and searchable PDF
  REST export for PDF or raster inputs, output cap and server-gated neural
  options. Dockerfile adds OCR runtime packages and a non-root user.

## Measured actual OCR and local service validation

Run the paired synthetic development fixture:
```sh
python benchmarks/ocr/smoke_dewarp.py -- java -jar path/to/cli.jar
```

| Common horizontal curved scan | Exact fields |
|---|---:|
| Dewarp disabled | 3/13 |
| Dewarp enabled | 13/13 |

This one generated page is a development example, not independent
photographic accuracy data. Arbitrary book curvature, shadows, occlusion,
security patterns and other challenging scans still need evaluation.

Actual local Spring Boot service smoke checks:

| Input / endpoint output | Result |
|---|---|
| PNG to JSON | HTTP 200, exact synthetic invoice number |
| PNG to XLSX | HTTP 200, independently opened with openpyxl, exact value, no formula cells |
| PNG to searchable PDF | HTTP 200, exact invoice number via pdftotext |
| Scanned PDF to searchable PDF | HTTP 200, exact invoice number via pdftotext |
| Handwritten mode with neural disabled | HTTP 400 |

No-store was verified for every response. Reproduce against a running local
service with `python benchmarks/ocr/smoke_service_exports.py http://127.0.0.1:8080`.
Dockerfile changes are source-only: Docker was unavailable in this environment.
No live deployment or external service was changed.

## Outstanding acceptance

The full gap register remains authoritative: see ABBYY_GAP_REGISTER.md.
Actual provisioned neural model inference, representative handwriting,
multi-token trained semantic extraction, trained visual segmentation,
rotated/nested irregular tables, broader domain coverage, complex scripts,
hostile input/process isolation, independent calibration, sustained workload
and benchmark validation, main web demo integration, Docker/runtime deployment
and direct licensed ABBYY comparison are not complete. Full Maven reactor
and Spring MVC test suite require CI (Maven unavailable locally).
