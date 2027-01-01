package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.OcrEngine.Box;
import com.extractpdf4j.ocr.OcrImageOptions.Point;
import java.util.*;
import java.util.function.Consumer;

/** Separate versioned opt-in output; OcrDocumentJson v1 remains unchanged. */
public final class DocumentIntelligenceJson {
    private DocumentIntelligenceJson(){}
    public static String export(DocumentIntelligenceResult result){
        Objects.requireNonNull(result);
        var s=new StringBuilder("{\"schema\":\"extractpdf4j.document-intelligence\",\"schemaVersion\":1,\"mode\":\"OCR\",\"documentType\":");
        s.append(q(result.legacyDocument().documentType().name())).append(",\"coordinateSystem\":\"original rendered-page points, top-left\",\"confidenceMeaning\":\"raw engine scores, not calibrated probabilities\",\"observationSetId\":")
                .append(q(result.evidence().observationSetId())).append(",\"requiresReview\":").append(result.requiresReview());
        s.append(",\"pages\":");array(s,result.evidence().pages().values(),p->{
            s.append("{\"page\":").append(p.page()).append(",\"dpi\":").append(number(p.dpi())).append(",\"engine\":").append(q(p.engine())).append(",\"preparation\":");
            strings(s,p.preparation());s.append('}');
        });
        s.append(",\"evidence\":");array(s,result.evidence().entries().values(),e->{
            s.append("{\"id\":").append(q(e.ref().id())).append(",\"page\":").append(e.ref().page()).append(",\"tokenIndex\":").append(e.ref().tokenIndex())
                    .append(",\"rawText\":").append(q(e.rawText())).append(",\"sourceBox\":");box(s,e.sourceBox());
            s.append(",\"sourcePolygon\":");polygon(s,e.sourcePolygon());
            s.append(",\"analysisBox\":");box(s,e.analysisBox());
            s.append(",\"engine\":").append(q(e.engine())).append(",\"method\":").append(q(e.method()))
                    .append(",\"rawConfidence\":").append(number(e.confidence())).append(",\"confidenceScope\":").append(q(e.confidenceScope().name()))
                    .append(",\"granularity\":").append(q(e.granularity().name())).append(",\"status\":").append(q(e.status().name()))
                    .append(",\"reason\":").append(q(e.reason())).append(",\"engineObservations\":");
            array(s,e.alternatives(),a->s.append("{\"engine\":").append(q(a.engine())).append(",\"text\":").append(q(a.text()))
                    .append(",\"rawConfidence\":").append(number(a.confidence())).append(",\"confidenceScope\":")
                    .append(q(a.confidenceScope()==null?null:a.confidenceScope().name())).append(",\"psm\":").append(a.psm()).append('}'));
            s.append('}');
        });
        s.append(",\"evidenceIssues\":");array(s,result.evidence().issues(),i->s.append("{\"page\":").append(i.page()).append(",\"tokenIndex\":")
                .append(i.tokenIndex()).append(",\"reason\":").append(q(i.reason())).append('}'));
        s.append(",\"graph\":{\"nodes\":");array(s,result.graph().nodes().values(),n->{
            s.append("{\"id\":").append(q(n.id())).append(",\"kind\":").append(q(n.kind().name())).append(",\"page\":").append(n.page()).append(",\"sourceBox\":");
            box(s,n.sourceBox());s.append(",\"evidenceRefs\":");refs(s,n.evidenceRefs());s.append(",\"attributes\":{");
            boolean first=true;for(var a:new TreeMap<>(n.attributes()).entrySet()){
                if(!first)s.append(',');first=false;s.append(q(a.getKey())).append(':').append(q(a.getValue()));
            }s.append("}}");
        });
        s.append(",\"edges\":");array(s,result.graph().edges(),e->s.append("{\"from\":").append(q(e.from())).append(",\"to\":").append(q(e.to()))
                .append(",\"relation\":").append(q(e.relation().name())).append('}'));
        s.append(",\"issues\":");array(s,result.graph().issues(),i->s.append("{\"nodeId\":").append(q(i.nodeId())).append(",\"reason\":").append(q(i.reason())).append('}'));
        s.append("},\"fields\":");array(s,result.fields(),f->{
            s.append("{\"id\":").append(q(f.id())).append(",\"page\":").append(f.page()).append(",\"key\":").append(q(f.key()))
                    .append(",\"label\":").append(q(f.label())).append(",\"assertion\":");value(s,f.value());s.append('}');
        });
        s.append(",\"cells\":");array(s,result.cells(),c->{
            s.append("{\"id\":").append(q(c.id())).append(",\"page\":").append(c.page()).append(",\"tableIndex\":").append(c.tableIndex())
                    .append(",\"row\":").append(c.row()).append(",\"column\":").append(c.column()).append(",\"rowSpan\":").append(c.rowSpan())
                    .append(",\"columnSpan\":").append(c.columnSpan()).append(",\"assertion\":");value(s,c.value());s.append('}');
        });
        s.append(",\"records\":");array(s,result.records(),r->{
            s.append("{\"id\":").append(q(r.id())).append(",\"page\":").append(r.page()).append(",\"kind\":").append(q(r.kind().name()))
                    .append(",\"tableIndex\":").append(r.tableIndex()).append(",\"rowIndex\":").append(r.rowIndex()).append(",\"complete\":").append(r.complete()).append(",\"values\":{");
            boolean first=true;for(var x:r.values().entrySet()){
                if(!first)s.append(',');first=false;s.append(q(x.getKey())).append(':');value(s,x.getValue());
            }s.append("}}");
        });
        return s.append('}').toString();
    }
    /** Additive semantic export. The same strict v1 projection remains readable
     * by existing evaluators; new interpretation and derived diagnostics are
     * a separate extension and never counted as observed values. */
    public static String export(SemanticDocumentResult result){
        Objects.requireNonNull(result);
        String base=export(result.projection());var s=new StringBuilder(base.substring(0,base.length()-1));
        s.append(",\"semantic\":{\"schemaVersion\":1,\"requiresReview\":").append(result.requiresReview());
        s.append(",\"confidenceMeaning\":\"heuristic support scores, not calibrated probabilities\",\"associations\":");
        array(s,result.associations(),a->{
            s.append("{\"claimId\":").append(q(a.claimId())).append(",\"verified\":").append(a.verified())
                .append(",\"heuristicSupport\":").append(a.heuristicSupport()).append(",\"labelEvidence\":");
            refs(s,a.labelEvidence());s.append(",\"valueEvidence\":");refs(s,a.valueEvidence());
            s.append(",\"reasons\":");strings(s,a.reasons());s.append('}');
        });
        s.append(",\"recordContinuations\":");array(s,result.recordContinuations(),x->{
            s.append("{\"fromRecordId\":").append(q(x.fromRecordId())).append(",\"toRecordId\":").append(q(x.toRecordId()))
                .append(",\"verified\":").append(x.verified()).append(",\"complete\":").append(x.complete()).append(",\"reason\":").append(q(x.reason()))
                .append(",\"observedRoleClaimIds\":{");
            boolean first=true;for(var e:x.observedRoleClaimIds().entrySet()){if(!first)s.append(',');first=false;s.append(q(e.getKey())).append(':');strings(s,e.getValue());}
            s.append("},\"unresolvedRoles\":");strings(s,x.unresolvedRoles());s.append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"logicalRecords\":");array(s,result.logicalRecords(),x->{
            s.append("{\"fragmentIds\":");strings(s,x.fragmentIds());s.append(",\"complete\":").append(x.complete())
                .append(",\"observedRoleClaimIds\":{");boolean first=true;
            for(var e:x.observedRoleClaimIds().entrySet()){if(!first)s.append(',');first=false;s.append(q(e.getKey())).append(':');strings(s,e.getValue());}
            s.append("},\"unresolvedRoles\":");strings(s,x.unresolvedRoles());s.append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"openSchemaAttributes\":");array(s,result.openSchemaAttributes(),x->{
            s.append("{\"id\":").append(q(x.id())).append(",\"page\":").append(x.page()).append(",\"label\":");value(s,x.label());
            s.append(",\"value\":");value(s,x.value());s.append('}');
        });
        s.append(",\"confidenceAssessments\":");array(s,result.confidenceAssessments(),x->{
            s.append("{\"subjectId\":").append(q(x.subjectId())).append(",\"dimension\":").append(q(x.dimension().name()))
                .append(",\"support\":").append(q(x.support().name())).append(",\"minimumRawOcrConfidence\":")
                .append(x.minimumRawOcrConfidence()==null?"null":number(x.minimumRawOcrConfidence()))
                .append(",\"heuristicAssociationSupport\":").append(x.heuristicAssociationSupport()==null?"null":x.heuristicAssociationSupport().toString())
                .append(",\"basis\":").append(q(x.basis())).append(",\"evidenceRefs\":");
            refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"sections\":");array(s,result.sections(),x->{
            s.append("{\"id\":").append(q(x.id())).append(",\"page\":").append(x.page()).append(",\"observedHeading\":").append(q(x.observedHeading()))
                .append(",\"kind\":").append(q(x.kind())).append(",\"sourceBox\":");box(s,x.sourceBox());s.append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"contexts\":");array(s,result.contexts(),x->{
            s.append("{\"page\":").append(x.page()).append(",\"legacyType\":").append(q(x.legacyType().name())).append(",\"semanticType\":").append(q(x.semanticType().name()))
                .append(",\"basis\":").append(q(x.basis())).append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"reconciliations\":");array(s,result.reconciliations(),c->financialCheck(s,c));
        return s.append("}}").toString();
    }
    /**
     * Exports the separate versioned business envelope (schema version 1).
     * The source contains the semantic projection, which retains the strict
     * observation catalog. The envelope adds scopes, records, links,
     * reconciliation checks and review issues without editing legacy JSON.
     * @param result business result to export
     * @return JSON with explicit value states and evidence references
     */
    public static String export(BusinessDocumentResult result){
        Objects.requireNonNull(result);
        var s=new StringBuilder("{\"schemaVersion\":1,\"source\":").append(export(result.source()));
        s.append(",\"requiresReview\":").append(result.requiresReview()).append(",\"confidenceMeaning\":\"raw observation confidence, not calibrated business accuracy\",\"scopes\":");
        array(s,result.scopes(),x->{
            s.append("{\"page\":").append(x.page()).append(",\"kind\":").append(q(x.kind().name())).append(",\"basis\":").append(q(x.basis())).append(",\"evidenceRefs\":");
            refs(s,x.evidenceRefs());s.append(",\"fields\":");array(s,x.fields(),c->businessClaim(s,c));s.append('}');
        });
        s.append(",\"records\":");array(s,result.records(),x->{
            s.append("{\"id\":").append(q(x.id())).append(",\"kind\":").append(q(x.kind().name())).append(",\"complete\":").append(x.complete()).append(",\"origins\":");
            array(s,x.origins(),o->s.append("{\"page\":").append(o.page()).append(",\"tableIndex\":").append(o.tableIndex()).append(",\"rowIndex\":").append(o.rowIndex()).append('}'));
            s.append(",\"roles\":{");boolean first=true;
            for(var e:x.roles().entrySet()){if(!first)s.append(',');first=false;s.append(q(e.getKey())).append(':');array(s,e.getValue(),c->businessClaim(s,c));}
            s.append("},\"unresolvedRoles\":");strings(s,x.unresolvedRoles());s.append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"links\":");array(s,result.links(),x->{
            s.append("{\"kind\":").append(q(x.kind().name())).append(",\"fromPage\":").append(x.fromPage()).append(",\"toPage\":").append(x.toPage())
                .append(",\"basis\":").append(q(x.basis())).append(",\"claimIds\":");strings(s,x.claimIds());s.append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        s.append(",\"checks\":");array(s,result.checks(),c->financialCheck(s,c));
        s.append(",\"issues\":");array(s,result.issues(),x->{
            s.append("{\"page\":").append(x.page()).append(",\"code\":").append(q(x.code())).append(",\"reason\":").append(q(x.reason())).append(",\"evidenceRefs\":");refs(s,x.evidenceRefs());s.append('}');
        });
        return s.append('}').toString();
    }
    private static void businessClaim(StringBuilder s,BusinessDocumentResult.Claim c){
        s.append("{\"id\":").append(q(c.id())).append(",\"role\":").append(q(c.role())).append(",\"assertion\":");value(s,c.assertion());
        s.append(",\"labelEvidence\":");refs(s,c.labelEvidence());s.append('}');
    }
    private static void financialCheck(StringBuilder s,SemanticFinancialReconciliation.Check c){
            s.append("{\"id\":").append(q(c.id())).append(",\"page\":").append(c.page()).append(",\"status\":").append(q(c.status().name()))
                .append(",\"operation\":").append(q(c.operation().name())).append(",\"formula\":").append(q(c.formula())).append(",\"reason\":").append(q(c.reason()))
                .append(",\"inputs\":");array(s,c.inputs(),i->financialInput(s,i));s.append(",\"target\":");
            if(c.target()==null)s.append("null");else financialInput(s,c.target());
            s.append(",\"derived\":");
            if(c.derived().isEmpty())s.append("null");else{
                var d=c.derived().orElseThrow();
                s.append("{\"state\":").append(q(d.state())).append(",\"method\":").append(q(d.method())).append(",\"value\":").append(q(d.value().toPlainString())).append(",\"currency\":").append(q(d.currency())).append(",\"evidenceRefs\":");
                refs(s,d.evidenceRefs());s.append(",\"inputs\":");array(s,d.inputs(),i->financialInput(s,i));s.append('}');
            }
            s.append(",\"difference\":").append(q(c.difference().map(java.math.BigDecimal::toPlainString).orElse(null))).append(",\"evidenceRefs\":");refs(s,c.evidenceRefs());s.append('}');
    }
    private static void financialInput(StringBuilder s,SemanticFinancialReconciliation.Input i){
        s.append("{\"claimId\":").append(q(i.claimId())).append(",\"role\":").append(q(i.role())).append(",\"assertion\":");value(s,i.assertion());s.append('}');
    }
    /** Serialize an explicitly calculated value separately, never replacing a source assertion. */
    public static String exportValue(IntelligenceValue assertion){
        var s=new StringBuilder();value(s,Objects.requireNonNull(assertion));return s.toString();
    }
    private static void value(StringBuilder s,IntelligenceValue v){
        s.append("{\"state\":").append(q(v.state().name())).append(",\"method\":").append(q(v.method())).append(",\"evidenceRefs\":");
        refs(s,v.evidenceRefs());
        s.append(",\"normalized\":");
        if(v.normalized().isEmpty())s.append("null");
        else{
            var n=v.normalized().orElseThrow();s.append("{\"type\":").append(q(n.type().name())).append(",\"value\":").append(q(n.value()))
                    .append(",\"currency\":").append(q(n.currency())).append('}');
        }
        if(v instanceof IntelligenceValue.Observed o){
            s.append(",\"page\":").append(o.page()).append(",\"sourceBox\":");box(s,o.sourceBox());
            s.append(",\"observedText\":").append(q(o.observedText())).append(",\"minimumRawConfidence\":").append(number(o.minimumRawConfidence()))
                    .append(",\"sourcePieces\":");
            array(s,o.pieces(),p->s.append("{\"ref\":").append(q(p.ref().id())).append(",\"startInclusive\":")
                    .append(p.startInclusive()).append(",\"endExclusive\":").append(p.endExclusive()).append('}'));
        }else if(v instanceof IntelligenceValue.Unresolved u){
            s.append(",\"reason\":").append(q(u.reason().name())).append(",\"candidateNotAsserted\":").append(q(u.candidate().orElse(null)));
        }else if(v instanceof IntelligenceValue.Derived d){
            s.append(",\"operation\":").append(q(d.operation().name())).append(",\"minimumRawConfidence\":").append(number(d.minimumRawConfidence()))
                    .append(",\"inputs\":");array(s,d.inputs(),i->value(s,i));
            // Deliberately no sourceBox or page of a derived result. Inputs
            // carry their own pages and source text/boxes.
        }
        s.append('}');
    }
    private static void refs(StringBuilder s,Collection<EvidenceCatalog.Ref> list){array(s,list,r->s.append(q(r.id())));}
    private static void strings(StringBuilder s,Collection<String> list){array(s,list,x->s.append(q(x)));}
    private static <T> void array(StringBuilder s,Collection<T> values,Consumer<T> emit){
        s.append('[');boolean first=true;for(T x:values){if(!first)s.append(',');first=false;emit.accept(x);}s.append(']');
    }
    private static void box(StringBuilder s,Box b){
        if(b==null){s.append("null");return;}s.append('[').append(number(b.x())).append(',').append(number(b.y())).append(',')
                .append(number(b.width())).append(',').append(number(b.height())).append(']');
    }
    private static void polygon(StringBuilder s,List<Point> p){
        array(s,p,x->s.append('[').append(number(x.x())).append(',').append(number(x.y())).append(']'));
    }
    private static String number(double v){return Double.isFinite(v)?Double.toString(v):"null";}
    private static String q(String v){
        if(v==null)return "null";var s=new StringBuilder("\"");
        for(int i=0;i<v.length();i++){
            char c=v.charAt(i);
            switch(c){
                case '"' -> s.append("\\\"");
                case '\\' -> s.append("\\\\");
                case '\n' -> s.append("\\n");
                case '\r' -> s.append("\\r");
                case '\t' -> s.append("\\t");
                default -> {if(c<32||Character.isSurrogate(c))s.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else s.append(c);}
            }
        }
        return s.append('"').toString();
    }
}
