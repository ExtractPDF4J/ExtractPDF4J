package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;
import static com.extractpdf4j.intelligence.SemanticFinancialReconciliation.*;

/**
 * Opt-in insurance and financial interpretation. All observed values retain
 * original source locations and literal text. Page scopes, relationships and
 * checks are explicit interpretations, not claims of validity or entitlement.
 * No external services, templates, vendor rules or inferred missing values.
 */
public final class BusinessDocumentResult {
    public enum DocumentKind { CLAIM, BENEFIT_STATEMENT, MEDICAL_BILL, INVOICE, RECEIPT, BANK_STATEMENT, OTHER, UNRESOLVED }
    public enum RecordKind { CLAIM_EXPENSE, INVOICE_ITEM, RECEIPT_ITEM, BANK_TRANSACTION }
    public enum LinkKind { SUPPORTS_CLAIM, POSSIBLE_DUPLICATE }
    public record Claim(String id,String role,IntelligenceValue assertion,List<EvidenceCatalog.Ref> labelEvidence){
        public Claim{Objects.requireNonNull(id);Objects.requireNonNull(role);Objects.requireNonNull(assertion);labelEvidence=List.copyOf(labelEvidence);}
    }
    public record Scope(int page,DocumentKind kind,String basis,List<EvidenceCatalog.Ref> evidenceRefs,List<Claim> fields){
        public Scope{evidenceRefs=List.copyOf(evidenceRefs);fields=List.copyOf(fields);}
    }
    public record Origin(int page,int tableIndex,int rowIndex){}
    /** Roles with repeat observations (e.g. a repeated record identifier)
     * keep all original source assertions; no value is copied to another page. */
    public record Record(String id,RecordKind kind,List<Origin> origins,Map<String,List<Claim>> roles,
                         boolean complete,List<String> unresolvedRoles,List<EvidenceCatalog.Ref> evidenceRefs){
        public Record{
            origins=List.copyOf(origins);var copy=new LinkedHashMap<String,List<Claim>>();
            roles.forEach((k,v)->copy.put(k,List.copyOf(v)));roles=Collections.unmodifiableMap(copy);
            unresolvedRoles=List.copyOf(unresolvedRoles);evidenceRefs=List.copyOf(evidenceRefs);
        }
    }
    /** A reference relationship or duplicate-review candidate, not a decision
     * about fraud, coverage, reimbursement entitlement or account ownership. */
    public record Link(LinkKind kind,int fromPage,int toPage,String basis,List<String> claimIds,List<EvidenceCatalog.Ref> evidenceRefs){
        public Link{claimIds=List.copyOf(claimIds);evidenceRefs=List.copyOf(evidenceRefs);}
    }
    public record Issue(int page,String code,String reason,List<EvidenceCatalog.Ref> evidenceRefs){
        public Issue{evidenceRefs=List.copyOf(evidenceRefs);}
    }

