# ===== Stage 1: Build the JAR =====
FROM maven:3.9.2-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY extractpdf4j-bom ./extractpdf4j-bom

COPY extractpdf4j-core ./extractpdf4j-core
COPY examples/batch-folder-processing/pom.xml ./examples/batch-folder-processing/pom.xml
COPY extractpdf4j-cli ./extractpdf4j-cli
COPY extractpdf4j-service ./extractpdf4j-service

RUN mvn -pl extractpdf4j-service -am clean package -DskipTests

# ===== Stage 2: OCR-capable non-root runtime =====
FROM eclipse-temurin:17-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-eng tesseract-ocr-osd fonts-dejavu-core && rm -rf /var/lib/apt/lists/*
RUN groupadd --gid 10001 extractpdf && useradd --uid 10001 --gid 10001 --no-create-home extractpdf
WORKDIR /app
# =====COPY --from=build /app/target/extractpdf4j-parser-0.1.1.jar ./app.jar=====
COPY --from=build /app/extractpdf4j-service/target/*.jar ./app.jar
USER 10001:10001
ENTRYPOINT ["java","-Djava.awt.headless=true","-Dextractpdf4j.service.unicodeFont=/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf","-jar","app.jar"]
