# Installation

This page covers dependencies, runtime requirements, and native setup notes for **ExtractPDF4J**.

!!! info "Published vs preview"
    The examples that resolve from Maven Central use **2.3.2** (verified 29 December 2026). Unified document OCR and the latest optional models require the **2.4.0 source candidate**. See [release status and the local build procedure](release-status.md).

---

# Requirements

- **Java:** 17+
- **OS:** Linux, macOS, or Windows
- **Build tool:** Maven or Gradle

---

# Recommended Installation (Using BOM)

Starting from **v2.1.0**, ExtractPDF4J provides a **BOM (Bill of Materials)** that simplifies dependency management.

Import the BOM once, then declare modules without specifying versions.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.extractpdf4j</groupId>
      <artifactId>extractpdf4j-bom</artifactId>
      <version>2.3.2</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

Then simply declare the modules you need.

Example:

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-service</artifactId>
</dependency>
```

---

# Modules

ExtractPDF4J is split into multiple modules so you can depend only on what you need.

| Module | Description |
|------|-------------|
| `extractpdf4j-core` | Core extraction utilities and shared models |
| `extractpdf4j-service` | High-level API for table extraction; document OCR endpoint in 2.4.0 source |
| `extractpdf4j-cli` | Command-line interface |
| `extractpdf4j-bom` | Centralized dependency management |

---

# Maven Usage (Without BOM)

If you prefer not to use the BOM, you can declare modules directly.

## Core helpers

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-core</artifactId>
  <version>2.3.2</version>
</dependency>
```

## Service module

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-service</artifactId>
  <version>2.3.2</version>
</dependency>
```

## CLI module

After installing the CLI, try the [synthetic bank statement walkthrough](cli.md#try-the-synthetic-bank-statement).

```xml
<dependency>
  <groupId>io.github.extractpdf4j</groupId>
  <artifactId>extractpdf4j-cli</artifactId>
  <version>2.3.2</version>
</dependency>
```

---

# Gradle

Using the BOM:

```groovy
implementation platform("io.github.extractpdf4j:extractpdf4j-bom:2.3.2")

implementation "io.github.extractpdf4j:extractpdf4j-service"
```

Without BOM:

```groovy
implementation "io.github.extractpdf4j:extractpdf4j-core:2.3.2"
implementation "io.github.extractpdf4j:extractpdf4j-service:2.3.2"
implementation "io.github.extractpdf4j:extractpdf4j-cli:2.3.2"
```

---

# Native Dependencies

ExtractPDF4J relies on several PDF and image-processing libraries.

These include:

- Apache PDFBox
- OpenCV
- optionally **Tesseract + Leptonica** for OCR

---

# Recommended Native Setup

The easiest setup is to use **Bytedeco `*-platform` artifacts**, which bundle native binaries automatically.

This avoids manual native library installation.

Starting in 2.3.0, ExtractPDF4J uses aligned Bytedeco 1.5.14 presets for OpenCV 4.14.0,
Tesseract 5.5.3, and Leptonica 1.87.0. Use the preset versions managed by the
source POM when building with custom native dependencies.

---

# Manual Native Setup (Advanced)

If you provide your own native libraries:

Ensure they are available on your system library path.

Environment variables:

| OS | Variable |
|---|---|
| Linux | `LD_LIBRARY_PATH` |
| macOS | `DYLD_LIBRARY_PATH` |
| Windows | `PATH` |

---

# OCR Setup

If OCR is enabled and Tesseract language data is not found, configure:

```bash
export TESSDATA_PREFIX=/path/to/tessdata
```

On Windows, set `TESSDATA_PREFIX` in **System Environment Variables**.

---

# Local Documentation Setup

If you want to build the documentation locally:

```bash
pip install -r docs/requirements.txt
mkdocs build --strict
```

For local preview:

```bash
mkdocs serve
```

---

# Installation Guidance by Scenario

### Calling the Java API

Use:

```
extractpdf4j-service
```

---

### Building command-line workflows

Use:

```
extractpdf4j-cli
```

---

### Exposing extraction as a service

Use:

```
extractpdf4j-service
```

---

### Building full applications

Use:

```
extractpdf4j-service
```

and add additional modules only if needed.

---

See **[OCR tuning](advanced-usage/ocr-tuning.md)** for recommended OCR configuration and performance settings.

## Smaller platform-specific builds

The 2.4.0 source candidate preserves portable Maven coordinates. The ordinary core JAR resolves native libraries separately; target-specific distribution builds are opt-in. The upcoming Maven publication is planned separately from these local builds. For a deployment that
only runs on one operating system and CPU, you can resolve just the
appropriate JavaCPP native classifier.

From a source checkout, with Java 17+ and Maven:

```bash
mvn -B -Pplatform-dist -Djavacpp.platform=linux-x86_64 \
    -Djavacpp.platform.linux-x86_64=linux-x86_64 \
    -pl extractpdf4j-cli,extractpdf4j-service -am clean verify
```

The resulting runnable files are the **classified** JARs, not the thin
unclassified files from this build:

- `extractpdf4j-cli/target/extractpdf4j-cli-2.4.0-linux-x86_64.jar`
- `extractpdf4j-service/target/extractpdf4j-service-2.4.0-linux-x86_64.jar`

Replace both classifier properties with the actual runtime OS and architecture:
`linux-x86_64`, `linux-arm64`, `macosx-x86_64`, `macosx-arm64`,
`windows-x86_64`, or `windows-arm64`. CI builds and tests the target
represented by each configured runner; other combinations are not claimed
verified merely because the selector accepts them. The second property
sets the selected JavaCPP preset classifier explicitly, avoiding unresolved
Maven interpolation observed on macOS ARM64. For example, on Apple Silicon
use `-Djavacpp.platform=macosx-arm64 -Djavacpp.platform.macosx-arm64=macosx-arm64`.
Do not run a binary for a different architecture. System Tesseract, language packs and optional
externally provisioned neural model requirements are unchanged.

The profile is for local packaging and CI distribution artifacts, not
Maven Central publication. It attaches the native target as a classifier
and disables Maven install/deploy. The release profile rejects native
filtering to prevent accidentally publishing an incompatible core/CLI/service
under existing portable coordinates. The portable CLI and service remain
available for Java consumers who require multiple desktop platforms.

Applications that depend directly on the published core in Maven may
choose a native target at **build time**, for example:

```bash
mvn -Djavacpp.platform=linux-x86_64 -Djavacpp.platform.linux-x86_64=linux-x86_64 clean verify
```

This is a Maven dependency-resolution property, not a Java runtime flag.
Test the complete application on its actual OS, architecture and libc.
For Docker the service build now selects the image target architecture;
the Oracle Linux 9 demo API has its own compatibility profile and must
be rebuilt and tested separately before deployment.

CI compares portable and compact JAR sizes, inspects the embedded native
architectures, rejects marketing media, tests the classifier build, and
runs a packaged CLI and loopback-service smoke. CI artifacts are named
`native-dist-<OS>-<ARCH>`. They are development artifacts until an
official release is published. Publishing a v-prefixed GitHub release starts
this matrix again; if every target passes, the workflow attaches the verified
classified CLI and service JARs and a SHA-256 manifest to that existing release.
It does not publish or modify Maven Central coordinates.
