# Release packaging validation (29 December 2026)

> **Historical report and updated release decision (2 January 2027).** The commands
> below describe the earlier 2.4.0 recovery strategy, not instructions to run
> today. The owner has selected a one-time replacement of the GitHub-only
> 2.4.0 release, whose initial tag pointed to
> `0e6d2495b09a8e647174dc2ad7263c3579410fc3`. All six 2.4.0 module POMs
> returned HTTP 404 from Central; the original publication failed. Follow the
> [current release status and gates](../../docs/release-status.md) instead.
> Do not run the historical Central-specific tag commands or publish already
> existing Maven coordinates. Existing measurements refer to their recorded
> revisions, not the refreshed candidate. Keep the replacement tag immutable
> once created.


The original media/native distribution change did not modify Java extraction code, trained weights, OCR
acceptance thresholds or Maven coordinates. Portable executable source builds remain the
default; compact distributions are additional, explicitly target-specific
runnable JARs. Maven Central now uses the thin release profile described below. Do not treat these packaging checks as accuracy benchmarking
or independent security certification.

## Media migration

Seven GIF/MP4 assets, 5,945,239 bytes (5.67 MiB) in the source checkout,
were copied to the existing ExtractPDF4J-WebReact repository. PR
[#21](https://github.com/ExtractPDF4J/ExtractPDF4J-WebReact/pull/21) passed
its frontend/Pages check and was merged. The seven live files under
https://extractpdf4j.github.io/ExtractPDF4J-WebReact/media/ were downloaded
and compared to the Java repository originals; all seven SHA-256 digests
matched. README, documentation homepage, and example README references now
use those URLs. Static poster images, logo, test fixtures, and the Git history
are preserved. Existing release tags/history are not rewritten.

## First-party Maven measurements

Maven 3.9.11, Azul JDK 21.0.8 with compiler release 17, Linux x86_64.
Portable baseline: main commit `172c3b482b451223cd2381ddc19f647bc50893de`.
Both builds skipped source/javadoc generation for runtime-size comparison.

| Runtime artifact | Portable bytes (MiB) | Compact linux-x86_64 bytes (MiB) | Reduction |
| --- | ---: | ---: | ---: |
| core | 497,967 (0.475) | 497,967 (0.475) | Already thin |
| CLI | 486,208,029 (463.684) | 85,190,871 (81.244) | 82.48% |
| service | 486,025,296 (463.510) | 84,800,876 (80.872) | 82.55% |

All 186 compiled core class files were byte-for-byte identical across the
two builds. The portable executable JARs retain their supported native
platforms; each compact executable contained only linux-x86_64 native
payload and no marketing media. Linux compact profile Maven verify passed
541 core, 10 CLI and 8 service tests (559 total, no failures/skips).
This sandbox prohibited Mockito self-attachment under JDK 21; reran
with the standard Mockito javaagent passed through Surefire argLine.
No repository test or assertion was disabled.

Packaged Linux CLI: LATTICE matched golden CSV; unified OCR recovered
203 characters from the fictional scanned statement. Packaged Linux service:
started, passed loopback /healthz, accepted the same fixture through its
multipart document endpoint, recovered identical 203-character text.
The final smoke checks statement anchors and CLI/service text equality.
Strict MkDocs and 40 existing Python OCR unit tests passed. The native
profile rejected a missing selector; the Maven release profile rejected
a platform-filtered release at validate.

## Reproduce / interpret

Run portable package and audit:

```bash
mvn -B -pl extractpdf4j-cli,extractpdf4j-service -am clean package -DskipTests -Dmaven.javadoc.skip=true -Dmaven.source.skip=true
python tools/packaging/check_artifacts.py --output packaging-report/portable.json
```

Run the compact build and audit:

```bash
mvn -B -Pplatform-dist -Djavacpp.platform=linux-x86_64 -Djavacpp.platform.linux-x86_64=linux-x86_64 -pl extractpdf4j-cli,extractpdf4j-service -am clean verify
python tools/packaging/check_artifacts.py --platform linux-x86_64 --baseline packaging-report/portable.json --output packaging-report/compact.json
python tools/packaging/smoke_artifacts.py --cli extractpdf4j-cli/target/extractpdf4j-cli-2.4.0-linux-x86_64.jar --service extractpdf4j-service/target/extractpdf4j-service-2.4.0-linux-x86_64.jar --output packaging-report/runtime.json
```

CI now tests compact distributions on its actual configured runner
architectures; Windows/macOS and Docker container acceptance are gates
outstanding at PR creation, not verified by this Linux test. The Dockerfile
selects linux-x86_64 or linux-arm64 at build time. No Docker daemon was
available for local verification. No release or Oracle deployment was
performed. The separate demo API's Oracle Linux 9 native compatibility
profile must be preserved and retested; merging this library PR is not
evidence that the live API is updated.

The portable core still resolves platform dependencies by default; this
preserves existing Java consumers and LATTICE native functionality.
Applications can opt into target filtering through Maven's
`-Djavacpp.platform=...`; the new profile disables install/deploy to
prevent publishing a reduced native build under portable coordinates.
The release event workflow attaches verified native JARs to the existing
GitHub release after all platform jobs pass; it never uploads unverified
or silently replaces existing release assets.

### Post-merge macOS classifier fix

The main-branch macOS ARM64 compact job for PR #153
([workflow job](https://github.com/ExtractPDF4J/ExtractPDF4J/actions/runs/52414545492/job/162134645291))
failed while resolving the literal native classifier `${javacpp.platform}`
for OpenCV, Leptonica, OpenBLAS and JavaCPP. The portable Maven build had
already passed on macOS; Linux and Windows compact jobs also passed.

Maven 3.10.3 reproduced the exact dependency-resolution failure in a Linux
checkout with Maven JVM OS properties set to simulate macOS ARM64. Adding
`-Djavacpp.platform.macosx-arm64=macosx-arm64` to the otherwise identical
compiler invocation resolved the dependencies and compiled successfully.
The explicit property activates the JavaCPP preset's concrete native
classifier rather than relying on indirect interpolation. CI and Docker now
pass the corresponding property for their selected target.

A separate Maven 3.9.11 Linux cross-build of the Apple Silicon CLI and
service with the correction produced 67.626 MiB and 67.254 MiB JARs,
respectively (85.42% and 85.49% smaller than the audited portable baseline).
The packaging gate confirmed only macOS ARM64 native resources. Cross-building
cannot verify native execution; the real macOS runtime smoke and full native
test suite remain mandatory on the macOS CI runner.

### Retry a Maven Central release without changing the published tag

The first `v2.4.0` tag-push publishing workflow stopped before the audit
or deploy step: the quiet Maven exec-plugin version command returned a
nonzero exit code before printing the expected tag/POM comparison. The
actual POM versions were already 2.4.0, and the five Maven Central module
POM URLs returned 404. This did not require a version change or tag move.

The release workflow now reads the literal Maven POM versions directly,
checks every reactor module, and verifies the checkout is precisely the
commit referenced by the release tag. The new manual dispatch takes an
existing release tag and uses the workflow definition from the selected
branch (normally `main`), but builds and publishes the tagged source.
The earlier workflow serialized retries for the same tag; the current workflow
serializes all Central publications to also prevent a recovery tag racing
the original release tag.

The subsequent Central publishing-quota issue requires a new packaging
configuration, not a retry of the fat-JAR tag. The instructions below
supersede the original retry instructions.

## Thin Maven Central release

The Maven version remains **2.4.0**. The original public GitHub tag
`v2.4.0` is preserved and must not be moved. After merging the thin-packaging
PR and confirming all CI checks, create an additional immutable source tag
`central-v2.4.0` at the reviewed packaging commit. This is **not** a new
Maven version and does not create another GitHub Release:

```bash
git fetch origin main --tags
git tag -a central-v2.4.0 <reviewed-merge-commit-sha> -m "ExtractPDF4J 2.4.0 thin Maven Central packaging"
git push origin refs/tags/central-v2.4.0
```

Do not replace an existing tag or publish if any of the five 2.4.0 coordinates
are already available in Central. Check the Portal for pending deployments.
The Central-specific source tag is not a tag-push publishing trigger.
Use **Actions → Release to Maven Central (OSSRH) → Run workflow** on main;
enter `central-v2.4.0` and leave `publish_now` unchecked to generate a signed
audited ZIP without uploading. When monthly quota is available and no prior
2.4.0 deployment has published, run the workflow with `publish_now` checked,
or download its signed ZIP and upload it via the Portal manually (not both).
The existing `v2.4.0` tag has the old fat packaging and is rejected by the
new workflow.

The Central plugin stages locally with `skipUpload=true`. The offline audit
validates the exact ZIP, five POM coordinates, thin archives, required checksum
files and signature envelopes, and a 5,000,000-byte limit on both ZIP size
and total uncompressed members. The publish step rechecks the same bytes and
uses the official Publisher Portal API. Test bundles are not for publication;
the real release uses the repository's configured GPG key. No upload is
retried automatically on ambiguous failures.

```bash
mvn -B -P release -DskipTests=true -Docr=bytedeco -Dgpg.skip=true -DskipUpload=true clean deploy
python tools/packaging/central_bundle.py --bundle target/central-publishing/central-bundle.zip --version 2.4.0 --unsigned --output packaging-report/central.json
```

The unsigned command is for development only. Maven must be online to execute
the staging goal, although the explicit skipUpload setting prevents any
Central publication. CI tests a separate consumer POM that imports the
installed BOM and resolves dependencies, running CLI and service native/OCR
smoke tests on the resulting classpath.

For GitHub Releases, native artifacts and portable executables stay outside
the Central bundle. The manual **Java CI with Maven** workflow can attach
missing portable JARs to an already-existing GitHub Release from its original
tag, without overwriting existing assets; no Maven publication occurs.

**Limitations:** Thin packaging reduces published bytes, not all downstream
transitive dependencies. It does not establish OCR accuracy or ABBYY parity.
The existing monthly usage is historical and is not erased by this fix.


### Local v2.4.0 thin-package evidence

Using Maven 3.9.11 and JDK 21 (compiler release 17), an isolated,
disposable Bouncy Castle test signing key produced the actual local
Publisher Portal staging ZIP. The release plugin reported upload skipped.

| Measurement | Verified result |
| --- | ---: |
| Signed ZIP | 2,076,386 bytes (2.08 MB) |
| ZIP members, total uncompressed | 2,179,528 bytes (2.18 MB) |
| Files | 84 (five module POMs, nine JARs, signatures and checksum files) |
| Aggregate budget | 5,000,000 bytes |

All 561 Java tests passed (541 core, 10 CLI, 8 service, 2 example).
Compared with the previous v2.4.0 release-profile build, all 186 core,
5 CLI and 12 service compiled class files were byte-identical. An external
Maven consumer imported the installed BOM, resolved both thin CLI and
service plus their transitive dependencies, and passed golden LATTICE CSV,
service health and byte-exact 203-character scanned-statement OCR equality.
The 20 packaging unit tests include malformed bundles, size limits, missing
signatures, changed POM coordinates, checksums, immutable source tags and
mocked Publisher Portal responses. MkDocs strict build passed. Default
portable executables (486.21 MB CLI, 486.03 MB service) and Linux x86_64
compact executables (85.19 MB CLI, 84.80 MB service) were independently
built, passed native-content/size gates and each passed the same LATTICE,
service-health and byte-exact OCR runtime smoke. The explicit attempt to
disable thin packaging in the release profile was rejected by Maven Enforcer.

The test key was discarded. These results validate packaging, not
publication with the production credentials, independent OCR accuracy
or cross-platform CI completion. Actual bundle sizes can vary slightly
by compiler, signing key and build metadata.
