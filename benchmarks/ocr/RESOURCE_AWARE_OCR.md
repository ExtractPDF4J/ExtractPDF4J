# Resource-aware OCR validation

Printed baseline 69c249f used Linux x86-64, AMD EPYC 9V74, nine visible processors, about 10 GiB RAM, JDK 21 targeting Java 17, Tesseract 5.5.0, a 384 MiB heap and OMP_THREAD_LIMIT=1. The synthetic development workload and normalization are documented in [ADAPTIVE_SWEEP.md](ADAPTIVE_SWEEP.md). Oracle remains unverified. Use the [host probe](ORACLE_PROBE.md) on the target instance.

## Runtime scope

Printed OCR defaults to Tesseract. Experimental PaddleOCR and multi-engine consensus are off by default. The existing TrOCR worker pool is optional. Model admission estimates memory from file sizes and reserves capacity within the class loader. It cannot guarantee a process or container memory limit. All handwriting results require review. No fitted confidence profile or model weights are included.

## Rejected encoder experiment

Both arms used microsoft/trocr-base-handwritten, PyTorch 2.8 CPU, Transformers 4.57.3, two threads, batch size two and greedy decoding. The frozen sample comprised 26 reviewed lowercase handwriting word crops of two or more letters from 13 GNHK test source families disjoint from the training families. GNHK by GoodNotes, Lee, Chung and Lee, ICDAR 2021, CC BY 4.0, via [the pinned dataset revision](https://huggingface.co/datasets/radhakrishnadeshpande/gnhk-pagelevel/tree/0189a76ad06a7df77f21b1fb6fb1fd12414b00f3). No images or annotations are redistributed.

| Encoder | Full state bytes | Peak RSS KiB | Load seconds | Warm inference seconds | Character edits | CER |
|---|---:|---:|---:|---:|---:|---:|
| FP32 | 1,335,873,279 | 1,843,908 | 5.74 | 77.36 | 43/139 | 30.94% |
| Dynamic INT8 | 1,079,359,835 | 1,945,600 | 8.44 | 89.43 | 428/139 | 307.91% |

The smaller serialized state came with higher peak memory, longer latency and more errors. Insertions can push CER above 100%. The checkpoint reported missing pooler parameters in both arms. The offline evaluator measures peak RSS through inference before temporary state serialization. Use evaluate_trocr_onnx.py with and without --dynamic-int8 on identical frozen single-line crops. External graphs and quantisation are confined to offline tools. Remove the old encoderOnnx property and --encoder-onnx adapter argument, which now fail before loading weights. This also retires runtime loading of experimental external FP32 graphs.

These development measurements do not establish production handwriting accuracy, calibrated confidence or a commercial product comparison.

## Final printed regression check

Five fresh JVMs on the same benchmark workspace and hardware configuration processed all 12 pages in 12.464, 15.230, 13.105, 11.658 and 13.464 seconds. The median was 13.105 seconds against a 14.54 second target. Peak process RSS in KiB was 264192, 265408, 266208, 252448 and 271368 respectively. Every run returned six character edits in 2647 reference characters (0.23% CER) and eight exact pages. This is a development benchmark, not an Oracle result.

See [the four draft follow-up issues](FOLLOW_UP_ISSUES.md) for acceptance criteria.
