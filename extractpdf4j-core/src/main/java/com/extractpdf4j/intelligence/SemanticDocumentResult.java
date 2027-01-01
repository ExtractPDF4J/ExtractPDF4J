package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;
import static com.extractpdf4j.intelligence.DocumentIntelligenceResult.*;
import static com.extractpdf4j.intelligence.DocumentGraph.*;

/**
 * Additive evidence-first semantic interpretation. Layout and legacy API outputs
 * are unchanged; each new assertion is derived from the same immutable
 * evidence catalog. Association scores are heuristic, not probabilities.
 */
public final class SemanticDocumentResult {
    public record Association(String claimId,List<EvidenceCatalog.Ref> labelEvidence,List<EvidenceCatalog.Ref> valueEvidence,
                              boolean verified,int heuristicSupport,List<String> reasons){
        public Association{labelEvidence=List.copyOf(labelEvidence);valueEvidence=List.copyOf(valueEvidence);reasons=List.copyOf(reasons);}
    }
    public record Section(String id,int page,String observedHeading,Box sourceBox,List<EvidenceCatalog.Ref> evidenceRefs,String kind){
        public Section{evidenceRefs=List.copyOf(evidenceRefs);}
    }
    public record Context(int page,OcrDocument.Type legacyType,OcrDocument.Type semanticType,String basis,List<EvidenceCatalog.Ref> evidenceRefs){
        public Context{evidenceRefs=List.copyOf(evidenceRefs);}
    }
    private final DocumentIntelligenceResult projection;
    private final List<Association> associations;
    private final List<Section> sections;
    private final List<Context> contexts;
    private final List<SemanticFinancialReconciliation.Check> reconciliations;
    private final List<SemanticConfidence.Assessment> confidenceAssessments;
    private final List<SemanticRecordContinuation.Link> recordContinuations;
    private final List<SemanticOpenSchema.Attribute> openSchemaAttributes;
    private SemanticDocumentResult(DocumentIntelligenceResult projection,List<Association> associations,List<Section> sections,
                                   List<Context> contexts,List<SemanticFinancialReconciliation.Check> reconciliations,List<SemanticRecordContinuation.Link> recordContinuations){
        this.projection=projection;this.associations=List.copyOf(associations);this.sections=List.copyOf(sections);
        this.contexts=List.copyOf(contexts);this.reconciliations=List.copyOf(reconciliations);
        this.recordContinuations=List.copyOf(recordContinuations);
        this.confidenceAssessments=SemanticConfidence.assess(this);
        this.openSchemaAttributes=SemanticOpenSchema.infer(projection);
    }
    /** @return business interpretation reusing this semantic result */
    public BusinessDocumentResult businessIntelligence(){return BusinessDocumentResult.from(this);}
    /** @return strict source projection and immutable evidence */
    public DocumentIntelligenceResult projection(){return projection;}
    /** @return label/value association and its supporting observations */
    public List<Association> associations(){return associations;}
    /** @return observed section anchors */
    public List<Section> sections(){return sections;}
    /** @return page-level classification context and basis */
    public List<Context> contexts(){return contexts;}
    /** @return non-mutating financial checks */
    public List<SemanticFinancialReconciliation.Check> reconciliations(){return reconciliations;}
    /** @return source-linked record fragment relationships */
    public List<SemanticRecordContinuation.Link> recordContinuations(){return recordContinuations;}
    /** @return logical groups of supported record fragments */
    public List<SemanticRecordContinuation.LogicalRecord> logicalRecords(){return SemanticRecordContinuation.logicalRecords(projection,recordContinuations);}
    /** @return source-backed unfamiliar label/value attributes */
    public List<SemanticOpenSchema.Attribute> openSchemaAttributes(){return openSchemaAttributes;}
    /** @return separate evidence support dimensions, not calibrated probabilities */
    public List<SemanticConfidence.Assessment> confidenceAssessments(){return confidenceAssessments;}
    public boolean requiresReview(){return projection.requiresReview()||associations.stream().anyMatch(a->!a.verified())||
            reconciliations.stream().anyMatch(c->c.status()==SemanticFinancialReconciliation.Status.MISMATCH||c.status()==SemanticFinancialReconciliation.Status.INSUFFICIENT_EVIDENCE);}
    public static SemanticDocumentResult from(OcrDocument document){
        var base=DocumentIntelligenceResult.from(Objects.requireNonNull(document));var cat=base.evidence();
        var fields=new ArrayList<>(base.fields());var cells=new ArrayList<>(base.cells());var records=new ArrayList<>(base.records());
        var nodes=new ArrayList<Node>();var edges=new ArrayList<Edge>();var issues=new ArrayList<Issue>();
        var associations=new ArrayList<Association>();var sections=new ArrayList<Section>();var contexts=new ArrayList<Context>();
        var models=new LinkedHashMap<Integer,List<SemanticTables.Model>>();
        String root=cat.observationSetId()+"/document";nodes.add(new Node(root,Kind.DOCUMENT,0,null,List.of(),Map.of("observationSet","true")));
        Set<String> existing=new HashSet<>(base.graph().nodes().keySet());existing.add(root);
        OcrDocument.Page previousPage=null;
        for(var p:document.pages()){
            int page=p.number();String pid=DocumentGraph.pageId(cat,page);edges.add(new Edge(root,pid,Relation.CONTAINS));
            if(p.evidence().fields().size()>4000||p.evidence().layout().tables().size()>32){
                issues.add(new Issue(pid,"Phase 4 per-page semantic budget exceeded; original projection retained"));previousPage=null;continue;
            }
            var analyzed=new ArrayList<>(SemanticTables.analyze(p,cat));
            // Only observed standalone headings are semantic section anchors;
            // the absence of one is not grounds to invent a section name.
            var scopes=sectionAnchors(p,cat);sections.addAll(scopes);
            for(var s:scopes){
                nodes.add(new Node(s.id(),Kind.SECTION,page,s.sourceBox(),s.evidenceRefs(),Map.of("heading",s.observedHeading(),"sectionKind",s.kind())));
                existing.add(s.id());edges.add(new Edge(pid,s.id(),Relation.CONTAINS));
            }
            var semanticType=SemanticTables.context(p);
            var typeRefs=scopes.stream().flatMap(s->s.evidenceRefs().stream()).distinct().toList();
            contexts.add(new Context(page,p.classification().type(),semanticType,
                    semanticType==p.classification().type()?"legacy classification candidate, not calibrated":"observed isolated heading",typeRefs));
            // Pattern candidates on unfamiliar content remain explicitly
            // unresolved semantic entities (no inferred person/organization
            // roles or medical/financial meaning).
            int entityIndex=0;
            for(var entity:p.entities()){
                if(entityIndex>=128)break;
                var literal=IntelligenceValue.resolve(cat,page,entity.tokenIndices(),entity.sourceBox(),entity.observedText(),
                        "semantic_entity_candidate",ValueNormalization.Type.TEXT,true);
                String id=pid+"/entity/"+entityIndex++;
                if(literal.evidenceRefs().isEmpty())continue;
                nodes.add(new Node(id,Kind.ENTITY,page,entity.sourceBox(),literal.evidenceRefs(),
                        Map.of("candidateKind",entity.kind().name(),"status","FORMAT_CANDIDATE","sourceTextNotAsserted",entity.observedText())));
                existing.add(id);edges.add(new Edge(pid,id,Relation.CONTAINS));
            }
            for(var link:SemanticFields.analyze(p,cat,analyzed)){
                var matches=fields.stream().filter(f->f.page()==page&&f.key().equals(link.key())).toList();
                if(matches.size()>1)continue;
                var prev=matches.isEmpty()?null:matches.get(0);
                if(prev!=null&&prev.value() instanceof IntelligenceValue.Observed observed){
                    // Do not replace an earlier strict observed claim. A
                    // competing interpretation is an explicit review issue.
                    if(link.value() instanceof IntelligenceValue.Observed o&&o.evidenceRefs().equals(observed.evidenceRefs())&&
                            o.pieces().equals(observed.pieces())&&o.observedText().equals(observed.observedText())){
                        // Same original observation; expose its verified relation
                        // without replacing or normalizing the earlier claim.
                        String lid=prev.id()+"/semantic-label";
                        nodes.add(new Node(lid,Kind.LABEL,page,link.labelBox(),link.labelRefs(),Map.of("observedLabel",link.label(),"support",Integer.toString(link.support()),"scoreMeaning","heuristic")));
                        existing.add(lid);edges.add(new Edge(pid,lid,Relation.CONTAINS));
                        String valueId=existing.contains(prev.id())?prev.id():prev.id()+"/semantic-value";
                        if(!existing.contains(valueId)){
                            nodes.add(new Node(valueId,Kind.FIELD,page,observed.sourceBox(),observed.evidenceRefs(),Map.of("key",prev.key(),"state",observed.state().name())));
                            existing.add(valueId);edges.add(new Edge(pid,valueId,Relation.CONTAINS));
                        }
                        edges.add(new Edge(lid,valueId,Relation.LABEL_FOR));
                        associations.add(new Association(prev.id(),link.labelRefs(),observed.evidenceRefs(),true,link.support(),link.reasons()));
                    }else{
                        issues.add(new Issue(pid,"Competing semantic evidence for "+link.key()+"; earlier strict claim retained, review required"));
                        associations.add(new Association(prev.id(),link.labelRefs(),link.value().evidenceRefs(),false,link.support(),link.reasons()));
                    }
                    continue;
                }
                if(prev!=null&&prev.value() instanceof IntelligenceValue.Unresolved u&&
                        u.candidate().isPresent()&&link.value() instanceof IntelligenceValue.Observed o&&
                        !ValueNormalization.text(u.candidate().get()).equals(ValueNormalization.text(o.observedText()))){
                    issues.add(new Issue(pid,"New field candidate conflicts with prior source text: "+link.key()));continue;
                }
                String fid=prev==null?pid+"/semantic-field/"+fields.size():prev.id();
                FieldClaim f=new FieldClaim(fid,page,link.key(),link.label(),link.value());
                if(prev==null)fields.add(f);else fields.set(fields.indexOf(prev),f);
                String lid=fid+"/semantic-label";
                nodes.add(new Node(lid,Kind.LABEL,page,link.labelBox(),link.labelRefs(),Map.of("observedLabel",link.label(),"support",Integer.toString(link.support()),"scoreMeaning","heuristic")));
                existing.add(lid);edges.add(new Edge(pid,lid,Relation.CONTAINS));
                // Legacy graph may already contain a differently scoped
                // field node. Use a distinct value node without replacing it.
                String valueId=existing.contains(fid)?fid+"/semantic-value":fid;
                nodes.add(new Node(valueId,Kind.FIELD,page,sourceBox(link.value()),link.value().evidenceRefs(),Map.of("key",link.key(),"state",link.value().state().name())));
                existing.add(valueId);edges.add(new Edge(pid,valueId,Relation.CONTAINS));
                boolean verified=link.value() instanceof IntelligenceValue.Observed;
                edges.add(new Edge(lid,valueId,verified?Relation.LABEL_FOR:Relation.POSSIBLE_LABEL_FOR));
                associations.add(new Association(fid,link.labelRefs(),link.value().evidenceRefs(),verified,link.support(),link.reasons()));
            }
            // Independent semantic header inheritance is only possible
            // across adjacent, single-table pages with matching explicit
            // observed identifiers and a source-backed continuation cue.
            if(previousPage!=null&&page==previousPage.number()+1&&p.evidence().layout().tables().size()==1&&
                    previousPage.evidence().layout().tables().size()==1&&analyzed.isEmpty()&&
                    models.getOrDefault(previousPage.number(),List.of()).size()==1&&
                    !SpatialSemanticAssociations.provisional(previousPage)&&!SpatialSemanticAssociations.provisional(p)&&
                    sameIdentity(fields,previousPage.number(),page)&&continuationCue(p,cat)){
                var prior=models.get(previousPage.number()).get(0);
                var inherited=SemanticTables.inherit(p,cat,prior,0,p.evidence().layout().tables().get(0));
                if(inherited!=null){
                    analyzed.add(inherited);
                    edges.add(new Edge(DocumentGraph.tableId(cat,previousPage.number(),prior.index()),DocumentGraph.tableId(cat,page,0),Relation.CONTINUES_TABLE));
                }
            }
            // An intermediate page may contain only a single fragment.
            // Repeated explicit headers, identity and the record cue allow
            // that physical row to participate in a chain without a full row.
            if(previousPage!=null&&page==previousPage.number()+1&&analyzed.isEmpty()&&
                    p.evidence().layout().tables().size()==1&&models.getOrDefault(previousPage.number(),List.of()).size()==1&&
                    !SpatialSemanticAssociations.provisional(previousPage)&&
                    sameIdentity(fields,previousPage.number(),page)&&SemanticRecordContinuation.hasCue(cat,p)){
                var prior=models.get(previousPage.number()).get(0);
                var fragment=SemanticTables.continuingFragment(p,cat,prior,0,p.evidence().layout().tables().get(0));
                if(fragment!=null)analyzed.add(fragment);
            }
            models.put(page,List.copyOf(analyzed));
            for(var m:analyzed){
                String tableId=DocumentGraph.tableId(cat,page,m.index());var g=m.grid();
                if(m.reconstructed()){
                    nodes.add(new Node(tableId,Kind.TABLE,page,g.box(),refs(cat,page,g.cells().stream().flatMap(c->c.tokenIndices().stream()).toList()),
                            Map.of("layoutKind",g.kind().name(),"rows",Integer.toString(g.rows()),"columns",Integer.toString(g.columns()),"method","semantic_header_anchored")));
                    existing.add(tableId);edges.add(new Edge(pid,tableId,Relation.CONTAINS));
                    for(var c:g.cells()){
                        String cid=DocumentGraph.cellId(tableId,c.row(),c.column());
                        nodes.add(new Node(cid,Kind.CELL,page,c.box(),refs(cat,page,c.tokenIndices()),Map.of("row",Integer.toString(c.row()),"column",Integer.toString(c.column()),
                                "rowSpan",Integer.toString(c.rowSpan()),"columnSpan",Integer.toString(c.columnSpan()))));
                        existing.add(cid);edges.add(new Edge(tableId,cid,Relation.CONTAINS));
                    }
                }
                String section=nearest(scopes,g.box());if(section!=null)edges.add(new Edge(section,tableId,Relation.CONTAINS));
                for(var c:g.cells()){
                    var isHeader=c.row()<m.firstDataRow();
                    var value=SemanticTables.observeCell(p,cat,g,c,isHeader);
                    String cid=DocumentGraph.cellId(tableId,c.row(),c.column());
                    var prev=cells.stream().filter(x->x.id().equals(cid)).findFirst().orElse(null);
                    if(prev==null&&m.reconstructed())cells.add(new CellClaim(cid,page,m.index(),c.row(),c.column(),c.rowSpan(),c.columnSpan(),value));
                    else if(prev!=null&&!(prev.value() instanceof IntelligenceValue.Observed)&&value instanceof IntelligenceValue.Observed)
                        cells.set(cells.indexOf(prev),new CellClaim(cid,page,m.index(),c.row(),c.column(),c.rowSpan(),c.columnSpan(),value));
                    if(!isHeader&&m.headers().containsKey(c.column())&&!c.text().isBlank()){
                        var header=m.headers().get(c.column());String hid=DocumentGraph.cellId(DocumentGraph.tableId(cat,header.page(),header.table()),header.source().row(),header.source().column());
                        edges.add(new Edge(hid,cid,value instanceof IntelligenceValue.Observed?Relation.HEADER_FOR:Relation.POSSIBLE_HEADER_FOR));
                    }
                }
                for(int row=m.firstDataRow();row<g.rows();row++){
                    var rowCells=SemanticTables.row(m,row);
                    boolean identified=SemanticTables.identifiedFragment(rowCells,m.kind());
                    boolean boundary=(row==m.firstDataRow()||row==g.rows()-1)&&
                            g.kind()==OcrLayout.Kind.RULED_TABLE&&(SemanticTables.boundaryFragment(rowCells,m.kind())||
                                        row==m.firstDataRow()&&!rowCells.isEmpty()&&!SemanticTables.meaningful(rowCells,m.kind())&&SemanticRecordContinuation.hasCue(cat,p));
                    if(!SemanticTables.meaningful(rowCells,m.kind())&&!identified&&!boundary)continue;
                    final int ri=row;
                    var prev=records.stream().filter(x->x.page()==page&&x.tableIndex()==m.index()&&x.rowIndex()==ri).toList();
                    if(prev.size()>1||prev.size()==1&&prev.get(0).kind()!=m.kind())continue;
                    var roleValues=new LinkedHashMap<String,IntelligenceValue>();
                    if(prev.size()==1)roleValues.putAll(prev.get(0).values());
                    for(var e:rowCells.entrySet()){
                        String role=e.getKey();var c=e.getValue();var value=SemanticTables.observeRole(p,cat,m,role,c);
                        var old=roleValues.get(role);
                        if(old instanceof IntelligenceValue.Observed){continue;}
                        if(old instanceof IntelligenceValue.Unresolved unknown&&unknown.candidate().isPresent()&&value instanceof IntelligenceValue.Observed o&&
                                !ValueNormalization.text(unknown.candidate().get()).equals(ValueNormalization.text(o.observedText()))&&
                                !(role.equals("date")&&Set.of("semantic_date_literal_order_unresolved","semantic_verified_header_boundary_literal").contains(value.method())))continue;
                        roleValues.put(role,value);
                    }
                    if(identified||boundary){
                        if(identified&&!(roleValues.get("record_reference") instanceof IntelligenceValue.Observed)&&!SemanticTables.meaningful(rowCells,m.kind()))continue;
                        for(String role:SemanticTables.requiredIdentifiedRoles(m))roleValues.putIfAbsent(role,
                                IntelligenceValue.unresolved(IntelligenceValue.Reason.ABSENT_VALUE,null,"semantic_identified_fragment",List.of()));
                        if(m.kind()==OcrSemanticRecords.Kind.BANK_TRANSACTION&&!roleValues.containsKey("debit")&&!roleValues.containsKey("credit"))
                            roleValues.put("debit",IntelligenceValue.unresolved(IntelligenceValue.Reason.ABSENT_VALUE,null,"semantic_movement_unresolved",List.of()));
                    }
                    String rid=prev.isEmpty()?pid+"/semantic-record/"+m.index()+"/"+row:prev.get(0).id();
                    var record=new RecordClaim(rid,page,m.kind(),m.index(),row,roleValues);
                    if(prev.isEmpty())records.add(record);else records.set(records.indexOf(prev.get(0)),record);
                }
            }
            previousPage=p;
        }
        for(var f:fields)if(!existing.contains(f.id())){
            nodes.add(new Node(f.id(),Kind.FIELD,f.page(),sourceBox(f.value()),f.value().evidenceRefs(),Map.of("key",f.key(),"state",f.value().state().name())));
            existing.add(f.id());edges.add(new Edge(DocumentGraph.pageId(cat,f.page()),f.id(),Relation.CONTAINS));
        }
        // Every emitted record role is a node with its own exact evidence.
        // Connect the record to its source table, and retain candidate
        // relationships for unresolved roles rather than factual edges.
        for(var r:records){
            var rr=r.values().values().stream().flatMap(v->v.evidenceRefs().stream()).distinct().toList();
            String pid=DocumentGraph.pageId(cat,r.page());
            nodes.add(new Node(r.id(),Kind.RECORD,r.page(),unionRefs(cat,rr),rr,Map.of("recordKind",r.kind().name(),"complete",Boolean.toString(r.complete()))));
            existing.add(r.id());String tid=DocumentGraph.tableId(cat,r.page(),r.tableIndex());
            edges.add(new Edge(r.tableIndex()>=0&&existing.contains(tid)?tid:pid,r.id(),Relation.CONTAINS));
            for(var entry:r.values().entrySet()){
                var v=entry.getValue();String vid=r.id()+"/value/"+entry.getKey();
                nodes.add(new Node(vid,Kind.RECORD_VALUE,r.page(),sourceBox(v),v.evidenceRefs(),Map.of("role",entry.getKey(),"state",v.state().name(),
                        "confidenceMeaning","source confidence is raw; role verification is categorical")));
                existing.add(vid);edges.add(new Edge(r.id(),vid,Relation.VALUE_OF));
                if(v.method().equals("semantic_date_literal_order_unresolved"))issues.add(new Issue(vid,"Observed date literal; calendar order remains unresolved"));
            }
        }
        var intermediate=DocumentIntelligenceResult.enriched(base,DocumentGraph.extend(base.graph(),nodes,edges,issues),fields,cells,records);
        var continuations=SemanticRecordContinuation.analyze(intermediate,models);
        var continuationEdges=continuations.stream().map(c->new Edge(c.fromRecordId(),c.toRecordId(),
                c.verified()?Relation.CONTINUES_RECORD:Relation.POSSIBLE_RECORD_CONTINUATION)).toList();
        intermediate=DocumentIntelligenceResult.enriched(intermediate,
                DocumentGraph.extend(intermediate.graph(),List.of(),continuationEdges,List.of()),fields,cells,records);
        var checks=SemanticFinancialReconciliation.analyze(intermediate,models);
        var checkNodes=new ArrayList<Node>();var checkEdges=new ArrayList<Edge>();var checkIssues=new ArrayList<Issue>();
        for(var check:checks){
            checkNodes.add(new Node(check.id(),Kind.RECONCILIATION,check.page(),null,check.evidenceRefs(),Map.of("status",check.status().name(),"formula",check.formula(),"reason",check.reason())));
            checkEdges.add(new Edge(DocumentGraph.pageId(cat,check.page()),check.id(),Relation.CONTAINS));
            for(var id:check.inputClaimIds())if(intermediate.graph().nodes().containsKey(id))checkEdges.add(new Edge(id,check.id(),Relation.RECONCILIATION_INPUT));
            if(check.target()!=null&&intermediate.graph().nodes().containsKey(check.target().claimId()))checkEdges.add(new Edge(check.target().claimId(),check.id(),Relation.RECONCILIATION_TARGET));
            if(check.status()==SemanticFinancialReconciliation.Status.MISMATCH)checkIssues.add(new Issue(check.id(),"Observed values mismatch; none changed"));
        }
        var projection=DocumentIntelligenceResult.enriched(intermediate,DocumentGraph.extend(intermediate.graph(),checkNodes,checkEdges,checkIssues),fields,cells,records);
        return new SemanticDocumentResult(projection,associations,sections,contexts,checks,continuations);
    }
    static boolean sameIdentity(List<FieldClaim> fields,int from,int to){
        var keys=Set.of("invoice_number","receipt_number","claim_number","account_number","specimen_identifier","policy_number");
        boolean shared=false;
        for(String key:keys){
            var a=fields.stream().filter(f->f.page()==from&&f.key().equals(key)&&f.value() instanceof IntelligenceValue.Observed).toList();
            var b=fields.stream().filter(f->f.page()==to&&f.key().equals(key)&&f.value() instanceof IntelligenceValue.Observed).toList();
            if(a.size()>1||b.size()>1)return false;
            if(a.size()==1&&b.size()==1){
                var x=a.get(0).value().normalized().orElseThrow();var y=b.get(0).value().normalized().orElseThrow();
                if(!x.equals(y)||x.value().length()<3)return false;
                shared=true;
            }
        }
        // Unresolved conflicting identity candidates cannot authorize
        // inheritance based on a different matching key.
        for(var f:fields)if((f.page()==from||f.page()==to)&&keys.contains(f.key())&&f.value() instanceof IntelligenceValue.Unresolved u&&u.candidate().isPresent())return false;
        return shared;
    }
    private static boolean continuationCue(OcrDocument.Page p,EvidenceCatalog cat){
        for(var b:p.evidence().layout().blocks())if(b.kind()==OcrLayout.Kind.TEXT&&Set.of("continued","continuation","continued from previous page","continued from prior page").contains(SemanticTables.norm(b.text())))
            if(IntelligenceValue.resolve(cat,p.number(),b.tokenIndices(),b.box(),b.text(),"semantic_continuation_cue",ValueNormalization.Type.TEXT,false) instanceof IntelligenceValue.Observed)return true;
        return false;
    }
    private static List<Section> sectionAnchors(OcrDocument.Page p,EvidenceCatalog cat){
        var result=new ArrayList<Section>();int page=p.number();String pid=DocumentGraph.pageId(cat,page);
        for(var b:p.evidence().layout().blocks()){
            if(b.kind()!=OcrLayout.Kind.TEXT||b.text().contains("\n")||b.text().length()>80||b.role().startsWith("LOCAL_ORIENTATION_CW_"))continue;
            String heading=SemanticTables.norm(b.text());
            if(!Set.of("invoice","tax invoice","receipt","account statement","bank statement","laboratory report","insurance claim","payment summary",
                    "transaction details","transactions","line items","charges","claim details","benefit summary","account summary","services","results","details","summary").contains(heading))continue;
            var value=IntelligenceValue.resolve(cat,page,b.tokenIndices(),b.box(),b.text(),"semantic_section_heading",ValueNormalization.Type.TEXT,
                    SpatialSemanticAssociations.provisional(p));
            if(value instanceof IntelligenceValue.Observed o)result.add(new Section(pid+"/section/"+result.size(),page,o.observedText(),o.sourceBox(),o.evidenceRefs(),heading));
        }
        return result.stream().sorted(Comparator.comparingDouble(s->s.sourceBox().y())).toList();
    }
    private static String nearest(List<Section> sections,Box b){
        var above=sections.stream().filter(s->s.sourceBox().y()+s.sourceBox().height()<=b.y()&&
                s.sourceBox().x()<b.x()+b.width()&&s.sourceBox().x()+s.sourceBox().width()>b.x()).toList();
        if(above.isEmpty())return null;
        var last=above.get(above.size()-1);
        if(above.size()>1&&Math.abs(above.get(above.size()-2).sourceBox().y()-last.sourceBox().y())<last.sourceBox().height())return null;
        return last.id();
    }
    private static Box sourceBox(IntelligenceValue v){return v instanceof IntelligenceValue.Observed o?o.sourceBox():null;}
    private static List<EvidenceCatalog.Ref> refs(EvidenceCatalog cat,int page,List<Integer> ids){return ids.stream().distinct().map(i->cat.get(page,i).map(EvidenceCatalog.Entry::ref).orElse(null)).filter(Objects::nonNull).toList();}
    private static Box unionRefs(EvidenceCatalog cat,List<EvidenceCatalog.Ref> refs){
        var boxes=refs.stream().map(cat::get).flatMap(Optional::stream).map(EvidenceCatalog.Entry::sourceBox).toList();
        return boxes.isEmpty()?null:SemanticTables.union(boxes);
    }
}
