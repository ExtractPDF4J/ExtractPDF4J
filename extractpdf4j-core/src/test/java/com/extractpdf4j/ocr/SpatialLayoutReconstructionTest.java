package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.awt.Color;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

class SpatialLayoutReconstructionTest {
    private static final int W=500,H=320;
    private static BufferedImage blank(int w,int h){
        var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.dispose();return image;
    }
    private static List<Word> upright(){
        var words=new ArrayList<Word>();
        for(int line=1;line<=3;line++)for(int word=1;word<=3;word++)
            words.add(new Word(List.of("Sample","business","document").get(word-1),95,
                    new Box(20+word*100,25+line*40,65,15),1,1,line,word));
        return words;
    }
    private static List<Word> turned(int turns){return OcrSpatialOrientation.rotate(new Result("fixture",upright()),W,H,turns).words();}
    @Test void allQuarterTurnsRecoverOnlySupportedDirection(){
        for(int turn=0;turn<4;turn++){
            var proposal=OcrSpatialOrientation.propose(turned(turn)).orElseThrow();
            assertEquals((4-turn)%4,proposal.clockwiseQuarterTurns());
            assertEquals(6,proposal.supportingPairs());assertEquals(3,proposal.supportingLines());
        }
    }
    @Test void sparseConflictingAndVerticalScriptAbstain(){
        assertTrue(OcrSpatialOrientation.propose(turned(1).subList(0,3)).isEmpty());
        var mixed=new ArrayList<Word>();
        mixed.addAll(turned(1).subList(0,3));mixed.addAll(turned(3).subList(3,9));
        assertTrue(OcrSpatialOrientation.propose(mixed).isEmpty());
        var cjk=turned(1).stream().map(w->new Word("漢字",95,w.box(),w.block(),w.paragraph(),w.line(),w.index())).toList();
        assertTrue(OcrSpatialOrientation.propose(cjk).isEmpty());
        var uncertain=turned(1).stream().map(w->new Word(w.text(),42,w.box(),w.block(),w.paragraph(),w.line(),w.index())).toList();
        assertTrue(OcrSpatialOrientation.propose(uncertain).isEmpty());
        var duplicate=turned(1).stream().map(w->new Word(w.text(),95,w.box(),w.block(),w.paragraph(),w.line(),1)).toList();
        assertTrue(OcrSpatialOrientation.propose(duplicate).isEmpty());
    }
    @Test void rotatedSidebarDoesNotRotateAnOtherwiseUprightSparseForm(){
        var mixed=new ArrayList<>(turned(1));
        for(int i=0;i<15;i++)mixed.add(new Word("Reference",95,new Box(10+i%3*100,5+i/3*20,75,12),2,1,i+1,1));
        assertTrue(OcrSpatialOrientation.propose(mixed).isEmpty(),
                "strong sideways pairs are not representative of the page");
    }
    @Test void rtlLogicalOrderDoesNotMistakeItForUpsideDown(){
        List<Word> words=new ArrayList<>();
        for(int line=1;line<=3;line++)for(int index=1;index<=3;index++)
            words.add(new Word("مرحبا",95,new Box(380-index*90,line*40,60,15),1,1,line,index));
        assertEquals(0,OcrSpatialOrientation.propose(words).orElseThrow().clockwiseQuarterTurns());
    }
    @Test void orientationPreservesRawSourceBoxesPolygonsAndProviderMetadata() throws Exception {
        for(int turn=1;turn<4;turn++){
            final List<Word> words=turned(turn);
            var source=blank(turn%2==0?W:H,turn%2==0?H:W);
            var calls=new java.util.concurrent.atomic.AtomicInteger();
            OcrEngine engine=new OcrEngine(){
                public String id(){return "orientation-fixture";}
                public Result recognize(Request request){calls.incrementAndGet();return new Result(id(),words);}
            };
            var ordinary=new OcrPipeline(engine,List.of(),OcrOptions.defaults(),new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false)
                    .recognize(source,2,72,"eng",3);
            var enhanced=new OcrPipeline(engine,List.of(),OcrOptions.defaults(),new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false,true)
                    .recognize(source,2,72,"eng",3);
            assertEquals(2,calls.get(),"geometry recovery must not re-recognize");
            assertEquals(ordinary.evidence().fields().size(),enhanced.evidence().fields().size());
            for(int i=0;i<words.size();i++){
                var before=ordinary.evidence().fields().get(i);var after=enhanced.evidence().fields().get(i);
                assertEquals(before.rawText(),after.rawText());assertEquals(before.sourceBox(),after.sourceBox());
                assertEquals(new HashSet<>(before.sourcePolygon()),new HashSet<>(after.sourcePolygon()));
                assertEquals(before.confidence(),after.confidence());assertEquals(before.confidenceScope(),after.confidenceScope());
                assertEquals(before.observations(),after.observations());assertEquals(upright().get(i).box(),enhanced.evidence().analysisBoxes().get(i));
            }
            assertEquals(2,enhanced.evidence().page());
            assertTrue(enhanced.evidence().warnings().stream().anyMatch(w->w.startsWith("Spatial orientation:")));
            assertEquals(upright().stream().map(Word::text).toList(),enhanced.words().stream().map(Word::text).toList());
        }
    }
    private static OcrEvidence evidence(List<OcrEvidence.Field> fields){
        return new OcrEvidence(1,72,"test",fields,List.of(),List.of(),OcrLayout.empty());
    }
    private static OcrEvidence.Field observed(String text,Box box,double confidence){
        return new OcrEvidence.Field(text,box,confidence,OcrEvidence.Status.SINGLE_PASS,List.of(),"test");
    }
    @Test void poorOrientationAlternateMustRetainStrongPhysicalEvidence(){
        var before=new ArrayList<OcrEvidence.Field>();var after=new ArrayList<OcrEvidence.Field>();
        for(int i=0;i<8;i++){
            Box box=new Box(10,i*20+10,50,12);
            before.add(observed(i==0?"Reference":"unclear",box,i==0?97:20));
            after.add(observed(i==0?"Reference":"Value"+i,box,95));
        }
        assertTrue(OcrPageOrientationRecovery.requiresIndependentReview(evidence(before)));
        assertTrue(OcrPageOrientationRecovery.credible(evidence(before),evidence(after)));
        assertFalse(OcrPageOrientationRecovery.requiresIndependentReview(evidence(after)));
        after.set(0,observed("Reference",new Box(200,200,50,12),95));
        assertFalse(OcrPageOrientationRecovery.credible(evidence(before),evidence(after)),
                "a same-named word elsewhere is not retained source evidence");
        after.set(0,observed("Different",before.get(0).sourceBox(),95));
        assertFalse(OcrPageOrientationRecovery.credible(evidence(before),evidence(after)));
        assertTrue(OcrPageOrientationRecovery.credibleForProvisionalLayout(evidence(before),evidence(after)));
        var flagged=OcrPageOrientationRecovery.markConflicts(evidence(before),evidence(after),3).fields().get(0);
        assertEquals("Different",flagged.rawText());
        assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,flagged.status());
        assertEquals("Reference",flagged.observations().get(0).text());
    }
    @Test void provisionalPageLayoutDoesNotPromoteReliableLookingCandidateToStrictFact(){
        var b=new Box(20,20,50,12);
        var raw=observed("123.00",b,95);
        var field=new OcrDocument.Field("total","Total","123.00",b,List.of(0),95,false,"inline");
        var cell=new Cell(0,0,1,1,b,"123.00",List.of(0));
        var layout=new OcrLayout(List.of(),List.of(new Grid(Kind.RULED_TABLE,b,1,1,List.of(cell),List.of())),List.of());
        var e=new OcrEvidence(1,72,"test",List.of(raw),List.of(b),List.of(),layout);
        var page=new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.UNKNOWN,List.of()),"123.00",List.of(field),List.of(),e);
        assertInstanceOf(com.extractpdf4j.intelligence.IntelligenceValue.Observed.class,
                new OcrDocument(List.of(page)).intelligence().fields().get(0).value());
        var provisional=page.withPreparation(List.of("Advanced spatial/layout reconstruction enabled",
                "Advanced page evidence unresolved: orientation observations require independent validation"));
        var projection=new OcrDocument(List.of(provisional)).intelligence();
        assertInstanceOf(com.extractpdf4j.intelligence.IntelligenceValue.Unresolved.class,projection.fields().get(0).value());
        assertInstanceOf(com.extractpdf4j.intelligence.IntelligenceValue.Unresolved.class,projection.cells().get(0).value());
        assertEquals("123.00",projection.legacyDocument().pages().get(0).fields().get(0).value());
        assertEquals("123.00",projection.evidence().get(1,0).orElseThrow().rawText());
    }
    @Test void advancedGraphLinesUseUprightBandsAndOriginalSourceBoxes() throws Exception{
        var words=turned(1);var source=blank(H,W);
        OcrEngine engine=new OcrEngine(){
            public String id(){return "line-graph";}
            public Result recognize(Request request){return new Result(id(),words);}
        };
        var output=new OcrPipeline(engine,List.of(),OcrOptions.defaults(),new GeometricLayoutEngine(),OcrImageOptions.none(),List.of(),false,true)
                .recognize(source,1,72,"eng",3);
        // Construct one original block to deliberately exercise multi-line
        // grouping and separated same-band regions in the advanced graph.
        var ids=IntStream.range(0,9).boxed().toList();
        var layout=new OcrLayout(List.of(new Block(Kind.TEXT,new Box(0,0,H,W),"",ids,0)),List.of(),List.of());
        var e=output.evidence();
        var page=new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.UNKNOWN,List.of()),"",List.of(),List.of(),
                new OcrEvidence(1,e.dpi(),e.engine(),e.fields(),List.of(),List.of(),layout,e.analysisBoxes()))
                .withPreparation(List.of("Advanced spatial/layout reconstruction enabled"));
        var result=new OcrDocument(List.of(page)).intelligence();
        var lines=result.graph().nodes().values().stream().filter(n->n.kind()==com.extractpdf4j.intelligence.DocumentGraph.Kind.LINE).toList();
        assertFalse(lines.isEmpty());
        var indices=lines.stream().flatMap(l->l.evidenceRefs().stream()).map(com.extractpdf4j.intelligence.EvidenceCatalog.Ref::tokenIndex).sorted().toList();
        assertEquals(ids,indices);
        for(var line:lines){
            assertEquals("upright_analysis",line.attributes().get("frame"));
            for(var ref:line.evidenceRefs()){
                var b=result.evidence().get(ref).orElseThrow().sourceBox();
                assertTrue(line.sourceBox().contains(b.x(),b.y()));
                assertTrue(line.sourceBox().contains(b.x()+b.width(),b.y()+b.height()));
            }
        }
    }
    private static void word(List<Word> words,String text,int x,int y,int width){
        words.add(new Word(text,95,new Box(x,y,width,13),1,1,1,words.size()+1));
    }
    private static List<Word> irregular(){
        var words=new ArrayList<Word>();
        word(words,"Product",20,30,50);word(words,"Units",160,30,36);word(words,"Cost",290,30,35);
        word(words,"Cable",20,65,45);word(words,"2",160,65,10);word(words,"10.00",290,65,42);
        word(words,"Clip",20,100,30);word(words,"5.00",290,100,33);
        return words;
    }
    @Test void sparseTableAddsOnlyEvidenceBackedCellsAndExplicitBlankTopology(){
        var words=irregular();var image=blank(W,H);var geometric=new GeometricLayoutEngine();
        assertTrue(geometric.analyze(image,words).tables().isEmpty(),"fixture should expose sparse-row baseline gap");
        var result=new SpatialLayoutReconstruction(geometric).analyze(image,words);
        assertEquals(1,result.tables().size());var grid=result.tables().get(0);
        assertEquals(Kind.BORDERLESS_TABLE,grid.kind());assertEquals(3,grid.rows());assertEquals(3,grid.columns());
        assertEquals(9,grid.cells().size());
        var empty=grid.cells().stream().filter(c->c.row()==2&&c.column()==1).findFirst().orElseThrow();
        assertEquals("",empty.text());assertTrue(empty.tokenIndices().isEmpty());
        assertEquals(List.of(7),grid.cells().stream().filter(c->c.row()==2&&c.column()==2).findFirst().orElseThrow().tokenIndices());
        assertTrue(grid.warnings().stream().anyMatch(w->w.contains("hypothesis")));
        var actual=grid.cells().stream().flatMap(c->c.tokenIndices().stream()).sorted().toList();
        assertEquals(IntStream.range(0,8).boxed().toList(),actual);
        assertEquals(IntStream.range(0,8).boxed().toList(),result.blocks().stream().flatMap(b->b.tokenIndices().stream()).sorted().toList());
    }
    @Test void overlappingGutterOrNoNumericalColumnDoesNotFabricateATable(){
        var words=new ArrayList<>(irregular());
        // A row touches two incompatible alignment anchors and crosses the
        // common column gutter. A new irregular hypothesis cannot assert it.
        words.set(6,new Word("Clip extension",95,new Box(20,100,180,13),1,1,1,7));
        var image=blank(W,H);var base=new GeometricLayoutEngine();
        assertEquals(base.analyze(image,words),new SpatialLayoutReconstruction(base).analyze(image,words));
        var prose=irregular().stream().map(w->new Word(w.text().matches(".*\\d.*")?"Words":w.text(),w.confidence(),w.box(),w.block(),w.paragraph(),w.line(),w.index())).toList();
        assertEquals(base.analyze(image,prose),new SpatialLayoutReconstruction(base).analyze(image,prose));
    }
    @Test void preservesExistingRuledTableAndIndependentBlocks(){
        var image=blank(W,H);var words=irregular();
        var box=new Box(15,20,325,100);
        var cell=new OcrLayout.Cell(0,0,1,1,box,"Existing",List.of(0));
        var existing=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,box,1,1,List.of(cell),List.of());
        var layout=new OcrLayout(List.of(new OcrLayout.Block(OcrLayout.Kind.RULED_TABLE,box,"Existing",List.of(0),0)),List.of(existing),List.of());
        OcrLayoutEngine delegate=(i,w)->layout;
        assertSame(layout,new SpatialLayoutReconstruction(delegate).analyze(image,words));
    }
}
