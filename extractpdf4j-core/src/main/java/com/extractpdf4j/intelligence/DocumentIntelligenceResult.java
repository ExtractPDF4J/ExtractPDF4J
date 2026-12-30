package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import java.util.*;
import static com.extractpdf4j.intelligence.ValueNormalization.Type;

/**
 * Opt-in, immutable evidence-first projection of the legacy unified OCR
 * result. Advanced layout mode also projects explicitly verified label and
 * header associations; uncertain candidates remain unresolved.
 */
public final class DocumentIntelligenceResult {
    public record FieldClaim(String id,int page,String key,String label,IntelligenceValue value){}
    public record CellClaim(String id,int page,int tableIndex,int row,int column,int rowSpan,int columnSpan,IntelligenceValue value){}
    public record RecordClaim(String id,int page,OcrSemanticRecords.Kind kind,int tableIndex,int rowIndex,
                              Map<String,IntelligenceValue> values){
        public RecordClaim {values=Collections.unmodifiableMap(new LinkedHashMap<>(values));}
        /** All emitted candidate roles are resolved; does not prove that every required role was found. */
        public boolean complete(){return !values.isEmpty()&&values.values().stream().allMatch(v->v.state()!=IntelligenceValue.State.UNRESOLVED);}
    }
    private final OcrDocument document;
    private final EvidenceCatalog evidence;
    private final DocumentGraph graph;
    private final List<FieldClaim> fields;
    private final List<CellClaim> cells;
    private final List<RecordClaim> records;
    private DocumentIntelligenceResult(OcrDocument document,EvidenceCatalog evidence,DocumentGraph graph,
                                       List<FieldClaim> fields,List<CellClaim> cells,List<RecordClaim> records){
        this.document=document;this.evidence=evidence;this.graph=graph;this.fields=List.copyOf(fields);
        this.cells=List.copyOf(cells);this.records=List.copyOf(records);
    }
    static DocumentIntelligenceResult enriched(DocumentIntelligenceResult base,DocumentGraph graph,List<FieldClaim> fields,
                                                List<CellClaim> cells,List<RecordClaim> records){
        return new DocumentIntelligenceResult(base.document,base.evidence,graph,fields,cells,records);
    }
    public OcrDocument legacyDocument(){return document;}
    public EvidenceCatalog evidence(){return evidence;}
    public DocumentGraph graph(){return graph;}
    public List<FieldClaim> fields(){return fields;}
    public List<CellClaim> cells(){return cells;}
    public List<RecordClaim> records(){return records;}
    public boolean requiresReview(){return document.requiresReview()||!evidence.issues().isEmpty()||!graph.issues().isEmpty()||
            fields.stream().anyMatch(f->f.value().state()==IntelligenceValue.State.UNRESOLVED)||
            // A genuinely blank cell has no factual assertion.
            cells.stream().anyMatch(c->c.value() instanceof IntelligenceValue.Unresolved u&&u.reason()!=IntelligenceValue.Reason.ABSENT_VALUE)||
            records.stream().anyMatch(r->!r.complete());}