    private final SemanticDocumentResult source;
    private final List<Scope> scopes;
    private final List<Record> records;
    private final List<Link> links;
    private final List<Check> checks;
    private final List<Issue> issues;
    private BusinessDocumentResult(SemanticDocumentResult source,List<Scope> scopes,List<Record> records,List<Link> links,List<Check> checks,List<Issue> issues){
        this.source=source;this.scopes=List.copyOf(scopes);this.records=List.copyOf(records);this.links=List.copyOf(links);this.checks=List.copyOf(checks);this.issues=List.copyOf(issues);
    }
    /** @return underlying semantic projection and shared source evidence */
    public SemanticDocumentResult source(){return source;}
    /** @return per-page document kinds, observed field claims and classification evidence */
    public List<Scope> scopes(){return scopes;}
    /** @return logical business records with origins, role claims and unresolved roles */
    public List<Record> records(){return records;}
    /** @return source-grounded relationship or duplicate-review candidates */
    public List<Link> links(){return links;}
    /** @return exact financial reconciliation checks, including mismatches and unresolved operands */
    public List<Check> checks(){return checks;}
    /** @return unresolved or conflicting business evidence diagnostics */
    public List<Issue> issues(){return issues;}
    /** @return whether unresolved/conflicting evidence or a review-only candidate requires attention */
    public boolean requiresReview(){return source.requiresReview()||!issues.isEmpty()||records.stream().anyMatch(r->!r.complete())||
            scopes.stream().anyMatch(s->s.kind()==DocumentKind.UNRESOLVED||s.fields().stream().anyMatch(f->f.assertion().state()==IntelligenceValue.State.UNRESOLVED))||
            links.stream().anyMatch(l->l.kind()==LinkKind.POSSIBLE_DUPLICATE)||
            checks.stream().anyMatch(c->c.status()==Status.MISMATCH||c.status()==Status.INSUFFICIENT_EVIDENCE);}
    /**
     * Creates a business projection from an already recognised document.
     * @param document existing OCR document
     * @return evidence-first business result without another OCR pass
     */
    public static BusinessDocumentResult from(OcrDocument document){return from(Objects.requireNonNull(document).semanticIntelligence());}
    /**
     * Reuses the caller's semantic projection to interpret business records.
     * @param source semantic result sharing the original evidence catalog
     * @return business result
     */
    public static BusinessDocumentResult from(SemanticDocumentResult source){
        Objects.requireNonNull(source);
        var cat=source.projection().evidence();var scopes=new ArrayList<Scope>();var records=new ArrayList<Record>();var issues=new ArrayList<Issue>();
        var coverage=new ArrayList<BusinessDomainTables.Coverage>();
        for(var page:source.projection().legacyDocument().pages()){
            var scope=BusinessDomainFields.scope(page,cat,issues);
            if(scope.kind()!=DocumentKind.OTHER&&scope.kind()!=DocumentKind.UNRESOLVED){
                var fields=new ArrayList<>(scope.fields());
                for(var f:source.projection().fields())if(f.page()==page.number()&&f.value() instanceof IntelligenceValue.Unresolved&&
                    (BusinessDomainFields.IDS.contains(f.key())||BusinessDomainFields.MONEY.contains(f.key()))&&fields.stream().noneMatch(c->c.role().equals(f.key()))){
                    var label=source.associations().stream().filter(a->a.claimId().equals(f.id())).findFirst().map(SemanticDocumentResult.Association::labelEvidence).orElse(List.of());
                    fields.add(new Claim(cat.observationSetId()+"/business/"+page.number()+"/field/"+f.key(),f.key(),f.value(),label));
                }
                scope=new Scope(scope.page(),scope.kind(),scope.basis(),scope.evidenceRefs(),fields);
            }
            if(scope.kind()!=DocumentKind.OTHER&&scope.kind()!=DocumentKind.UNRESOLVED){
                var result=BusinessDomainTables.analyze(page,cat,scope,issues);
                records.addAll(result.records());coverage.addAll(result.coverage());
                if(!result.summaries().isEmpty()){
                    var fields=new ArrayList<>(scope.fields());fields.addAll(result.summaries());
                    scope=new Scope(scope.page(),scope.kind(),scope.basis(),scope.evidenceRefs(),fields);
                }
            }
            scopes.add(scope);
        }
        // Existing Phase 4 logical chains retain their proof and all original
        // observations; domain rows are not emitted a second time.
        BusinessDomainTables.inheritVerifiedRows(source,scopes,records);
        BusinessDomainTables.assembleLogical(source,scopes,records,issues);
        var links=BusinessPacketLinks.analyze(scopes,issues);
        var checks=BusinessReconciliation.analyze(scopes,records,coverage,links,issues,source);
        return new BusinessDocumentResult(source,scopes,records,links,checks,issues);
    }
    static List<EvidenceCatalog.Ref> proof(Collection<Claim> claims){
        var refs=new LinkedHashSet<EvidenceCatalog.Ref>();
        for(var c:claims){refs.addAll(c.labelEvidence());refs.addAll(c.assertion().evidenceRefs());}
        return List.copyOf(refs);
    }
    static Optional<Claim> unique(Scope scope,String role){
        var fields=scope.fields().stream().filter(f->f.role().equals(role)).toList();
        return fields.size()==1?Optional.of(fields.get(0)):Optional.empty();
    }
    static Optional<Claim> observed(Scope scope,String role){return unique(scope,role).filter(c->c.assertion() instanceof IntelligenceValue.Observed);}
    static String identity(Claim c){return ((IntelligenceValue.Observed)c.assertion()).normalized().orElseThrow().value();}
}
