FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY extractpdf4j-bom ./extractpdf4j-bom
COPY extractpdf4j-core ./extractpdf4j-core
COPY examples/batch-folder-processing/pom.xml ./examples/batch-folder-processing/pom.xml
COPY extractpdf4j-cli ./extractpdf4j-cli
COPY extractpdf4j-service ./extractpdf4j-service
# Filter native dependencies to the target Linux architecture, then select
# only the classified executable. The portable Maven publication stays intact.
ARG TARGETARCH
RUN set -eu; \
    case "${TARGETARCH:-$(uname -m)}" in \
      amd64|x86_64) native=linux-x86_64 ;; \
      arm64|aarch64) native=linux-arm64 ;; \
      *) echo "Unsupported native target: ${TARGETARCH:-$(uname -m)}" >&2; exit 1 ;; \
    esac; \
    mvn -B -Pplatform-dist -Djavacpp.platform="$native" "-Djavacpp.platform.$native=$native" -pl extractpdf4j-service -am clean package -DskipTests -Dmaven.javadoc.skip=true -Dmaven.source.skip=true; \
    set -- $(find extractpdf4j-service/target -maxdepth 1 -name "extractpdf4j-service-*-$native.jar"); \
    test "$#" -eq 1; test -f "$1"; \
    jar tf "$1" | grep -q '^BOOT-INF/classes/'; cp "$1" /app/app.jar

FROM eclipse-temurin:17-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-eng tesseract-ocr-osd fonts-dejavu-core curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 extractpdf && useradd --uid 10001 --gid 10001 --no-create-home extractpdf \
    && install -d -m 0700 -o 10001 -g 10001 /var/cache/extractpdf4j
WORKDIR /app
COPY --from=build /app/app.jar /app/app.jar
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=55 -XX:ActiveProcessorCount=2 -Djava.awt.headless=true -Djava.io.tmpdir=/tmp" \
    EXTRACTPDF4J_SERVICE_MAX_CONCURRENT_UPLOADS=1 OMP_THREAD_LIMIT=1
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=4 CMD curl --fail --silent http://127.0.0.1:8080/healthz || exit 1
ENTRYPOINT ["java","-Dorg.bytedeco.javacpp.cachedir=/var/cache/extractpdf4j/in-process","-Dextractpdf4j.service.nativeCacheRoot=/var/cache/extractpdf4j","-Dextractpdf4j.service.unicodeFont=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf","-jar","/app/app.jar"]
