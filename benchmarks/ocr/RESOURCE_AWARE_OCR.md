# Resource-aware OCR validation

Baseline commit 69c249f2f2e2709a4c00d0a1ddefcdbe6408ad5f. The development environment uses Linux x86-64, AMD EPYC 9V74, 9 visible processors, about 10 GiB RAM, OpenJDK 21 targeting Java 17 and Tesseract 5.5.0. Each measurement uses a 384 MiB Java heap and OMP_THREAD_LIMIT=1. The deployment target is a separate one-GiB Oracle VM.

The existing pool is for TrOCR. Tesseract currently starts a separate process per request. Existing code also supplies word retries, calibrated field estimates, layout and sequence candidates, checkbox detection, dewarping and optional local ONNX encoding. These are baseline features.

Historical single-run timings are not acceptance thresholds. See ADAPTIVE_SWEEP.md for the earlier protocol. No customer data, model weights or handwriting crops belong in this report.
