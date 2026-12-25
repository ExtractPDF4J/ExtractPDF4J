# OCR integration validation — 25 December 2026

This records limited local verification of PR #149. It is not an ABBYY comparison,
a representative handwriting benchmark, or evidence of 99.9% accuracy.

## Actual recognition check

The source was PaddlePaddle's public [English handwriting photo](https://huggingface.co/spaces/PaddlePaddle/PP-OCRv5_Online_Demo/blob/main/examples/handwrite_en_demo.png).
Only two short line crops were checked, each in its original form, with Gaussian
blur (radius 0.7), and with a two-degree rotation. The source is vendor-selected;
these six related cases are not six independent documents. Labels were visually
checked by the assistant, not independently verified by a human. The benchmark
therefore keeps `eligible_for_accuracy_claims` false.

| Engine and configuration | Exact crop matches | Character errors across the six crops |
| --- | --- | --- |
| Tesseract 5.5.0, English, PSM 6, OEM 1 | 0/6 | 97/108 reference characters |
| PaddleOCR 3.8.0, PP-OCRv5 server detector and English mobile recognizer | 6/6 | 0/108 reference characters |
| ABBYY | Not run | No authorized output available |

The final Paddle settings were CPU, one thread, MKL-DNN disabled and a maximum
960-pixel detector working-image side. Both engines received the same hashed crops;
only whitespace was normalized. These numbers describe this tiny smoke set only.
They say nothing about unseen handwriting, small amounts, medical forms or table
structure. Speed was not compared: model startup, concurrency and warm caches make
this run unsuitable for a performance claim.

The same photo was embedded in an image-only PDF and passed through the Java CLI
with `OCRSTREAM`, `--ocr-engine paddleocr`, `--ocr-content HANDWRITTEN`, 150 DPI,
a 192 MiB Java heap, and evidence export. The command succeeded, produced 11 text
regions, and recovered the two checked lines in their expected page regions.
All exported boxes were finite and within the rendered page in point coordinates;
confidence/observation records were present. This validates the recognition and
coordinate path, not the structure or complete transcription of the whole page.

## Failures found by real-model testing

- Default CPU inference raised `ConvertPirAttribute2RuntimeAttribute` in the
  oneDNN/PIR backend. The adapter now explicitly disables MKL-DNN.
- An initial full-page run exited 137 during concurrent inference. A sequential
  rerun with the detector capped at 960 pixels and Java heap at 192 MiB passed.
  This does not isolate the cause of the kill or establish a safe capacity limit.
- Workspace proxy/model-host checks initially prevented model acquisition. The
  official model files were downloaded separately and checked against available
  LFS hashes before populating the local model cache. Cold model preparation is
  separate from the adapter's inference timeout.

The optional runtime remains unsuitable for automatic installation on the 1 GB
hosted demo. Detector downscaling can lose small text. The current adapter returns
line-level boxes, which can span table cells; handwriting table reconstruction
still requires additional validation and finer layout geometry.

## Reproduce the smoke check

Install the optional runtime in a separate environment using
`tools/ocr_adapters/requirements-paddle.txt`. Download the source photo above;
`prepare_handwriting_smoke.py` checks its SHA-256 before applying the fixed crops.
It does not download or redistribute the photo and does not mark labels as
human-verified.

```sh
python3 benchmarks/ocr/prepare_handwriting_smoke.py /private/handwrite_en_demo.png \
  --output /tmp/handwriting-smoke
OMP_THREAD_LIMIT=1 python3 benchmarks/ocr/run_tesseract.py \
  /tmp/handwriting-smoke/manifest.json --allow-unverified --output /tmp/tess.json
OMP_THREAD_LIMIT=1 python3 benchmarks/ocr/run_paddleocr.py \
  /tmp/handwriting-smoke/manifest.json --allow-unverified \
  --python /path/to/ocr-environment/bin/python --output /tmp/paddle.json
python3 benchmarks/ocr/benchmark.py /tmp/handwriting-smoke/manifest.json \
  --allow-unverified --engine tesseract=/tmp/tess.json \
  --engine paddleocr=/tmp/paddle.json --output /tmp/smoke-report.json
```

Tested environment: Linux x86_64, Python 3.12.16, PaddlePaddle 3.3.1, PaddleOCR 3.8.0,
PaddleX 3.8.0 and Java 21.0.9. CPU thread count and the adapter source hash are
recorded by the runner. Official model revisions and parameter hashes:

| Model | Hugging Face revision | SHA-256 of inference.pdiparams |
| --- | --- | --- |
| PP-OCRv5_server_det | ca867c897ecbca8873081573a802ad70d499cb94 | 183146fe9d9910352f68482f623bcbbb9fa7b9e8fa1463b9ad288cef00524d2d |
| en_PP-OCRv5_mobile_rec | 267c36e24c331595590fe7bd72bde2436fd286f2 | 3ec8a97ed6cefe8568d3e2ee90bb193299b566a7661aa4fd52d224b96b59f66b |

Source-photo SHA-256:
`a00a5fe0302f72d1f6de2a13b64a6aaaab5f35de2cdda2581d49a6d578053118`.
Before making product accuracy claims, use consented or suitably licensed held-out
scans, independently verified labels, a larger diverse sample and actual authorized
ABBYY output on the identical inputs.
