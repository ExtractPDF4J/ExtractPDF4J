# Unified OCR advanced implementation validation

These are targeted engineering checks, **not** population-level OCR accuracy
measurements or a head-to-head comparison with ABBYY. All document fixtures are
fictional. No genuine identity or healthcare records are committed.

## Real OCR on six synthetic scans

Command (with a freshly built CLI and local Tesseract):
```sh
python benchmarks/ocr/smoke_document_domains.py -- java -jar path/to/cli.jar
```

At 150 DPI with the local Tesseract provider and unified OCR mode:

| Document | Exact fields / expected | Classification | False tables |
|---|---:|---|---:|
| GP receipt | 7/7 | Correct | 0 |
| Insurance claim | 6/6 | Correct | 0 |
| Clinical record | 6/6 | Correct | 0 |
| Invoice | 8/8 | Correct | 0 |
| Unfamiliar labelled form | 5/5 | Correct (FORM) | 0 |
| GP receipt with mild blur/rotation | 7/7 | Correct | 0 |
| Total | 39/39 | 6/6 | 0 |

No extra field keys were detected in these fixtures. This exercise disables
visual-artifact detection to isolate text classification and extraction.
Results are limited to straightforward generated layouts and do not measure
handwriting, real-world noise, complex multilingual layouts or generalization.

## Focused JVM checks

65 focused OCR and CLI tests passed using Java 17-compatible source compilation
with ECJ and JUnit Platform, on a Java 21 runtime and locally available project
dependencies. Among the new checks: fictional TD1/TD2/TD3 identity documents,
checksum validation and separate crop observations; genuine generated QR and
Code 128 images; checkbox/signature candidates; labelled clinical and financial
relationships; source-linked continuation candidates; schema checks; photo
boundary and preparation evidence; semantic exports and searchable PDF text.
These are targeted regression tests, not an independently reviewed corpus.
The service Java source also compiled against the updated core and cached
Spring Boot dependencies. All 12 Python benchmark/metric unit tests passed.
The full Maven build, production deployment and ABBYY licensed benchmark are
separate acceptance gates. See ABBYY_GAP_REGISTER.md for every outstanding item.
