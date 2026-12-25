# Recovery and document intelligence development validation

This report records local engineering validation of the unified OCR branch.
The document raster fixtures are entirely synthetic, and no private identities
or patient records were used. The paired recovery test was used during
implementation, so it is a **development set**, not independent accuracy data.

## Actual local Tesseract paired recovery run

```sh
python benchmarks/ocr/smoke_recovery.py -- java -jar path/to/cli.jar
```

Five generated scans of a fictional invoice, each with five expected fields:

| Case | Initial adaptive implementation | Updated labels, recovery disabled | Updated recovery enabled |
|---|---:|---:|---:|
| Clean | 5/5 | 5/5 | 5/5 |
| Faint | 5/5 | 5/5 | 5/5 |
| Tiny print | 3/5 | 4/5 | 5/5 |
| Patterned paper | 5/5 | 5/5 | 5/5 |
| Blurred and rotated | 4/5 | 5/5 | 5/5 |
| Total | 22/25 | 24/25 | 25/25 |

The first recovery implementation did not improve its baseline. Inspection
revealed visual letter confusions in explicit labels and a small-text OCR
punctuation error. The updated implementation conservatively maps visually
confused longer labels to a unique canonical label, retaining the observed
label and value, and uses plain 2–3x bicubic resizing for observed tiny text.
Two agreeing alternate passes promoted the tiny scan with a review flag;
the initial observations are still available in JSON. No value is invented.

The generated development cases are not evidence of accuracy on arbitrary
documents, handwriting, noisy passports, unseen templates or real mixed
scripts. Additional passes have a latency cost, especially for faint pages.
The runs shared a constrained environment with concurrent tests; wall times
were not a controlled throughput benchmark.

## Tests

- **79/79** focused Java OCR/CLI JUnit tests passed, including original suite,
  additional evidence retention and gated recovery, local barcode/MRZ,
  source-linked entities and RTL ordering, script selection, margin/continuation
  candidates, batch errors, calibration and spreadsheet formula guards.
- **14/14** Python benchmark/calibration unit tests passed.
- Final six-domain local Tesseract regression re-run: **39/39** expected field values, **6/6** classifications, zero false tables.
- Core, CLI and service sources compiled for Java 17 compatibility using ECJ
  and cached dependencies on Java 21; a full Maven reactor build was not
  available locally. The newly added Spring MVC test source is included for CI.
- The Spring Boot service was started on loopback and exercised using actual
  Tesseract OCR: PNG upload to JSON (200), PDF upload to semantic CSV (200),
  invalid DPI (400), invalid input format (422); no-store verified and
  expected invoice number/total matched. These are local integration checks,
  not production deployment or sustained load tests.
- The standalone local review example JavaScript passed Node syntax checking.
  Interactive browser end-to-end validation is still outstanding.
- Empirical confidence profile fitting and abstention logic tested; no
  production profile or held-out human-reviewed dataset supplied.
- Local provisioned neural recovery is available when configured with
  appropriate models. No new independent handwritten-document test was
  executed in this increment.

See ADVANCED_VALIDATION.md for the preceding six-domain synthetic real OCR
test and ABBYY_GAP_REGISTER.md for the remaining mandatory acceptance scope.
No licensed ABBYY head-to-head results are available.
