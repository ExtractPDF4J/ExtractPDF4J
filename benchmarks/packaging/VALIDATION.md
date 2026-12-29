# Release packaging validation (29 December 2026)

This change does not modify Java extraction code, trained weights, OCR
acceptance thresholds or Maven coordinates. Portable artifacts remain the
default; compact distributions are additional, explicitly target-specific
runnable JARs. Do not treat these packaging checks as accuracy benchmarking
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
Retries and tag-push runs for the same tag share a concurrency group and
do not cancel an active publishing job.

For an aborted publish with no artifacts deployed, after merging the
workflow correction: open **Actions → Release to Maven Central (OSSRH) →
Run workflow**, select the `main` branch, enter `v2.4.0` as `release_tag`,
and run it. Do not move/delete the existing tag, create another GitHub
release, or rerun the old failed workflow definition. Confirm the
publish result and Maven Central artifact availability before upgrading
downstream applications. If any artifacts are already present, investigate
the publication state before retrying; published Maven versions are immutable.
