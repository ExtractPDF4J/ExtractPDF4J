# Release status and source builds

Status checked 2 January 2027. The **refreshed 2.4.0 release candidate** collects the document-intelligence engineering phases and the Windows isolated OCR cleanup fix. The owner selected a one-time replacement of the earlier GitHub-only 2.4.0 release. Maven Central has not published any 2.4.0 module.

| Distribution | Version | How to use |
|---|---|---|
| Maven Central (metadata verified) | 2.3.2 | Published legacy table extraction dependencies |
| Refreshed source candidate | 2.4.0 | Local reactor build and installation below; distinguish by commit SHA |
| Earlier GitHub-only build | 2.4.0 | Original source commit [0e6d249](https://github.com/ExtractPDF4J/ExtractPDF4J/commit/0e6d2495b09a8e647174dc2ad7263c3579410fc3); superseded by the refreshed release when published |
| Separate hosted browser demo and API | 2.4.0 last documented deployment | [Live demo](live-demo.md); check its health response for the actual version |

The 29 December GitHub-only release's [original Maven workflow](https://github.com/ExtractPDF4J/ExtractPDF4J/actions/runs/52428305257) failed. All six 2.4.0 module POM URLs (parent, BOM, core, CLI, service and batch example) returned HTTP 404 from Maven Central on 2 January 2027. Do not confuse GitHub binaries with Maven availability. Since the same version identifies two builds, verify full commit and artifact SHA-256; discard stale locally installed/cached 2.4.0 artifacts and rebuild or download the refreshed packages.
Check [Maven Central metadata](https://repo.maven.apache.org/maven2/io/github/extractpdf4j/extractpdf4j-core/maven-metadata.xml)
before depending on a remote 2.4.0 artifact. Preserve historical version
references in benchmark reports; do not reinterpret them as measurements
of this candidate. The hosted web application is built and deployed separately.
No independent ABBYY comparison, broad real-world accuracy acceptance or
security certification has been established.

## Build the 2.4.0 candidate locally

Use Java 17+, Maven, Tesseract and English language data. From a checkout of
the reviewed refreshed 2.4.0 candidate source (pin its reviewed full
commit SHA; the old tag originally pointed to a different commit):

```bash
git rev-parse HEAD
mvn -B verify
mvn -B install
```

The local installation provides 2.4.0 module coordinates referenced by the
[installation examples](installation.md). The normal CLI build includes the
runtime dependencies in `extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar`.

```bash
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar --help
java -jar extractpdf4j-cli/target/extractpdf4j-cli-2.4.0.jar scan.pdf --mode OCR --out document.json
```

For standalone runnable distributions use the
[platform-specific packaging](installation.md#smaller-platform-specific-builds).
The new [business API](advanced-usage/business-intelligence.md) and
[enterprise service](advanced-usage/enterprise-service.md) are opt-in.
Legacy parsing modes and existing output shapes are retained.

## Publish only after verification

A release steward must approve the exact source revision and matching module
versions, full Linux/macOS/Windows regression tests, API compatibility,
documentation and aggregated Javadocs, restricted-image security and soak
checks, and the thin Central bundle audit. Audit the signed bundle in the release workflow before its upload. Only when those gates pass, confirm all 2.4.0 Maven coordinates remain unpublished, preserve the original source revision and release provenance, and remove/recreate the GitHub-only `v2.4.0` release and tag once at the approved new commit. The previous assets and links may no longer refer to the original bytes. Verify the new tag target, signed bundle, published Central metadata, standalone checksums and a fresh consumer build. Do not reuse any Maven version already published, or move the replacement tag again. This owner-approved one-time correction is not normal versioning practice.

The separate web backend, frontend and production deployment require their own
integration tests, approval and health verification. Media examples must
record the exact verified version; historical recordings are labelled as such.

## Optional models and data

The default path uses installed local Tesseract models. Optional PaddleOCR,
TrOCR, neural layout/table and semantic adapters require separately provisioned
models and an appropriate environment. Neural weights, medical/insurance
records and demonstration videos are not bundled into the Java release.
External models and datasets have independent licensing constraints. See
[OCR engines](advanced-usage/ocr-engines.md) and [benchmark evidence](benchmarks.md).
