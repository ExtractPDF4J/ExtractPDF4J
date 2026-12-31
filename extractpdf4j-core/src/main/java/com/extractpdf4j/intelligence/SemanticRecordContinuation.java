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
            if(ma.isEmpty()||mb.isEmpty())continue;
            // Only the final verified table on the preceding page and the
            // initial verified table on the next page may have adjacent rows.
            var first=ma.get(ma.size()-1);var second=mb.get(0);
            if(first.index()!=a.evidence().layout().tables().size()-1||second.index()!=0)continue;
            if(first.kind()!=second.kind()||!compatible(first,second))continue;
            var cue=cue(result.evidence(),b);if(cue.isEmpty())continue;
            var ra=result.records().stream().filter(r->r.page()==a.number()&&r.tableIndex()==first.index()).toList();
            var rb=result.records().stream().filter(r->r.page()==b.number()&&r.tableIndex()==second.index()).toList();
            var left=ra.stream().filter(r->r.rowIndex()==first.grid().rows()-1).toList();
            var right=rb.stream().filter(r->r.rowIndex()==second.firstDataRow()).toList();
            if(left.size()!=1||right.size()!=1)continue;
            var x=left.get(0);var y=right.get(0);String ref=reference(x);
            boolean referenceColumn=first.headers().values().stream().anyMatch(h->h.role().equals("record_reference"));
            if(x.complete()||y.complete())continue;
            if(referenceColumn&&(ref==null||!ref.equals(reference(y))||ra.stream().filter(r->ref.equals(reference(r))).count()!=1||
                    rb.stream().filter(r->ref.equals(reference(r))).count()!=1))continue;
            // If the schema has no identifier column, only explicitly marked
            // continuations of two unique incomplete boundary fragments qualify.
            if(!referenceColumn&&(ref!=null||reference(y)!=null||first.grid().kind()!=OcrLayout.Kind.RULED_TABLE||second.grid().kind()!=OcrLayout.Kind.RULED_TABLE))continue;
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
                    (referenceColumn?"Explicit matching document/record identifiers":"Matching document identity and uniquely complementary boundary fragments")+", repeated schema, explicit continuation cue and complementary observed roles":
                    "Conflicting or non-complementary fragments; no assembled record asserted"));
        }
        return List.copyOf(out);
    }
    /** Logical record assembled only from original observed claim IDs;
     * all source pages remain explicit and no page-local records are replaced. */
    public record LogicalRecord(List<String> fragmentIds,Map<String,List<String>> observedRoleClaimIds,
                                List<String> unresolvedRoles,boolean complete,List<EvidenceCatalog.Ref> evidenceRefs){
        public LogicalRecord{
            fragmentIds=List.copyOf(fragmentIds);var copy=new LinkedHashMap<String,List<String>>();
            observedRoleClaimIds.forEach((k,v)->copy.put(k,List.copyOf(v)));observedRoleClaimIds=Collections.unmodifiableMap(copy);
            unresolvedRoles=List.copyOf(unresolvedRoles);evidenceRefs=List.copyOf(evidenceRefs);
        }
    }
    static List<LogicalRecord> logicalRecords(DocumentIntelligenceResult p,List<Link> links){
        var byId=new HashMap<String,DocumentIntelligenceResult.RecordClaim>();
        p.records().forEach(r->byId.put(r.id(),r));var next=new LinkedHashMap<String,Link>();var incoming=new HashMap<String,Integer>();
        for(var l:links)if(l.verified()){
            if(next.putIfAbsent(l.fromRecordId(),l)!=null)return List.of();
            incoming.merge(l.toRecordId(),1,Integer::sum);
        }
        if(incoming.values().stream().anyMatch(n->n!=1))return List.of();
        var out=new ArrayList<LogicalRecord>();
        for(var start:next.keySet())if(!incoming.containsKey(start)){
            var fragments=new ArrayList<String>();var evidence=new LinkedHashSet<EvidenceCatalog.Ref>();String cursor=start;
            while(cursor!=null&&fragments.size()<64&&!fragments.contains(cursor)){
                fragments.add(cursor);var link=next.get(cursor);
                if(link==null){cursor=null;break;}evidence.addAll(link.evidenceRefs());cursor=link.toRecordId();
            }
            if(cursor!=null||fragments.size()<2)continue;
            var roles=new TreeSet<String>();var values=new LinkedHashMap<String,List<String>>();var normalized=new HashMap<String,ValueNormalization.Normalized>();
            boolean conflict=false;for(String id:fragments){
                var r=byId.get(id);if(r==null){conflict=true;break;}
                for(var e:r.values().entrySet()){
                    String role=e.getKey();roles.add(role);var v=e.getValue();evidence.addAll(v.evidenceRefs());
                    if(v instanceof IntelligenceValue.Observed){
                        var n=v.normalized().orElseThrow();var prior=normalized.putIfAbsent(role,n);
                        if(prior!=null&&!prior.equals(n))conflict=true;
                        values.computeIfAbsent(role,k->new ArrayList<>()).add(id+"/value/"+role);
                    }
                }
            }
            if(conflict)continue;roles.removeAll(values.keySet());out.add(new LogicalRecord(fragments,values,List.copyOf(roles),roles.isEmpty(),List.copyOf(evidence)));
        }
        return List.copyOf(out);
    }
    private static String reference(DocumentIntelligenceResult.RecordClaim r){
        var v=r.values().get("record_reference");
        return v instanceof IntelligenceValue.Observed o&&SemanticTables.referenceLiteral(o.observedText())?o.observedText():null;
    }
    private static boolean compatible(SemanticTables.Model a,SemanticTables.Model b){
        if(a.firstDataRow()!=1||b.firstDataRow()!=1||a.headers().size()!=b.headers().size()||
                a.grid().columns()!=b.grid().columns())return false;
        var x=a.grid().box();var y=b.grid().box();
        if(Math.abs(x.width()-y.width())>.15*Math.max(x.width(),y.width())||Math.abs(x.x()-y.x())>.08*Math.max(x.width(),y.width()))return false;
        for(var h:a.headers().entrySet()){
            var j=b.headers().get(h.getKey());if(j==null||!j.role().equals(h.getValue().role()))return false;
            if(Math.abs((SemanticTables.cx(h.getValue().source().box())-x.x())/x.width()-
                    (SemanticTables.cx(j.source().box())-y.x())/y.width())>.08)return false;
        }
        return true;
    }
    static boolean hasCue(EvidenceCatalog cat,OcrDocument.Page page){return !cue(cat,page).isEmpty();}
    private static List<EvidenceCatalog.Ref> cue(EvidenceCatalog cat,OcrDocument.Page page){
        for(var block:page.evidence().layout().blocks())if(block.kind()==OcrLayout.Kind.TEXT&&
                Set.of("record continued","line item continued","transaction continued","claim line continued").contains(SemanticTables.norm(block.text()))){
            var v=IntelligenceValue.resolve(cat,page.number(),block.tokenIndices(),block.box(),block.text(),"semantic_record_continuation_cue",ValueNormalization.Type.TEXT,false);
            if(v instanceof IntelligenceValue.Observed)return v.evidenceRefs();
        }
        return List.of();
    }
}
