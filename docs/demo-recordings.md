# Parsing demos and refreshed 2.4.0 recording plan

Existing animations are historical examples. Replace them only with verified
recordings of the new release candidate, using fictional or rights-cleared
documents. Do not upload private receipts, claims or bank data. Record the
actual full commit/version and artifact checksum, command or endpoint and actual output; show review
flags, unresolved values and a mismatch where relevant. Do not simulate
successful extraction or imply unsupported accuracy claims.

| Recording | Input | Show on screen |
|---|---|---|
| STREAM | Fictional text-based statement | Selectable PDF text, CLI mode, two generated CSV files |
| LATTICE | Ruled fictional invoice | Grid, actual extracted table rows and CSV |
| HYBRID | Mixed-layout statement/invoice | Parser choice and resulting tables |
| OCR | Printed image-only scan or photographed GP receipt | Source page, recognized text, layout, fields, source evidence and JSON |
| Business intelligence | Multi-page fictional claim or signed financial statement | Java/REST opt-in, record origins, observed versus derived values, mismatch and abstention |
| OCRSTREAM (compatibility) | Fictional scanned statement | Legacy table-only CSV; clearly label as compatibility, not another new OCR engine |
| Enterprise service | Private local synthetic workload | Authentication, readiness, deadline 504 and recovery; no secret visible |

The public video gallery should emphasize four primary parsing modes
(STREAM, LATTICE, HYBRID, OCR) and present the evidence-first business
projection separately. Keep a legacy OCRSTREAM compatibility example for
existing consumers. Start with repository [sample inputs and expected CSVs](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/examples/parsing-modes)
and use the synthetic generators documented in the
[Phase 7 report](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/document_intelligence/PHASE7_COMPARATIVE_BENCHMARK.md).
If using the web interface, verify the new backend/frontend deployment and
health version first. Store finished MP4s, accessible captions and short GIFs
in the dedicated WebReact media repository rather than Maven artifacts.

Suggested format: 30–60 seconds per parsing mode, readable input/output
side by side, short narration or captions, no blank transitions. Link the
recordings from README, the documentation homepage and mode-specific pages
once the corresponding actual files are verified. Do not replace current
links with prospective filenames.
