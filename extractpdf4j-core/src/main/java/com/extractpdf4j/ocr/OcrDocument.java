package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Table;
import java.util.List;
import java.util.Objects;

/**
 * Complete unified OCR output for selected PDF pages or a raster image.
 * Legacy fields, tables and review candidates retain their existing contract.
 * The additive strict, semantic and business projections reuse the immutable
 * observation set and never rerun OCR or replace observed source text.
 *
 * @param pages recognised pages in source order
 * @param schemaIssues missing or conflicting user-declared schema roles
 * @see com.extractpdf4j.intelligence.DocumentIntelligenceResult
 * @see com.extractpdf4j.intelligence.SemanticDocumentResult
 * @see com.extractpdf4j.intelligence.BusinessDocumentResult
 */
public record OcrDocument(List<Page> pages,List<DocumentIssue> schemaIssues) {
    public OcrDocument(List<Page> pages){this(pages,List.of());}
    public OcrDocument { pages = List.copyOf(pages);schemaIssues=List.copyOf(schemaIssues); }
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
                       List<Validation> validations, OcrEvidence evidence,
                       List<OcrVisualArtifacts.Artifact> artifacts,List<String> preparation,OcrMrzRetry.Candidate mrzRetry,List<OcrPageRecovery.Attempt> recoveryAttempts) {
        public Page(int number,Classification classification,String text,List<Field> fields,List<Validation> validations,OcrEvidence evidence,List<OcrVisualArtifacts.Artifact> artifacts,List<String> preparation,OcrMrzRetry.Candidate mrzRetry) {
            this(number,classification,text,fields,validations,evidence,artifacts,preparation,mrzRetry,List.of());
        }
        public Page(int number,Classification classification,String text,List<Field> fields,List<Validation> validations,OcrEvidence evidence) {
            this(number,classification,text,fields,validations,evidence,List.of(),List.of(),null);
        }
        public Page { fields = List.copyOf(fields); validations = List.copyOf(validations); artifacts=List.copyOf(artifacts); preparation=List.copyOf(preparation);recoveryAttempts=List.copyOf(recoveryAttempts); }
        public Page withArtifacts(List<OcrVisualArtifacts.Artifact> value) {return new Page(number,classification,text,fields,validations,evidence,value,preparation,mrzRetry,recoveryAttempts);}
        public Page withPreparation(List<String> value) {return new Page(number,classification,text,fields,validations,evidence,artifacts,value,mrzRetry,recoveryAttempts);}
        public Page withMrzRetry(OcrMrzRetry.Candidate value){return new Page(number,classification,text,fields,validations,evidence,artifacts,preparation,value,recoveryAttempts);}
        public Page withRecovery(List<OcrPageRecovery.Attempt> attempts){return new Page(number,classification,text,fields,validations,evidence,artifacts,preparation,mrzRetry,attempts);}
        public int observationCount(){return evidence.fields().size()+recoveryAttempts.stream().mapToInt(a->a.evidence().fields().size()).sum()+(mrzRetry==null?0:mrzRetry.evidence().fields().size());}
        public List<OcrEntityExtractor.Entity> entities(){return OcrEntityExtractor.extract(evidence);}
        public List<OcrSemanticRecords.Record> records() {return OcrSemanticRecords.extract(this);}
        public boolean requiresReview() {
            return !recoveryAttempts.isEmpty() || mrzRetry!=null || evidence.requiresReview() || artifacts.stream().anyMatch(OcrVisualArtifacts.Artifact::requiresReview) || records().stream().anyMatch(OcrSemanticRecords.Record::requiresReview) || fields.stream().anyMatch(Field::requiresReview)
                    || validations.stream().anyMatch(v -> v.status() != ValidationStatus.PASSED);
        }
    }
    public Type documentType() {
        var types = pages.stream().map(p -> p.classification().type()).filter(t -> t != Type.UNKNOWN).distinct().toList();
        return types.isEmpty() ? Type.UNKNOWN : types.size() == 1 ? types.get(0) : Type.MIXED;
    }
    public String text() { return String.join("\n\f\n", pages.stream().map(Page::text).toList()); }
    /**
     * Projects strict evidence-backed field, cell and record claims.
     * Ambiguous or unsupported associations remain unresolved.
     * @return immutable strict projection of the existing observation set
     */
    public com.extractpdf4j.intelligence.DocumentIntelligenceResult intelligence() {
        return com.extractpdf4j.intelligence.DocumentIntelligenceResult.from(this);
    }
    /**
     * Projects domain-specific financial and insurance records, source
     * locations, possible relationships and non-mutating reconciliation.
     * It does not determine entitlement, fraud, or payment eligibility.
     * @return business interpretation of this document, without another OCR pass
     * @see com.extractpdf4j.intelligence.DocumentIntelligenceJson
     */
    public com.extractpdf4j.intelligence.BusinessDocumentResult businessIntelligence(){
        return com.extractpdf4j.intelligence.BusinessDocumentResult.from(this);
    }
    /**
     * Projects sections, semantic associations, record continuations and
     * separate confidence dimensions. Scores are not calibrated probabilities.
     * @return semantic interpretation of the same observations
     */
    public com.extractpdf4j.intelligence.SemanticDocumentResult semanticIntelligence(){
        return com.extractpdf4j.intelligence.SemanticDocumentResult.from(this);
    }
    public List<Table> tables() {
        return pages.stream().flatMap(p -> p.evidence().layout().tables().stream()).map(OcrLayout.Grid::asTable).toList();
    }
    public List<OcrPageZones.Zone> repeatedMarginCandidates(){return OcrPageZones.detect(pages);}
    public List<OcrTableSequences.Sequence> tableSequences() {return OcrTableSequences.link(pages);}
    public List<OcrStructureGraph.Link> structureLinks(){return OcrStructureGraph.infer(this);}
    public record FieldRef(int page,String key,List<Integer> tokenIndices) {
        public FieldRef {tokenIndices=List.copyOf(tokenIndices);}
    }
    public record DocumentIssue(String code,String message,List<FieldRef> sources) {
        public DocumentIssue {sources=List.copyOf(sources);}
    }
    /** Cross-page differences are flagged, never silently resolved (a PDF may contain several documents). */
    public List<DocumentIssue> crossPageIssues() {
        var result=new java.util.ArrayList<DocumentIssue>();
        for(String key:List.of("passport_number","identity_number","patient_name","claim_number","policy_number","invoice_number","account_number")) {
            for(Type type:Type.values()) {
                if(type==Type.UNKNOWN||type==Type.MIXED||type==Type.FORM)continue;
                var values=new java.util.HashSet<String>();
                var refs=new java.util.ArrayList<FieldRef>();
                for(Page page:pages)if(page.classification().type()==type)for(Field field:page.fields())if(field.key().equals(key)) {
                    values.add(field.value().strip());refs.add(new FieldRef(page.number(),key,field.tokenIndices()));
                }
                if(values.size()>1&&refs.stream().map(FieldRef::page).distinct().count()>1)
                    result.add(new DocumentIssue("CROSS_PAGE_VALUE_DIFFERENCE","Observed "+key+" differs across pages; review whether this is a multi-document packet",refs));
            }
        }
        return List.copyOf(result);
    }
    public boolean requiresReview() { return pages.stream().anyMatch(Page::requiresReview)||!tableSequences().isEmpty()||!crossPageIssues().isEmpty()||!schemaIssues.isEmpty(); }
}
