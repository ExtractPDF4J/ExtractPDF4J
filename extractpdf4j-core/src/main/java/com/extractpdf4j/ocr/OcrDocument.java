package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Table;
import java.util.List;
import java.util.Objects;

/** Complete OCR output. Text, repeated fields, and source evidence are never replaced by inferred values. */
public record OcrDocument(List<Page> pages) {
    public OcrDocument { pages = List.copyOf(pages); }
    public enum Type {
        UNKNOWN, MIXED, PASSPORT, IDENTITY_DOCUMENT, MEDICAL_RECEIPT, MEDICAL_RECORD,
        LAB_REPORT, PRESCRIPTION, INSURANCE_CLAIM, INVOICE, RECEIPT, BANK_STATEMENT,
        UTILITY_BILL, TAX_DOCUMENT, LEGAL_DOCUMENT, FORM
    }
    public record Classification(Type type, List<String> signals) {
        public Classification { Objects.requireNonNull(type); signals = List.copyOf(signals); }
    }
    /** Source token indices refer to evidence.fields on the same page; coordinates are source-page points. */
    public record Field(String key, String label, String value, OcrEngine.Box sourceBox,
                        List<Integer> tokenIndices, double minimumOcrConfidence, boolean requiresReview,
                        String association) {
        public Field { tokenIndices = List.copyOf(tokenIndices); }
    }
    public enum ValidationStatus { PASSED, FAILED, UNVERIFIED }
    public record Validation(String code, ValidationStatus status, String message, List<Integer> tokenIndices) {
        public Validation { tokenIndices = List.copyOf(tokenIndices); }
    }
    public record Page(int number, Classification classification, String text, List<Field> fields,
                       List<Validation> validations, OcrEvidence evidence) {
        public Page { fields = List.copyOf(fields); validations = List.copyOf(validations); }
        public boolean requiresReview() {
            return evidence.requiresReview() || fields.stream().anyMatch(Field::requiresReview)
                    || validations.stream().anyMatch(v -> v.status() != ValidationStatus.PASSED);
        }
    }
    public Type documentType() {
        var types = pages.stream().map(p -> p.classification().type()).filter(t -> t != Type.UNKNOWN).distinct().toList();
        return types.isEmpty() ? Type.UNKNOWN : types.size() == 1 ? types.get(0) : Type.MIXED;
    }
    public String text() { return String.join("\n\f\n", pages.stream().map(Page::text).toList()); }
    public List<Table> tables() {
        return pages.stream().flatMap(p -> p.evidence().layout().tables().stream()).map(OcrLayout.Grid::asTable).toList();
    }
    public boolean requiresReview() { return pages.stream().anyMatch(Page::requiresReview); }
}
