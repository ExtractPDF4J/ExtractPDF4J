package com.extractpdf4j.helpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Result wrapper containing extracted tables and optional extraction diagnostics. */
public class ExtractionResult {
    private final List<Table> tables;
    private final ExtractionDiagnostics diagnostics;
    private final com.extractpdf4j.ocr.OcrDocument document;

    public ExtractionResult(List<Table> tables, ExtractionDiagnostics diagnostics) {
        this(tables, diagnostics, null);
    }

    public ExtractionResult(List<Table> tables, ExtractionDiagnostics diagnostics, com.extractpdf4j.ocr.OcrDocument document) {
        this.document = document;
        this.tables = tables == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(tables));
        this.diagnostics = diagnostics;
    }

    public List<Table> tables() { return tables; }
    /** Present for unified OCR extraction; empty for existing table-only parsers. */
    public java.util.Optional<com.extractpdf4j.ocr.OcrDocument> document() { return java.util.Optional.ofNullable(document); }
    public ExtractionDiagnostics diagnostics() { return diagnostics; }
}