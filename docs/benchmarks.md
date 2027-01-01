# Benchmarks and validation

The 2.4.0 candidate includes real-model integrations and reproducible development
diagnostics. **No ABBYY FineReader comparison has been run with licensed output,
no independent broad corpus has been reviewed, and ABBYY parity is not established.**

Evidence types matter:

- Tested implementation: feature exercised in a specific regression/smoke or
  real-model diagnostic; not necessarily accurate on unseen documents.
- Development measurement: reported with dataset, coverage, settings and
  limitations; not a production accuracy claim.
- Open acceptance gate: representative, independently reviewed accuracy,
  resource, security or licensed paired comparison is still needed.

## Selected measured results (first-party development evidence)

| Area / dataset | Result | Interpretation |
|---|---|---|
| Handwriting recognition: 12 annotation-guided GNHK line images | Aggregate CER: Tesseract 68.77%, TrOCR 29.24%; 7/12 and 11/12 nonempty, respectively; 0 exact lines for either | Incomplete diagnostic; missing outputs counted as deletions; not full-page medical/cursive validation. |
| Learned region classifier: 109 held-out GNHK crops | 104/109 correct (95.41%); 100/103 handwritten, 4/6 printed | Heavily imbalanced, annotation-guided crops; does not establish that routed OCR is better. |
| Native multimodal field candidates: 12 fresh fictional forms, 72 gold fields | Existing 10/72; observed-OCR-trained candidate 48/72 exact field matches, 14 false suggestions | Review-only; improved exact-match recall in this diagnostic, no production precision guarantee. |
| Reading order: six synthetic layouts with injected observations | Prior order 4/6 exact; revised 6/6 exact | Geometry regression, no actual OCR inference in this test. |
| OmniDocBench: 39 English pages, research-only diagnostic | Direct Tesseract CER 26.41%; geometric ExtractPDF4J CER 45.40%; table recall 37.04%, precision 13.89%, reading-order pair accuracy 26.95% | **Failed accuracy gate.** Not official leaderboard metrics; false-table detection and text order require improvement. Raw Tesseract did not extract tables. |
| Direct API candidate | [GitHub CI API tests and compatible JAR smoke](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452645098); [restricted 700 MiB runtime OCR and image-scan workflow](https://github.com/ExtractPDF4J/ExtractPDF4J-Web/actions/runs/52452307230) passed. | Printed synthetic demo only; not an independent security audit, clinical validation or sustained production benchmark. |

CER is character error rate; WER is word error rate. Lower is better. Counts
and aggregate rates apply only to the indicated samples, not all documents.

Read the underlying [TrOCR validation](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/TROCR_VALIDATION.md),
[model integration validation](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/INTELLIGENT_MODELS_VALIDATION.md),
[learned-model and OmniDocBench validation](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/LEARNED_MODELS_VALIDATION.md)
and [enterprise acceptance](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/benchmarks/enterprise).

## Latest document-intelligence developer evidence

The Phase 7 evaluation used 11 fictional development PDFs (six digital and
five stress cases), not an unseen or independently annotated corpus. Combined
item-level results (Wilson 95% confidence intervals):

| Metric | Count and result | 95% interval |
|---|---|---|
| Grounded field precision | 148/148 (100%) | 97.47–100% |
| Grounded field recall | 148/151 (98.01%) | 94.32–99.32% |
| Whole-record precision and recall | 24/24 (100%) | 86.20–100% |
| Exact grounded cell precision and recall | 158/158 (100%) | 97.63–100% |
| Unsupported audited assertions | 0/446 (0%) | 0–0.85% |

Worst field recall: invoice identifier 12/13, rotated GP receipt 7/8 and a
simulated pen-stroke receipt 2/3. GP and distorted-scan strata fall short of
95% recall, and simulated pen strokes are **not natural handwriting**.
Do not interpret these combined metrics as exact acceptance on the frozen
corpus; small samples and within-document correlations limit inference. The
[Phase 7 report](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/document_intelligence/PHASE7_COMPARATIVE_BENCHMARK.md)
contains per-cohort interval, stratum and reproduction instructions. For
first-party runtime verification of the build fix, see the
[Windows/Linux/macOS regression](https://github.com/ExtractPDF4J/ExtractPDF4J/actions/runs/53134934458)
and [enterprise acceptance](https://github.com/ExtractPDF4J/ExtractPDF4J/actions/runs/53134934450)
on PR #170. The release preparation revision still requires its own CI.

## Remaining acceptance gates

| Area | Current implementation evidence | Required acceptance before a broad quality claim |
|---|---|---|
| Intelligent region routing | Optional region classifier, configurable providers and review candidates | Writer/template-disjoint real mixed, degraded, printed and handwriting pages; paired per-region CER/WER and critical field precision. |
| Handwriting and inference | Opt-in PaddleOCR/TrOCR and a bounded persistent worker; FP32 ONNX trial, earlier INT8 comparison failed | Representative full-page and medical handwriting, names/numbers, provider coverage, p95/p99 latency/RSS with real models; equivalent or improved accuracy before quantisation promotion. |
| Layout and tables | Geometry, neural layout and Table Transformer adapters, review-only nested/caption/footnote candidates | Annotation-backed reading order, cell structure/spans, nested and cross-page links, chart and footnote cases; false-table suppression and real-page comparisons. |
| Multimodal semantics | Source-backed fields; optional native classifier and LayoutLMv3-compatible integration | Rights-cleared commercial-use weights, held-out field precision/recall, false suggestions, calibration; no pretrained production semantic model assumed. |
| AU/NZ domains | Fictional GP, insurance, financial and medical cases plus open benchmark tools | Hundreds to thousands of rights-cleared independently adjudicated template/writer-disjoint documents; exact critical values, fields, multi-page association and locale checks. |
| Continuous improvement | Review exports, private training importer and confidence calibration tooling | Human-reviewed labels and no leakage, held-out quality/calibration gates, explicit versioned model promotion; never automatically trust a correction. |
| Enterprise and ABBYY | Restricted-runtime tests, release comparison harness, resource limits | Real-model sustained concurrency and failure tests, independent penetration review, licensed ABBYY exports on identical adjudicated documents. |

## Compare fairly with ABBYY FineReader

Use the [paired benchmark harness](https://github.com/ExtractPDF4J/ExtractPDF4J/tree/main/benchmarks/ocr)
and [gap register](https://github.com/ExtractPDF4J/ExtractPDF4J/blob/main/benchmarks/ocr/ABBYY_GAP_REGISTER.md).
A licensed evaluator supplies ABBYY exports; do not acquire or distribute
protected documents or model weights without permission. Hash inputs and outputs,
record engine versions/options, hardware, elapsed time and missing results,
and independently review labels before scoring. Use identical inputs and
relevant settings for both engines. Evaluate OCR text, fields, layout, tables,
review burden and operational performance separately; do not substitute
synthetic checks for representative accuracy.

OmniDocBench and other datasets have their own use conditions. Respect the
research-only restrictions documented in the repository and do not redistribute
dataset images or claim official leaderboard scores.

See [document use cases](advanced-usage/document-intelligence.md) for AU/NZ
testing scenarios and [release status](release-status.md) for publication status.
