package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Table;
import java.util.List;
import java.util.Objects;

/** Complete OCR output. Text, repeated fields, and source evidence are never replaced by inferred values. */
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
    /** Opt-in strict evidence-first result; does not modify the legacy document or rerun OCR. */
    public com.extractpdf4j.intelligence.DocumentIntelligenceResult intelligence() {
        return com.extractpdf4j.intelligence.DocumentIntelligenceResult.from(this);
    }
    /** Explicit Phase 4 semantic projection of this same observation set. */
    public com.extractpdf4j.intelligence.BusinessDocumentResult businessIntelligence(){
        return com.extractpdf4j.intelligence.BusinessDocumentResult.from(this);
    }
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
