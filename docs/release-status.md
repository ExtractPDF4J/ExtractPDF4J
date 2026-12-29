# Release status and source builds

Status checked 29 December 2026.

| Distribution | Version | How to use |
|---|---|---|
| Published Maven Central artifacts | 2.3.2 | [Installation](installation.md) (Maven/Gradle) |
| Unified OCR source candidate | 2.4.0 | Build the pinned tag below |
| Hosted browser demo and separate API | 2.4.0 source candidate | [Try the public demo](live-demo.md) |

The `v2.4.0` tag exists, but version 2.4.0 has **not** been published to
Maven Central. The public API was upgraded directly from the tagged source on
29 December 2026; its HTTPS health response reported `libraryVersion: 2.4.0`,
`unifiedOcrEnabled: true` and core revision
`0e6d2495b09a8e647174dc2ad7263c3579410fc3`. The browser preview and the
documentation website do not require a Maven publication. Actual release-level
accuracy, independent security review and ABBYY comparison gates are still open.

Verify published versions from [Maven Central metadata](https://repo.maven.apache.org/maven2/io/github/extractpdf4j/extractpdf4j-core/maven-metadata.xml)
or the [Central artifact page](https://central.sonatype.com/artifact/io.github.extractpdf4j/extractpdf4j-core).
The installation examples intentionally use the published 2.3.2 coordinates.

## Build the 2.4.0 candidate locally

Install Java 17+, Maven, Tesseract and English language data. Use a fresh checkout:

```bash
git clone --branch v2.4.0 --depth 1 https://github.com/ExtractPDF4J/ExtractPDF4J.git
cd ExtractPDF4J
git rev-parse HEAD
mvn -B -pl extractpdf4j-cli -am package -DskipTests
```

Confirm the checkout revision is `0e6d2495b09a8e647174dc2ad7263c3579410fc3`.
The normal CLI build creates `extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar`.
Run:

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar --help
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar scan.pdf --mode OCR --out document.json
```

For Java dependency use outside the reactor, install the candidate modules
into your local Maven repository (not Maven Central):

```bash
mvn -B -DskipTests -Dmaven.javadoc.skip=true -Dmaven.source.skip=true install
```

Only after local installation can a separate local build use the 2.4.0
coordinates. Run `mvn -B verify` before integrating changes; skipping tests in
the build commands is only a convenience for trying the already tagged candidate.
The published 2.3.2 API does not contain the new unified-document APIs.

For smaller target-specific runnable artifacts, use
[platform-specific packaging](installation.md#smaller-platform-specific-builds).
The public Oracle Linux 9 API JAR is a **separate** backend build from the
[Web API repository](https://github.com/ExtractPDF4J/ExtractPDF4J-Web).
Do not confuse it with the portable core dependency or the standalone service.

## Optional models and data

The default path uses installed local Tesseract models. Optional PaddleOCR,
TrOCR, neural layout/table and semantic adapters require separately provisioned
models and an appropriate environment. Model weights, medical/insurance records
and demonstration videos are not to be bundled into the Java release.
Each external model/dataset has its own licence and usage constraints, separate
from the Apache-2.0 library. See [OCR engines](advanced-usage/ocr-engines.md)
and [benchmark evidence](benchmarks.md).

No release was published as part of the documentation or hosted demo upgrade.
