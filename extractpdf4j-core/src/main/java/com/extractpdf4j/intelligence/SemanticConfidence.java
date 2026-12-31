package com.extractpdf4j.intelligence;

import java.util.*;
import static com.extractpdf4j.intelligence.DocumentGraph.*;

/** Separate evidence support dimensions, never calibrated probabilities. */
public final class SemanticConfidence {
    private SemanticConfidence(){}
    public enum Dimension { OCR_RECOGNITION, SPATIAL_RECONSTRUCTION, ENTITY_CLASSIFICATION,
        LABEL_VALUE_ASSOCIATION, RECORD_COMPLETENESS, CROSS_PAGE_RELATIONSHIP, SEMANTIC_INTERPRETATION }
    public enum Support { SUPPORTED, CANDIDATE, UNRESOLVED, NOT_APPLICABLE }
    public record Assessment(String subjectId,Dimension dimension,Support support,List<EvidenceCatalog.Ref> evidenceRefs,
                             Double minimumRawOcrConfidence,Integer heuristicAssociationSupport,String basis) {
        public Assessment {
            Objects.requireNonNull(subjectId);Objects.requireNonNull(dimension);Objects.requireNonNull(support);
            Objects.requireNonNull(basis);evidenceRefs=List.copyOf(evidenceRefs);
            if(minimumRawOcrConfidence!=null&&(dimension!=Dimension.OCR_RECOGNITION||!Double.isFinite(minimumRawOcrConfidence)))
                throw new IllegalArgumentException("Raw OCR confidence belongs only to recognition");
            if(heuristicAssociationSupport!=null&&(dimension!=Dimension.LABEL_VALUE_ASSOCIATION||
                    heuristicAssociationSupport<0||heuristicAssociationSupport>100))
                throw new IllegalArgumentException("Heuristic score belongs only to association");
        }
    }
    static List<Assessment> assess(SemanticDocumentResult result){
        var out=new ArrayList<Assessment>();var p=result.projection();var graph=p.graph();
        var associations=new HashMap<String,SemanticDocumentResult.Association>();
        result.associations().forEach(a->associations.put(a.claimId(),a));
        for(var f:p.fields()){
            assessValue(out,p.evidence(),f.id(),f.value());
            var a=associations.get(f.id());boolean verified=a!=null&&a.verified();
            var refs=new LinkedHashSet<>(f.value().evidenceRefs());if(a!=null){refs.addAll(a.labelEvidence());refs.addAll(a.valueEvidence());}
            out.add(new Assessment(f.id(),Dimension.LABEL_VALUE_ASSOCIATION,verified?Support.SUPPORTED:Support.UNRESOLVED,
                    List.copyOf(refs),null,a==null?null:a.heuristicSupport(),a==null?"No independently verified Phase 4 association":String.join("; ",a.reasons())));
            out.add(plain(f.id(),Dimension.SPATIAL_RECONSTRUCTION,verified?Support.SUPPORTED:Support.UNRESOLVED,List.copyOf(refs),
                    "Field spatial support depends on a verified label/value relation"));
            out.add(plain(f.id(),Dimension.SEMANTIC_INTERPRETATION,f.value() instanceof IntelligenceValue.Observed?
                    (verified?Support.SUPPORTED:Support.CANDIDATE):Support.UNRESOLVED,f.value().evidenceRefs(),
                    "Field role is limited to the observed label and literal"));
        }
        for(var c:p.cells()){
            assessValue(out,p.evidence(),c.id(),c.value());
            out.add(plain(c.id(),Dimension.SPATIAL_RECONSTRUCTION,c.value() instanceof IntelligenceValue.Observed?Support.SUPPORTED:Support.UNRESOLVED,
                    c.value().evidenceRefs(),"Source ownership and cell geometry, not calibrated structural accuracy"));
        }
        for(var r:p.records()){
            var refs=r.values().values().stream().flatMap(v->v.evidenceRefs().stream()).distinct().toList();
            long observed=r.values().values().stream().filter(v->v.state()==IntelligenceValue.State.OBSERVED).count();
            out.add(plain(r.id(),Dimension.RECORD_COMPLETENESS,r.complete()?Support.SUPPORTED:Support.UNRESOLVED,refs,
                    observed+"/"+r.values().size()+" proposed roles observed, not ground-truth completeness"));
            for(var entry:r.values().entrySet()){
                var v=entry.getValue();String id=r.id()+"/value/"+entry.getKey();
                assessValue(out,p.evidence(),id,v);
                boolean verifiedRole=v instanceof IntelligenceValue.Observed&&v.method().startsWith("semantic_verified_header");
                out.add(plain(id,Dimension.SEMANTIC_INTERPRETATION,v instanceof IntelligenceValue.Observed?
                        (verifiedRole?Support.SUPPORTED:Support.CANDIDATE):Support.UNRESOLVED,v.evidenceRefs(),
                        v.method().equals("semantic_date_literal_order_unresolved")?"Observed date literal; calendar order unresolved":"Role and literal are separate from inferred domain meaning"));
            }
        }
        for(var n:graph.nodes().values())if(n.kind()==Kind.ENTITY)
            out.add(plain(n.id(),Dimension.ENTITY_CLASSIFICATION,Support.CANDIDATE,n.evidenceRefs(),"Format candidate only; identity/role not established"));
        for(var c:result.contexts())out.add(plain(DocumentGraph.pageId(p.evidence(),c.page()),Dimension.SEMANTIC_INTERPRETATION,
                c.evidenceRefs().isEmpty()?Support.UNRESOLVED:Support.CANDIDATE,c.evidenceRefs(),c.basis()));
        for(var edge:graph.edges())if(edge.relation()==Relation.CONTINUES_TABLE||edge.relation()==Relation.POSSIBLE_CONTINUATION){
            var a=graph.nodes().get(edge.from());var b=graph.nodes().get(edge.to());
            var refs=new LinkedHashSet<>(a.evidenceRefs());refs.addAll(b.evidenceRefs());
            if(edge.relation()==Relation.CONTINUES_TABLE){
                var keys=Set.of("invoice_number","receipt_number","claim_number","account_number","specimen_identifier","policy_number");
                for(var f:p.fields())if(f.page()==a.page()&&keys.contains(f.key())&&f.value() instanceof IntelligenceValue.Observed){
                    var matches=p.fields().stream().filter(g->g.page()==b.page()&&g.key().equals(f.key())&&g.value() instanceof IntelligenceValue.Observed&&
                            g.value().normalized().equals(f.value().normalized())).toList();
                    if(matches.size()==1){refs.addAll(f.value().evidenceRefs());refs.addAll(matches.get(0).value().evidenceRefs());}
                }
                for(var page:p.legacyDocument().pages())if(page.number()==b.page())
                    for(var block:page.evidence().layout().blocks())if(block.kind()==com.extractpdf4j.ocr.OcrLayout.Kind.TEXT&&
                            Set.of("continued","continuation","continued from previous page","continued from prior page").contains(SemanticTables.norm(block.text()))){
                        var cue=IntelligenceValue.resolve(p.evidence(),page.number(),block.tokenIndices(),block.box(),block.text(),"semantic_continuation_cue",
                                ValueNormalization.Type.TEXT,SpatialSemanticAssociations.provisional(page));
                        if(cue instanceof IntelligenceValue.Observed)refs.addAll(cue.evidenceRefs());
                    }
            }
            out.add(plain(edge.from()+"->"+edge.to(),Dimension.CROSS_PAGE_RELATIONSHIP,
                    edge.relation()==Relation.CONTINUES_TABLE?Support.SUPPORTED:Support.UNRESOLVED,List.copyOf(refs),
                    "Verified continuation relates original pages; no copied values"));
        }
        for(var c:result.recordContinuations())out.add(plain(c.fromRecordId()+"->"+c.toRecordId(),Dimension.CROSS_PAGE_RELATIONSHIP,
                c.verified()?Support.SUPPORTED:Support.UNRESOLVED,c.evidenceRefs(),c.reason()));
        return List.copyOf(out);
    }
    private static Assessment plain(String id,Dimension dimension,Support support,List<EvidenceCatalog.Ref> refs,String reason){
        return new Assessment(id,dimension,support,refs,null,null,reason);
    }
    private static void assessValue(List<Assessment> out,EvidenceCatalog catalog,String id,IntelligenceValue v){
        var raw=v.evidenceRefs().stream().map(catalog::get).flatMap(Optional::stream).mapToDouble(EvidenceCatalog.Entry::confidence).min();
        boolean observed=v instanceof IntelligenceValue.Observed;
        out.add(new Assessment(id,Dimension.OCR_RECOGNITION,observed?Support.SUPPORTED:Support.UNRESOLVED,v.evidenceRefs(),
                raw.isPresent()?raw.getAsDouble():null,null,observed?"Immutable recognition; raw scope/alternatives retained":"No asserted value; raw score does not resolve uncertainty"));
    }
}