    public static DocumentIntelligenceResult from(OcrDocument document){
        Objects.requireNonNull(document);
        var catalog=EvidenceCatalog.from(document);var associations=SpatialSemanticAssociations.analyze(document,catalog);var graph=DocumentGraph.from(document,catalog,associations);
        var fields=new ArrayList<FieldClaim>();var cells=new ArrayList<CellClaim>();var records=new ArrayList<RecordClaim>();
        for(var page:document.pages()){
            int n=page.number();String pid=DocumentGraph.pageId(catalog,n);
            // A provisional advanced orientation/layout hypothesis can be
            // useful for review without supporting factual assertions.
            boolean pageUncertain=SpatialSemanticAssociations.provisional(page);
            boolean advanced=SpatialSemanticAssociations.advanced(page);
            var occurrences=new HashMap<String,Set<String>>();
            for(var f:page.fields())occurrences.computeIfAbsent(f.key(),k->new HashSet<>()).add(f.value());
            for(int i=0;i<page.fields().size();i++){
                var f=page.fields().get(i);
                // Existing legacy candidate correction paths remain untouched;
                // source text matching + uncertainty flags cannot promote them
                // into a factual result even when plausibly corroborated.
                boolean uncertain=pageUncertain||f.requiresReview()||occurrences.get(f.key()).size()>1||
                        "numeric_retry".equals(f.association())||"currency_context".equals(f.association());
                var label=associations.labels().get(new SpatialSemanticAssociations.FieldKey(n,i));
                boolean explicit=advanced&&!pageUncertain&&label!=null&&label.verified()&&occurrences.get(f.key()).size()==1;
                boolean regionUncertain=advanced&&SpatialSemanticAssociations.localOrientation(page,f.tokenIndices());
                var v=IntelligenceValue.resolve(catalog,n,explicit?label.valueIds():f.tokenIndices(),f.sourceBox(),f.value(),
                        explicit?"verified_spatial_label":"legacy_field:"+f.association(),typeFor(f.key()),
                        regionUncertain||!explicit&&(uncertain||f.association()==null||f.association().isBlank()));
                fields.add(new FieldClaim(pid+"/field/"+i,n,f.key(),f.label(),v));
            }
            var tables=page.evidence().layout().tables();
            for(int i=0;i<tables.size();i++){
                var grid=tables.get(i);
                for(var cell:grid.cells()){
                    var v=IntelligenceValue.resolve(catalog,n,cell.tokenIndices(),cell.box(),cell.text(),
                            "layout_cell:"+grid.kind(),Type.TEXT,pageUncertain||!grid.issues().isEmpty()||!grid.warnings().isEmpty());
                    cells.add(new CellClaim(DocumentGraph.cellId(DocumentGraph.tableId(catalog,n,i),cell.row(),cell.column()),
                            n,i,cell.row(),cell.column(),cell.rowSpan(),cell.columnSpan(),v));
                }
            }
            var legacyRecords=page.records();
            for(int i=0;i<legacyRecords.size();i++){
                var record=legacyRecords.get(i);var values=new LinkedHashMap<String,IntelligenceValue>();
                // A record inferred from a table must not bypass the same
                // structural warnings that withhold that table's cell claims.
                int tableIndex=record.tableIndex();
                boolean uncertain=pageUncertain||record.requiresReview()||tableIndex>=0&&(tableIndex>=tables.size()||
                        !tables.get(tableIndex).issues().isEmpty()||!tables.get(tableIndex).warnings().isEmpty());
                for(var x:record.values().entrySet()){
                    var role=x.getKey();var value=x.getValue();
                    values.put(role,IntelligenceValue.resolve(catalog,n,value.tokenIndices(),value.sourceBox(),value.text(),
                            record.tableIndex()<0?"legacy_spatial_record":"legacy_table_record",typeFor(role),uncertain));
                }
                records.add(new RecordClaim(pid+"/record/"+i,n,record.kind(),record.tableIndex(),record.rowIndex(),values));
            }
            if(advanced){
                // Add only rows absent from legacy output. Existing candidate
                // records and strict gates are not silently replaced.
                for(int t=0;t<tables.size();t++){
                    var model=associations.models().get(new SpatialSemanticAssociations.TableKey(n,t));
                    if(model==null)continue;
                    var grid=tables.get(t);
                    for(int r=model.start();r<grid.rows();r++){
                        final int table=t,row=r;
                        if(legacyRecords.stream().anyMatch(rec->rec.tableIndex()==table&&rec.rowIndex()==row))continue;
                        var rowCells=SpatialSemanticAssociations.row(grid,r,model.headers());
                        if(!SpatialSemanticAssociations.meaningful(rowCells,model.kind())||!SpatialSemanticAssociations.shape(rowCells,model.kind()))continue;
                        // If the legacy spatial fallback refers to any of the
                        // same source tokens, do not emit another record.
                        var rowTokens=new HashSet<Integer>();
                        rowCells.values().forEach(c->rowTokens.addAll(c.tokenIndices()));
                        if(legacyRecords.stream().filter(rec->rec.tableIndex()<0).flatMap(rec->rec.values().values().stream())
                                .flatMap(v->v.tokenIndices().stream()).anyMatch(rowTokens::contains))continue;
                        boolean uncertain=pageUncertain||!model.verified()||SpatialSemanticAssociations.reconciliationMismatch(rowCells);
                        var values=new LinkedHashMap<String,IntelligenceValue>();
                        for(var entry:rowCells.entrySet()){
                            var c=entry.getValue();String role=entry.getKey();
                            values.put(role,IntelligenceValue.resolve(catalog,n,c.tokenIndices(),c.box(),c.text(),
                                    model.inherited()?"cross_page_header_association":"multirow_header_association",typeFor(role),uncertain));
                        }
                        records.add(new RecordClaim(pid+"/advanced-record/"+t+"/"+r,n,model.kind(),t,r,values));
                    }
                }
            }
        }
        return new DocumentIntelligenceResult(document,catalog,graph,fields,cells,records);
    }
    private static final Set<String> MONEY=Set.of("amount","unit_price","total","subtotal","amount_paid","amount_due","tax","discount",
            "shipping","benefit_amount","claim_amount","claimed_amount","eligible_amount","patient_contribution","debit","credit",
            "balance","opening_balance","closing_balance","paid","benefit");
    private static Type typeFor(String role){
        if(role==null)return Type.TEXT;
        if(MONEY.contains(role))return Type.MONEY;
        if("quantity".equals(role))return Type.DECIMAL;
        if("payment_currency".equals(role)||"currency".equals(role))return Type.CURRENCY_CODE;
        if(role.equals("date")||role.endsWith("_date"))return Type.ISO_DATE;
        return Type.TEXT;
    }
}
