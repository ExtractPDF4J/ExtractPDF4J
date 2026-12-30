package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrLayout.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class AdvancedSemanticAssociationsTest {
    static class Fixture {
        final int page;final List<OcrEvidence.Field> tokens=new ArrayList<>();final List<Field> fields=new ArrayList<>();
        final List<Block> blocks=new ArrayList<>();final List<Grid> grids=new ArrayList<>();final List<Validation> validations=new ArrayList<>();
        Fixture(int page){this.page=page;}
        int token(String t,Box b){int i=tokens.size();tokens.add(new OcrEvidence.Field(t,b,98,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"));return i;}
        void identity(String id){
            var a=new Box(20,20,100,12);var b=new Box(132,20,55,12);int x=token("Invoice number:",a),y=token(id,b);
            var box=new Box(20,20,167,12);fields.add(new Field("invoice_number","Invoice number",id,box,List.of(x,y),98,true,"spatial"));
            blocks.add(new Block(Kind.TEXT,box,"Invoice number: "+id,List.of(x,y),blocks.size()));
        }
        void cue(){var b=new Box(20,47,70,12);int i=token("Continued",b);blocks.add(new Block(Kind.TEXT,b,"Continued",List.of(i),blocks.size()));}
        void grid(boolean header,boolean hierarchy,String firstAmount,boolean duplicate){
            var cells=new ArrayList<Cell>();int row=0;
            if(header&&hierarchy){var box=new Box(20,100,400,30);cells.add(new Cell(row++,0,1,4,box,"Charges",List.of(token("Charges",new Box(60,108,50,12)))));}
            if(header){String[] h={"Description","Qty",duplicate?"Qty":"Unit price","Amount"};for(int col=0;col<4;col++)cells.add(cell(row,col,h[col]));row++;}
            for(String[] v:new String[][]{{"Cable","2","10.00",firstAmount},{"Clip","3","4.00","12.00"}}){
                for(int c=0;c<4;c++)cells.add(cell(row,c,v[c]));row++;
            }
            Box box=new Box(20,100,400,30*row);
            grids.add(new Grid(Kind.RULED_TABLE,box,row,4,cells,List.of()));
            blocks.add(new Block(Kind.RULED_TABLE,box,"",cells.stream().flatMap(c->c.tokenIndices().stream()).toList(),blocks.size()));
        }
        Cell cell(int row,int col,String text){
            var box=new Box(20+100*col,100+30*row,100,30);
            return new Cell(row,col,1,1,box,text,List.of(token(text,new Box(box.x()+5,box.y()+6,Math.min(78,text.length()*6+2),12))));
        }
        Page build(boolean provisional){
            var layout=new OcrLayout(blocks,grids,List.of());
            return new Page(page,new Classification(Type.INVOICE,List.of()),"",fields,validations,new OcrEvidence(page,72,"fixture",tokens,grids.stream().map(Grid::box).toList(),List.of(),layout))
                    .withPreparation(provisional?List.of("Advanced spatial/layout reconstruction enabled","Advanced page evidence unresolved: uncertain rotation"):List.of("Advanced spatial/layout reconstruction enabled"));
        }
    }
    @Test void mergedGroupHeaderAssociatesLeafRolesAndCreatesNewObservedRecords(){
        var f=new Fixture(1);f.identity("INV-001");f.grid(true,true,"20.00",false);
        var result=new OcrDocument(List.of(f.build(false))).intelligence();
        assertTrue(result.fields().get(0).value() instanceof IntelligenceValue.Observed);
        assertEquals(2,result.records().size());assertTrue(result.records().stream().allMatch(DocumentIntelligenceResult.RecordClaim::complete));
        assertEquals("20.00",result.records().get(0).values().get("amount").normalized().orElseThrow().value());
        assertEquals(8,result.graph().edges().stream().filter(e->e.relation()==DocumentGraph.Relation.HEADER_FOR).count());
        assertEquals(1,result.graph().edges().stream().filter(e->e.relation()==DocumentGraph.Relation.LABEL_FOR).count());
        assertEquals(0,result.legacyDocument().pages().get(0).records().size());
    }
    @Test void letterOnlyNumberCandidateRemainsUnresolved(){
        var f=new Fixture(1);f.identity("AB-IO");
        var result=new OcrDocument(List.of(f.build(false))).intelligence();
        assertTrue(result.fields().get(0).value() instanceof IntelligenceValue.Unresolved);
        assertEquals("AB-IO",result.legacyDocument().pages().get(0).fields().get(0).value());
    }
    @Test void explicitIdentityAndCueInheritHeaderWithoutCopyingValues(){
        var f=new Fixture(1);f.identity("INV-001");f.grid(true,true,"20.00",false);
        var p2=new Fixture(2);p2.identity("INV-001");p2.cue();p2.grid(false,false,"20.00",false);
        var result=new OcrDocument(List.of(f.build(false),p2.build(false))).intelligence();
        var continued=result.records().stream().filter(r->r.page()==2).toList();
        assertEquals(2,continued.size());assertTrue(continued.stream().allMatch(DocumentIntelligenceResult.RecordClaim::complete));
        assertTrue(continued.stream().flatMap(r->r.values().values().stream()).flatMap(v->v.evidenceRefs().stream()).allMatch(ref->ref.page()==2));
        assertTrue(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.CONTINUES_TABLE));
        assertTrue(result.graph().edges().stream().filter(e->e.relation()==DocumentGraph.Relation.HEADER_FOR).anyMatch(e->result.graph().nodes().get(e.from()).page()==1&&result.graph().nodes().get(e.to()).page()==2));
        assertEquals(2,result.legacyDocument().pages().get(1).evidence().layout().tables().get(0).rows());
    }
    @Test void missingCueOrIdentityCannotAssertHeaderlessRecords(){
        var f=new Fixture(1);f.identity("INV-001");f.grid(true,true,"20.00",false);
        var p2=new Fixture(2);p2.identity("INV-001");p2.grid(false,false,"20.00",false);
        var result=new OcrDocument(List.of(f.build(false),p2.build(false))).intelligence();
        assertEquals(2,result.records().stream().filter(r->r.page()==2).count());
        assertTrue(result.records().stream().filter(r->r.page()==2).noneMatch(DocumentIntelligenceResult.RecordClaim::complete));
        assertTrue(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.POSSIBLE_CONTINUATION));
        assertFalse(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.CONTINUES_TABLE));
    }
    @Test void conflictingIdentityOrSkippedPageCannotLink(){
        var f=new Fixture(1);f.identity("INV-001");f.grid(true,true,"20.00",false);
        for(int page:new int[]{2,3}){
            var p2=new Fixture(page);p2.identity(page==2?"INV-002":"INV-001");p2.cue();p2.grid(false,false,"20.00",false);
            var result=new OcrDocument(List.of(f.build(false),p2.build(false))).intelligence();
            assertEquals(0,result.records().stream().filter(r->r.page()==page).count());
            assertFalse(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.CONTINUES_TABLE||e.relation()==DocumentGraph.Relation.POSSIBLE_CONTINUATION));
        }
    }
    @Test void duplicateHeadersMismatchesAndUncertainPagesAbstain(){
        var duplicate=new Fixture(1);duplicate.grid(true,true,"20.00",true);
        assertTrue(new OcrDocument(List.of(duplicate.build(false))).intelligence().records().isEmpty());
        var imbalance=new Fixture(1);imbalance.grid(true,true,"19.00",false);
        var result=new OcrDocument(List.of(imbalance.build(false))).intelligence();
        assertEquals("19.00",result.legacyDocument().pages().get(0).evidence().layout().tables().get(0).asTable().asList().get(2).get(3));
        assertInstanceOf(IntelligenceValue.Unresolved.class,result.records().get(0).values().get("amount"));
        assertTrue(result.graph().issues().stream().anyMatch(x->x.reason().contains("differs from amount")));
        var provisional=new Fixture(1);provisional.identity("INV-001");provisional.grid(true,true,"20.00",false);
        var strict=new OcrDocument(List.of(provisional.build(true))).intelligence();
        assertInstanceOf(IntelligenceValue.Unresolved.class,strict.fields().get(0).value());
        assertTrue(strict.records().isEmpty());
    }
    @Test void failedValidationOrInterveningLabelDoesNotPromoteField(){
        var f=new Fixture(1);f.identity("INV-001");f.validations.add(new Validation("CHECK",ValidationStatus.FAILED,"Mismatch",List.of(1)));
        var result=new OcrDocument(List.of(f.build(false))).intelligence();
        assertInstanceOf(IntelligenceValue.Unresolved.class,result.fields().get(0).value());
        assertTrue(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.POSSIBLE_LABEL_FOR));
        var other=new Fixture(1);other.identity("INV-001");other.token("Other",new Box(123,22,6,10));
        assertInstanceOf(IntelligenceValue.Unresolved.class,new OcrDocument(List.of(other.build(false))).intelligence().fields().get(0).value());
    }
    @Test void nestedHierarchyProjectsUniqueDirectParentsWithoutDuplicatingStrictCells(){
        var f=new Fixture(1);
        int id=f.token("Unit",new Box(70,145,25,12));
        Box outer=new Box(20,100,400,200),owner=new Box(20,100,300,180);
        Box childBox=new Box(50,120,180,110),innerOwner=new Box(55,130,150,80),grandBox=new Box(65,140,80,40);
        var parent=new Grid(Kind.RULED_TABLE,outer,1,1,List.of(new Cell(0,0,1,1,owner,"Unit",List.of(id))),List.of());
        var child=new Grid(Kind.RULED_TABLE,childBox,1,1,List.of(new Cell(0,0,1,1,innerOwner,"Unit",List.of(id))),List.of());
        var grand=new Grid(Kind.RULED_TABLE,grandBox,1,1,List.of(new Cell(0,0,1,1,grandBox,"Unit",List.of(id))),List.of());
        var layout=new OcrLayout(List.of(),List.of(parent),List.of(),List.of(new NestedGrid(outer,owner,child),new NestedGrid(childBox,innerOwner,grand)));
        var page=new Page(1,new Classification(Type.FORM,List.of()),"",List.of(),List.of(),new OcrEvidence(1,72,"fixture",f.tokens,List.of(outer),List.of(),layout))
                .withPreparation(List.of("Advanced spatial/layout reconstruction enabled"));
        var result=new OcrDocument(List.of(page)).intelligence();
        assertEquals(1,result.cells().size(),"child topology is not independent asserted cells");
        var nested=result.graph().edges().stream().filter(e->e.relation()==DocumentGraph.Relation.NESTED_IN).toList();
        assertEquals(2,nested.size());
        assertTrue(nested.stream().anyMatch(e->e.from().endsWith("/nested/1")&&e.to().endsWith("/nested/0/cell/0/0")));
        assertTrue(result.graph().nodes().values().stream().filter(n->n.kind()==DocumentGraph.Kind.NESTED_TABLE).allMatch(n->n.evidenceRefs().size()==1));
    }
    @Test void locallyRotatedBlockHasLocalFrameAndNoCrossRegionReadingEdge(){
        var f=new Fixture(1);int a=f.token("Normal",new Box(20,20,60,12));
        int b=f.token("Side",new Box(160,20,12,35)),c=f.token("note",new Box(160,65,12,35));
        var layout=new OcrLayout(List.of(new Block(Kind.TEXT,new Box(20,20,60,12),"Normal",List.of(a),0),
                new Block(Kind.TEXT,new Box(160,20,12,80),"Side note",List.of(b,c),1,"LOCAL_ORIENTATION_CW_270")),List.of(),List.of());
        var page=new Page(1,new Classification(Type.FORM,List.of()),"",List.of(),List.of(),new OcrEvidence(1,72,"fixture",f.tokens,List.of(),List.of(),layout))
                .withPreparation(List.of("Advanced spatial/layout reconstruction enabled"));
        var result=new OcrDocument(List.of(page)).intelligence();
        assertTrue(result.graph().nodes().values().stream().anyMatch(n->n.kind()==DocumentGraph.Kind.LINE&&"region_local_cw_270".equals(n.attributes().get("frame"))));
        assertFalse(result.graph().edges().stream().anyMatch(e->e.relation()==DocumentGraph.Relation.READING_ORDER&&e.from().endsWith("/block/0")&&e.to().endsWith("/block/1")));
    }
}
