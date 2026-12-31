package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;

/** Explicit cross-page fragments, linked without creating or copying a value.
 * A link refers to existing observed role claim IDs on their original pages.
 * Only adjacent boundary rows with a unique exact record identifier, matching
 * document identity, verified repeated schema and explicit record cue qualify.
 */
public final class SemanticRecordContinuation {
    private SemanticRecordContinuation(){}
    public record Link(String fromRecordId,String toRecordId,boolean verified,boolean complete,
                       Map<String,List<String>> observedRoleClaimIds,List<String> unresolvedRoles,
                       List<EvidenceCatalog.Ref> evidenceRefs,String reason){
        public Link{
            var copy=new LinkedHashMap<String,List<String>>();
            observedRoleClaimIds.forEach((k,v)->copy.put(k,List.copyOf(v)));
            observedRoleClaimIds=Collections.unmodifiableMap(copy);
            unresolvedRoles=List.copyOf(unresolvedRoles);evidenceRefs=List.copyOf(evidenceRefs);
        }
    }
    static List<Link> analyze(DocumentIntelligenceResult result,Map<Integer,List<SemanticTables.Model>> models){
        var out=new ArrayList<Link>();var pages=result.legacyDocument().pages();
        for(int i=1;i<pages.size();i++){
            var a=pages.get(i-1);var b=pages.get(i);
            if(b.number()!=a.number()+1||SpatialSemanticAssociations.provisional(a)||SpatialSemanticAssociations.provisional(b)||
                    !SemanticDocumentResult.sameIdentity(result.fields(),a.number(),b.number()))continue;
            var ma=models.getOrDefault(a.number(),List.of());var mb=models.getOrDefault(b.number(),List.of());
            if(ma.size()!=1||mb.size()!=1||a.evidence().layout().tables().size()!=1||b.evidence().layout().tables().size()!=1)continue;
            var first=ma.get(0);var second=mb.get(0);
            if(first.kind()!=second.kind()||!compatible(first,second))continue;
            var cue=cue(result.evidence(),b);if(cue.isEmpty())continue;
            var ra=result.records().stream().filter(r->r.page()==a.number()&&r.tableIndex()==first.index()).toList();
            var rb=result.records().stream().filter(r->r.page()==b.number()&&r.tableIndex()==second.index()).toList();
            var left=ra.stream().filter(r->r.rowIndex()==first.grid().rows()-1).toList();
            var right=rb.stream().filter(r->r.rowIndex()==second.firstDataRow()).toList();
            if(left.size()!=1||right.size()!=1)continue;
            var x=left.get(0);var y=right.get(0);String ref=reference(x);
            if(ref==null||!ref.equals(reference(y))||ra.stream().filter(r->ref.equals(reference(r))).count()!=1||
                    rb.stream().filter(r->ref.equals(reference(r))).count()!=1||x.complete()&&y.complete())continue;
            var evidence=new LinkedHashSet<EvidenceCatalog.Ref>(cue);
            // Include exact document identity and observed header references.
            for(var f:result.fields())if(f.page()==a.number()&&f.value() instanceof IntelligenceValue.Observed&&
                    Set.of("invoice_number","receipt_number","claim_number","account_number","specimen_identifier","policy_number").contains(f.key()))
                for(var g:result.fields())if(g.page()==b.number()&&g.key().equals(f.key())&&g.value() instanceof IntelligenceValue.Observed&&
                        g.value().normalized().equals(f.value().normalized())){
                    evidence.addAll(f.value().evidenceRefs());evidence.addAll(g.value().evidenceRefs());
                }
            for(var model:List.of(first,second))for(var header:model.headers().values())for(int token:header.source().tokenIndices())
                result.evidence().get(header.page(),token).ifPresent(e->evidence.add(e.ref()));
            var roles=new TreeSet<String>();roles.addAll(x.values().keySet());roles.addAll(y.values().keySet());
            var observed=new LinkedHashMap<String,List<String>>();var missing=new ArrayList<String>();
            boolean conflict=false,leftOnly=false,rightOnly=false;
            for(String role:roles){
                var v=x.values().get(role);var w=y.values().get(role);
                boolean vo=v instanceof IntelligenceValue.Observed,wo=w instanceof IntelligenceValue.Observed;
                if(v!=null)evidence.addAll(v.evidenceRefs());if(w!=null)evidence.addAll(w.evidenceRefs());
                if(vo&&wo&&!v.normalized().equals(w.normalized())){conflict=true;continue;}
                // A conflicting unresolved candidate is not silently overwritten.
                if(vo&&w instanceof IntelligenceValue.Unresolved u&&u.candidate().isPresent()&&
                        !((IntelligenceValue.Observed)v).observedText().equals(u.candidate().get())){conflict=true;continue;}
                if(wo&&v instanceof IntelligenceValue.Unresolved u&&u.candidate().isPresent()&&
                        !((IntelligenceValue.Observed)w).observedText().equals(u.candidate().get())){conflict=true;continue;}
                var ids=new ArrayList<String>();
                if(vo)ids.add(x.id()+"/value/"+role);if(wo)ids.add(y.id()+"/value/"+role);
                if(ids.isEmpty())missing.add(role);else observed.put(role,ids);
                if(!role.equals("record_reference")){leftOnly|=vo&&!wo;rightOnly|=wo&&!vo;}
            }
            boolean verified=!conflict&&leftOnly&&rightOnly;
            out.add(new Link(x.id(),y.id(),verified,verified&&missing.isEmpty(),verified?observed:Map.of(),
                    verified?missing:List.copyOf(roles),List.copyOf(evidence),verified?
                    "Explicit matching document/record identifiers, repeated schema, continuation cue and complementary observed roles":
                    "Conflicting or non-complementary fragments; no assembled record asserted"));
        }
        return List.copyOf(out);
    }
    private static String reference(DocumentIntelligenceResult.RecordClaim r){
        var v=r.values().get("record_reference");
        return v instanceof IntelligenceValue.Observed o&&SemanticTables.referenceLiteral(o.observedText())?o.observedText():null;
    }
    private static boolean compatible(SemanticTables.Model a,SemanticTables.Model b){
        if(a.firstDataRow()!=1||b.firstDataRow()!=1||a.headers().size()!=b.headers().size()||
                a.grid().columns()!=b.grid().columns()||a.headers().values().stream().noneMatch(h->h.role().equals("record_reference")))return false;
        var x=a.grid().box();var y=b.grid().box();
        if(Math.abs(x.width()-y.width())>.15*Math.max(x.width(),y.width())||Math.abs(x.x()-y.x())>.08*Math.max(x.width(),y.width()))return false;
        for(var h:a.headers().entrySet()){
            var j=b.headers().get(h.getKey());if(j==null||!j.role().equals(h.getValue().role()))return false;
            if(Math.abs((SemanticTables.cx(h.getValue().source().box())-x.x())/x.width()-
                    (SemanticTables.cx(j.source().box())-y.x())/y.width())>.08)return false;
        }
        return true;
    }
    private static List<EvidenceCatalog.Ref> cue(EvidenceCatalog cat,OcrDocument.Page page){
        for(var block:page.evidence().layout().blocks())if(block.kind()==OcrLayout.Kind.TEXT&&
                Set.of("record continued","line item continued","transaction continued","claim line continued").contains(SemanticTables.norm(block.text()))){
            var v=IntelligenceValue.resolve(cat,page.number(),block.tokenIndices(),block.box(),block.text(),"semantic_record_continuation_cue",ValueNormalization.Type.TEXT,false);
            if(v instanceof IntelligenceValue.Observed)return v.evidenceRefs();
        }
        return List.of();
    }
}
