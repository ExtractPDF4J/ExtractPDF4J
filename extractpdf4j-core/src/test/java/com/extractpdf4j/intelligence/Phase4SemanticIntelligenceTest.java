package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrLayout.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class Phase4SemanticIntelligenceTest {
    static class Fixture {
        final int n;final Type type;
        final List<OcrEvidence.Field> tokens=new ArrayList<>();
        final List<Field> fields=new ArrayList<>();
        final List<Block> blocks=new ArrayList<>();
        final List<Grid> grids=new ArrayList<>();
        Fixture(int n,Type type){this.n=n;this.type=type;}
        int word(String text,Box box){return word(text,box,98,OcrEvidence.Status.SINGLE_PASS,List.of());}
        int word(String text,Box box,double confidence,OcrEvidence.Status status,List<OcrEvidence.Observation> alternatives){
            int i=tokens.size();tokens.add(new OcrEvidence.Field(text,box,confidence,status,alternatives,"fixture"));return i;
        }
        void text(String text,int x,int y){
            var b=new Box(x,y,Math.max(10,text.length()*5),12);int id=word(text,b);
            blocks.add(new Block(Kind.TEXT,b,text,List.of(id),blocks.size()));
        }
        void field(String key,String label,String value,int y,boolean below){
            Box a=new Box(20,y,Math.max(25,label.length()*5+10),12);
            Box b=below?new Box(20,y+20,Math.max(25,value.length()*5),12):new Box(155,y,Math.max(25,value.length()*5),12);
            int x=word(label+":",a),z=word(value,b);Box overall=SemanticTables.union(List.of(a,b));
            fields.add(new Field(key,label,value,overall,List.of(x,z),98,true,below?"spatial":"inline"));
            blocks.add(new Block(Kind.TEXT,overall,label+": "+value,List.of(x,z),blocks.size()));
        }
        Grid grid(String[][] values,Kind kind,List<String> warnings,boolean retain){
            var cells=new ArrayList<Cell>();int cols=values[0].length;
            for(int row=0;row<values.length;row++)for(int col=0;col<cols;col++){
                String t=values[row][col];var b=new Box(20+col*120,160+row*34,120,34);
                var ids=new ArrayList<Integer>();
                if(!t.isBlank()){var w=new Box(b.x()+6,b.y()+8,Math.min(102,Math.max(12,t.length()*5)),12);ids.add(word(t,w));}
                cells.add(new Cell(row,col,1,1,b,t,ids));
                if(!retain&&!ids.isEmpty())blocks.add(new Block(Kind.TEXT,tokens.get(ids.get(0)).sourceBox(),t,ids,blocks.size()));
            }
            var grid=new Grid(kind,new Box(20,160,cols*120,values.length*34),values.length,cols,cells,warnings);
            if(retain){grids.add(grid);blocks.add(new Block(kind,grid.box(),"",cells.stream().flatMap(c->c.tokenIndices().stream()).toList(),blocks.size()));}
            return grid;
        }
        Page page(boolean uncertain){
            var evidence=new OcrEvidence(n,72,"fixture",tokens,grids.stream().map(Grid::box).toList(),List.of(),new OcrLayout(blocks,grids,List.of()));
            return new Page(n,new Classification(type,List.of()),"",fields,List.of(),evidence).withPreparation(uncertain?
                    List.of("Advanced spatial/layout reconstruction enabled","Advanced page evidence unresolved: competing rotation"):List.of("Advanced spatial/layout reconstruction enabled"));
        }
    }
    static final String[][] INVOICE={{"Description","Qty","Unit price","Amount"},{"Bearing","2","10.00","21.00"},{"Cable","3","4.00","12.00"}};
    static final List<String> HYPOTHESIS=List.of("Borderless table inferred from repeated alignment; verify cells and headers");
    @Test void independentlyVerifyBorderlessRecordsWithoutMutatingBaselineAndFlagMismatch(){
        var f=new Fixture(1,Type.INVOICE);f.field("payment_currency","Currency","NZD",20,false);
        f.grid(INVOICE,Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var d=new OcrDocument(List.of(f.page(false)));var before=d.intelligence();
        assertTrue(before.records().stream().noneMatch(DocumentIntelligenceResult.RecordClaim::complete));
        var sem=d.semanticIntelligence();var projection=sem.projection();
        assertSame(d,projection.legacyDocument());assertEquals(before.evidence().observationSetId(),projection.evidence().observationSetId());
        assertEquals(2,projection.records().stream().filter(DocumentIntelligenceResult.RecordClaim::complete).count());
        assertEquals("21.00",projection.records().get(0).values().get("amount").normalized().orElseThrow().value());
        var mismatch=sem.reconciliations().stream().filter(c->c.status()==SemanticFinancialReconciliation.Status.MISMATCH).findFirst().orElseThrow();
        assertEquals(0,new BigDecimal("20.00").compareTo(mismatch.derived().orElseThrow().value()));
        assertEquals("NZD",mismatch.derived().orElseThrow().currency());assertEquals(0,new BigDecimal("1.00").compareTo(mismatch.difference().orElseThrow()));
        assertEquals("DERIVED",mismatch.derived().orElseThrow().state());assertTrue(mismatch.derived().orElseThrow().inputs().stream().allMatch(i->i.assertion() instanceof IntelligenceValue.Observed));
        assertEquals(1,sem.reconciliations().stream().filter(c->c.status()==SemanticFinancialReconciliation.Status.RECONCILED).count());
        assertTrue(projection.graph().edges().stream().allMatch(e->projection.graph().nodes().containsKey(e.from())&&projection.graph().nodes().containsKey(e.to())));
        assertTrue(projection.graph().nodes().values().stream().flatMap(n->n.evidenceRefs().stream()).allMatch(r->projection.evidence().get(r).isPresent()));
        assertTrue(DocumentIntelligenceJson.export(sem).contains("\"semantic\":"));
        assertFalse(DocumentIntelligenceJson.export(before).contains("\"semantic\":"));
    }
    @Test void unknownCurrencyNeverInferredFromAmountOrBalance(){
        var f=new Fixture(1,Type.INVOICE);f.grid(INVOICE,Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var sem=new OcrDocument(List.of(f.page(false))).semanticIntelligence();
        assertEquals(2,sem.projection().records().stream().filter(DocumentIntelligenceResult.RecordClaim::complete).count());
        assertTrue(sem.reconciliations().stream().allMatch(c->c.status()==SemanticFinancialReconciliation.Status.INSUFFICIENT_EVIDENCE&&c.derived().isEmpty()));
    }
    @Test void recoverMissingTableFromObservedHeaderAndRepeatedTypedRows(){
        var f=new Fixture(1,Type.INVOICE);f.grid(INVOICE,Kind.BORDERLESS_TABLE,HYPOTHESIS,false);
        var doc=new OcrDocument(List.of(f.page(false)));assertTrue(doc.tables().isEmpty());
        var result=doc.semanticIntelligence().projection();
        assertEquals(2,result.records().stream().filter(DocumentIntelligenceResult.RecordClaim::complete).count());
        assertEquals(12,result.cells().size());
        assertTrue(result.graph().nodes().values().stream().anyMatch(n->n.kind()==DocumentGraph.Kind.TABLE&&"semantic_header_anchored".equals(n.attributes().get("method"))));
        assertTrue(doc.tables().isEmpty());
    }
    @Test void proseColumnsAndDuplicateHeadersDoNotCreateNewClaims(){
        var f=new Fixture(1,Type.UNKNOWN);
        f.grid(new String[][]{{"Description","Qty","Amount"},{"Careful reading","Each day","Later"},{"Notes","Fresh air","Tomorrow"}},Kind.BORDERLESS_TABLE,HYPOTHESIS,false);
        assertTrue(new OcrDocument(List.of(f.page(false))).semanticIntelligence().projection().records().isEmpty());
        var g=new Fixture(1,Type.INVOICE);g.grid(new String[][]{{"Description","Qty","Qty","Amount"},{"Cable","2","2","20.00"},{"Clip","3","3","9.00"}},Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var doc=new OcrDocument(List.of(g.page(false)));
        assertEquals(doc.intelligence().records().stream().filter(DocumentIntelligenceResult.RecordClaim::complete).count(),
                doc.semanticIntelligence().projection().records().stream().filter(DocumentIntelligenceResult.RecordClaim::complete).count());
    }
    @Test void provisionalPageCannotPromoteRecordOrField(){
        var f=new Fixture(1,Type.INVOICE);f.field("payment_currency","Currency","NZD",20,false);f.grid(INVOICE,Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var result=new OcrDocument(List.of(f.page(true))).semanticIntelligence().projection();
        assertTrue(result.fields().stream().noneMatch(x->x.value() instanceof IntelligenceValue.Observed));
        assertTrue(result.records().stream().noneMatch(DocumentIntelligenceResult.RecordClaim::complete));
    }
    @Test void explicitLabelBelowAndFarSameLineUseActualEvidenceButConflictsAbstain(){
        var f=new Fixture(1,Type.INVOICE);f.field("payment_currency","Currency","AUD",25,true);f.field("total","Total","AUD 42.00",85,false);
        var result=new OcrDocument(List.of(f.page(false))).semanticIntelligence();
        var actual=result.projection().fields().stream().filter(x->x.key().equals("payment_currency")).findFirst().orElseThrow();
        assertEquals("AUD",actual.value().normalized().orElseThrow().value());
        assertTrue(result.associations().stream().anyMatch(a->a.verified()&&a.claimId().equals(actual.id())&&!a.labelEvidence().equals(a.valueEvidence())));
        var duplicate=new Fixture(1,Type.INVOICE);duplicate.field("total","Total","AUD 42.00",20,false);duplicate.field("total","Total","AUD 43.00",80,false);
        var d=new OcrDocument(List.of(duplicate.page(false))).semanticIntelligence().projection();
        assertTrue(d.fields().stream().filter(x->x.key().equals("total")).noneMatch(x->x.value() instanceof IntelligenceValue.Observed));
    }
    @Test void distantExplicitLabelSurvivesArithmeticMismatchButNotCompetingValue(){
        var f=new Fixture(1,Type.INVOICE);
        int l=f.word("Total:",new Box(20,60,35,12));
        int v=f.word("42.00",new Box(250,60,35,12));
        var p=f.page(false);
        var withMismatch=new Page(p.number(),p.classification(),p.text(),p.fields(),
                List.of(new Validation("SUBTOTAL_PLUS_TAX",ValidationStatus.FAILED,"Mismatch",List.of(l,v))),
                p.evidence(),p.artifacts(),p.preparation(),p.mrzRetry(),p.recoveryAttempts());
        var result=new OcrDocument(List.of(withMismatch)).semanticIntelligence();
        assertTrue(result.projection().fields().stream().anyMatch(x->x.key().equals("total")&&
                x.value() instanceof IntelligenceValue.Observed o&&o.observedText().equals("42.00")));
        // An intervening token blocks distant association.
        f.word("separate",new Box(150,60,38,12));
        var blocked=new OcrDocument(List.of(f.page(false))).semanticIntelligence();
        assertTrue(blocked.projection().fields().stream().noneMatch(x->x.key().equals("total")&&x.value() instanceof IntelligenceValue.Observed));
    }
    @Test void insufficientScientificNotationEvidenceRemainsUnresolved(){
        var f=new Fixture(1,Type.LAB_REPORT);f.grid(new String[][]{{"Test","Result","Unit","Reference range"},{"A","12","g/L","10 - 20"},{"B","33","10*9/L","20 - 40"}},Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var result=new OcrDocument(List.of(f.page(false))).semanticIntelligence().projection();
        assertTrue(result.cells().stream().filter(c->c.row()==2&&c.column()==2).noneMatch(c->c.value() instanceof IntelligenceValue.Observed));
        assertTrue(result.records().stream().filter(r->r.rowIndex()==2).noneMatch(DocumentIntelligenceResult.RecordClaim::complete));
    }
    @Test void retryCorroborationPreservesRawConfidenceAndContradictionAbstains(){
        var f=new Fixture(1,Type.FORM);
        Box b=new Box(10,10,50,12);
        var alt=List.of(new OcrEvidence.Observation("fixture","28.40",60,3),new OcrEvidence.Observation("fixture","28.40",95,7));
        int a=f.word("28.40",b,60,OcrEvidence.Status.CONFIRMED,alt);
        var cat=EvidenceCatalog.from(new OcrDocument(List.of(f.page(false))));
        var original=IntelligenceValue.resolve(cat,1,List.of(a),b,"28.40","test",ValueNormalization.Type.DECIMAL,false);
        assertInstanceOf(IntelligenceValue.Unresolved.class,original);
        var result=assertInstanceOf(IntelligenceValue.Observed.class,IntelligenceValue.resolveCorroborated(cat,1,List.of(a),b,"28.40","retry",ValueNormalization.Type.DECIMAL,false));
        assertEquals(60,result.minimumRawConfidence());assertEquals("28.40",result.observedText());
        var conflict=new Fixture(1,Type.FORM);
        int c=conflict.word("28.40",b,60,OcrEvidence.Status.CONFIRMED,List.of(alt.get(0),alt.get(1),new OcrEvidence.Observation("other","28.90",91,6)));
        var cc=EvidenceCatalog.from(new OcrDocument(List.of(conflict.page(false))));
        assertInstanceOf(IntelligenceValue.Unresolved.class,IntelligenceValue.resolveCorroborated(cc,1,List.of(c),b,"28.40","retry",ValueNormalization.Type.DECIMAL,false));
    }
    @Test void explicitVerifiedCrossPageSemanticAnchorVersusConflictingIdentity(){
        var f=new Fixture(1,Type.INVOICE);f.field("invoice_number","Invoice number","INV-123",20,false);f.grid(INVOICE,Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var next=new Fixture(2,Type.INVOICE);next.field("invoice_number","Invoice number","INV-123",20,false);next.text("Continued",20,70);
        next.grid(new String[][]{{"Paper","2","5.00","10.00"},{"Pencil","2","3.00","6.00"}},Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var result=new OcrDocument(List.of(f.page(false),next.page(false))).semanticIntelligence().projection();
        assertEquals(2,result.records().stream().filter(r->r.page()==2&&r.complete()).count());
        assertTrue(result.records().stream().filter(r->r.page()==2).flatMap(x->x.values().values().stream()).flatMap(v->v.evidenceRefs().stream()).allMatch(r->r.page()==2));
        assertTrue(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.CONTINUES_TABLE));
        var bad=new Fixture(2,Type.INVOICE);bad.field("invoice_number","Invoice number","INV-456",20,false);bad.text("Continued",20,70);
        bad.grid(new String[][]{{"Paper","2","5.00","10.00"},{"Pencil","2","3.00","6.00"}},Kind.BORDERLESS_TABLE,HYPOTHESIS,true);
        var negative=new OcrDocument(List.of(f.page(false),bad.page(false))).semanticIntelligence().projection();
        assertFalse(negative.records().stream().anyMatch(r->r.page()==2&&r.complete()));
    }
}
