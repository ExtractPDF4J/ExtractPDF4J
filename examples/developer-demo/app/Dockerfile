FROM eclipse-temurin:17-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3 tesseract-ocr tesseract-ocr-eng ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY setup_engine.py .
RUN python3 setup_engine.py
COPY server.py .
COPY web web
COPY samples samples
ENV BIND_HOST=0.0.0.0 PORT=8765
EXPOSE 8765
CMD ["python3", "server.py"]
