package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class LayoutAndPhotoTest {
    private BufferedImage white(int w,int h){var b=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=b.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.dispose();return b;}
    private Word w(String text,int x,int y,int width){return new Word(text,95,new Box(x,y,width,12),1,1,1,1);}
    private List<Word> tableWords(){return List.of(w("Item",30,30,30),w("Qty",130,30,25),w("Amount",230,30,50),w("Tea",30,70,25),w("2",140,70,10),w("12.50",240,70,40),w("Coffee",30,110,45),w("1",140,110,10),w("4.00",245,110,35));}
    private BufferedImage ruled(boolean mergeHeader){var b=white(340,180);var g=b.createGraphics();g.setColor(Color.BLACK);g.setStroke(new BasicStroke(2));for(int y:new int[]{20,60,100,140})g.drawLine(20,y,320,y);for(int x:new int[]{20,120,220,320})g.drawLine(x,(mergeHeader&&x==120)?60:20,x,140);g.dispose();return b;}
    @Test void ruledGridPreservesCellsAndEmptyValues(){
        var words=tableWords().subList(0,8);var layout=new GeometricLayoutEngine().analyze(ruled(false),words);
        assertEquals(1,layout.tables().size());var grid=layout.tables().get(0);assertEquals(3,grid.rows());assertEquals(3,grid.columns());
        assertEquals("12.50",grid.asTable().cell(1,2));assertEquals("",grid.asTable().cell(2,2));assertEquals(9,grid.cells().size());
    }
    @Test void missingHeaderDividerBecomesAnExplicitMergedCell(){
        var grid=new GeometricLayoutEngine().analyze(ruled(true),tableWords()).tables().get(0);
        var merged=grid.cells().stream().filter(c->c.row()==0&&c.column()==0).findFirst().orElseThrow();
        assertEquals(2,merged.columnSpan());assertEquals("Item Qty",merged.text());assertEquals("",grid.asTable().cell(0,1));
    }
    @Test void multilineCellStaysInsideItsCell(){
        var words=new java.util.ArrayList<>(tableWords());words.add(w("green",30,84,35));
        var grid=new GeometricLayoutEngine().analyze(ruled(false),words).tables().get(0);
        assertEquals("Tea\ngreen",grid.asTable().cell(1,0));assertEquals("12.50",grid.asTable().cell(1,2));
    }
    @Test void borderlessGenericNumericTableNeedsNoBankHeader(){
        var layout=new GeometricLayoutEngine().analyze(white(340,180),tableWords());
        assertEquals(1,layout.tables().size());assertEquals(OcrLayout.Kind.BORDERLESS_TABLE,layout.tables().get(0).kind());assertFalse(layout.warnings().isEmpty());
    }
    @Test void generouslySpacedReceiptRowsKeepChargesAndExcludePaymentSummary(){
        List<Word> words=List.of(w("Description",25,20,90),w("Amount",270,20,55),
                w("GP consultation",25,70,110),w("50.00",292,70,37),
                w("Administration",25,120,105),w("7.50",292,120,29),
                w("Total paid:",25,170,80),w("57.50",292,170,37));
        var layout=new GeometricLayoutEngine().analyze(white(350,220),words);
        assertEquals(1,layout.tables().size());
        assertEquals(List.of(List.of("Description","Amount"),List.of("GP consultation","50.00"),
                List.of("Administration","7.50")),layout.tables().get(0).asTable().asList());
        assertTrue(layout.blocks().stream().anyMatch(b->b.kind()==OcrLayout.Kind.TEXT&&b.text().contains("Total paid:")));
    }
    @Test void semanticAnalysisUsesUprightGeometryButExportsSourceCoordinates(){
        var source=List.of(
                new OcrEvidence.Field("Patient:",new Box(10,30,60,14),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"),
                new OcrEvidence.Field("SAMPLE PERSON",new Box(190,55,110,14),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"),
                new OcrEvidence.Field("Total paid:",new Box(10,70,80,14),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"),
                new OcrEvidence.Field("NZD 57.50",new Box(190,95,90,14),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"));
        var upright=List.of(new Box(10,30,60,14),new Box(190,29,110,14),new Box(10,70,80,14),new Box(190,69,90,14));
        var evidence=new OcrEvidence(1,72,"fixture",source,List.of(),List.of(),OcrLayout.empty(),upright);
        var page=new OcrDocumentAnalyzer().analyze(evidence);
        var patient=page.fields().stream().filter(f->f.key().equals("patient_name")).findFirst().orElseThrow();
        assertEquals("SAMPLE PERSON",patient.value());
        assertEquals(new Box(10,30,290,39),patient.sourceBox());
        assertEquals(List.of(0,1),patient.tokenIndices());
        assertTrue(patient.requiresReview()); // spatial association remains review-required
        assertEquals("NZD 57.50",page.fields().stream().filter(f->f.key().equals("amount_paid")).findFirst().orElseThrow().value());
        assertEquals(upright,page.evidence().analysisBoxes());
        assertThrows(IllegalArgumentException.class,()->new OcrEvidence(1,72,"fixture",source,List.of(),List.of(),OcrLayout.empty(),upright.subList(0,2)));
    }
    @Test void twoColumnsReadDownTheLeftBeforeTheRightEvenWhenRightStartsHigher(){
        List<Word> words=List.of(w("right-one",210,20,75),w("left-one",20,30,70),w("left-two",20,47,70),w("right-two",210,37,75));
        var layout=new GeometricLayoutEngine().analyze(white(340,180),words);assertTrue(layout.tables().isEmpty());assertEquals(2,layout.blocks().size());
        assertTrue(layout.blocks().get(0).text().startsWith("left-one"));assertTrue(layout.blocks().get(1).text().startsWith("right-one"));
    }
    @Test void lineScoresCannotBecomeIndependentWordConfidence() throws Exception {
        OcrEngine engine=new OcrEngine(){public String id(){return "line-scored";}public Result recognize(Request r){return new Result(id(),List.of(new Word("12.50",99,new Box(20,20,40,12),1,1,1,1,ConfidenceScope.LINE,Granularity.WORD)));}};
        var output=new OcrPipeline(engine,List.of(),OcrOptions.defaults()).recognize(white(100,100),1,72,"eng",6);
        assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,output.evidence().fields().get(0).status());assertEquals(ConfidenceScope.LINE,output.evidence().fields().get(0).confidenceScope());
    }
    @Test void tsvCarriesExplicitWordAlignmentAndLineScoreProvenance() throws Exception {
        String tsv="level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\tconfidence_scope\tgranularity\n5\t1\t1\t1\t1\t1\t20\t20\t30\t12\t98.25\tValue\tLINE\tWORD\n";
        var result=TsvCommandEngine.parse("paddle",tsv);assertEquals(ConfidenceScope.LINE,result.words().get(0).confidenceScope());assertEquals(Granularity.WORD,result.words().get(0).granularity());assertEquals(98.25,result.words().get(0).confidence());
    }
    @Test void spanningNeuralLineIsNotInventedAsOneCellsValue(){
        var words=new java.util.ArrayList<>(tableWords().subList(0,3));
        words.add(new Word("Tea 2 12.50",98,new Box(30,70,260,12),1,1,2,1,ConfidenceScope.LINE,Granularity.LINE));
        var layout=new GeometricLayoutEngine().analyze(ruled(false),words);
        assertEquals(1,layout.tables().size());
        var grid=layout.tables().get(0);
        for(int col=0;col<3;col++)assertEquals("",grid.asTable().cell(1,col));
        assertTrue(layout.blocks().stream().anyMatch(b->b.kind()==OcrLayout.Kind.TEXT&&b.text().equals("Tea 2 12.50")));
        assertTrue(layout.warnings().stream().anyMatch(w->w.contains("unassigned to cells")));
    }
    @Test void ruledStructureSurvivesWhenEveryNeuralRowCrossesCells(){
        var layout=new GeometricLayoutEngine().analyze(ruled(false),List.of(
                new Word("Item Qty Amount",99,new Box(30,30,260,12),1,1,1,1,ConfidenceScope.LINE,Granularity.LINE),
                new Word("Tea 2 12.50",98,new Box(30,70,260,12),1,1,2,1,ConfidenceScope.LINE,Granularity.LINE)));
        assertEquals(1,layout.tables().size());assertEquals(9,layout.tables().get(0).cells().size());
        assertTrue(layout.tables().get(0).cells().stream().allMatch(c->c.text().isEmpty()));
        assertEquals(2,layout.blocks().stream().filter(b->b.kind()==OcrLayout.Kind.TEXT).flatMap(b->b.tokenIndices().stream()).count());
    }
    @Test void faintRulingAgainstLightPaperRetainsActualGrid(){
        var image=ruled(false);
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
            int gray=(image.getRGB(x,y)&255)<120?145:241;
            image.setRGB(x,y,gray*0x010101);
        }
        var grid=new GeometricLayoutEngine().analyze(image,tableWords()).tables().get(0);
        assertEquals(OcrLayout.Kind.RULED_TABLE,grid.kind());assertEquals(3,grid.rows());
        assertEquals("12.50",grid.asTable().cell(1,2));
    }
    @Test void uniformGrayPageDoesNotBecomeARuledGrid(){
        var image=white(340,180);
        var g=image.createGraphics();g.setColor(new Color(150,150,150));g.fillRect(0,0,340,180);g.dispose();
        var layout=new GeometricLayoutEngine().analyze(image,List.of(w("single",30,30,50),w("note",30,55,35)));
        assertTrue(layout.tables().isEmpty());
    }
    @Test void quarterTurnRoundTripMapsBackToTheSourcePage(){
        var prepared=OcrPreprocessor.prepare(white(200,100),144,OcrOptions.defaults(),new OcrImageOptions(1,false,List.of()));
        assertEquals(100,prepared.image().getWidth());assertEquals(200,prepared.image().getHeight());
        var source=prepared.sourceBox(new Box(20,30,10,40));assertEquals(15,source.x(),.001);assertEquals(35,source.y(),.001);assertEquals(20,source.width(),.001);assertEquals(5,source.height(),.001);
    }
    @Test void perspectiveCorrectionPreservesTheProvidedSourceCorners(){
        var corners=List.of(new OcrImageOptions.Point(20,10),new OcrImageOptions.Point(180,20),new OcrImageOptions.Point(160,130),new OcrImageOptions.Point(30,120));
        var prepared=OcrPreprocessor.prepare(white(200,150),72,OcrOptions.defaults(),new OcrImageOptions(0,false,corners));
        var mapped=prepared.sourcePolygon(new Box(0,0,prepared.image().getWidth(),prepared.image().getHeight()));
        for(int i=0;i<4;i++){assertEquals(corners.get(i).x(),mapped.get(i).x(),.001);assertEquals(corners.get(i).y(),mapped.get(i).y(),.001);}
        assertThrows(IllegalStateException.class,prepared::toOriginal);
    }
    @Test void crossedDocumentCornersAreRejected(){
        var corners=List.of(new OcrImageOptions.Point(0,0),new OcrImageOptions.Point(100,100),new OcrImageOptions.Point(100,0),new OcrImageOptions.Point(0,100));
        assertThrows(IllegalArgumentException.class,()->OcrPreprocessor.prepare(white(101,101),72,OcrOptions.defaults(),new OcrImageOptions(0,false,corners)));
    }
    @Test void illuminationNormalizationReducesBackgroundVariationAndKeepsInk(){
        var image=white(200,100);for(int y=0;y<100;y++)for(int x=0;x<200;x++){int v=150+x/3;image.setRGB(x,y,v*0x010101);}var g=image.createGraphics();g.setColor(Color.BLACK);g.fillRect(50,40,80,5);g.dispose();
        var output=OcrPreprocessor.prepare(image,72,OcrOptions.defaults(),OcrImageOptions.photo()).image();
        int before=Math.abs((image.getRGB(20,20)&255)-(image.getRGB(180,20)&255)),after=Math.abs((output.getRGB(20,20)&255)-(output.getRGB(180,20)&255));
        assertTrue(after<before);assertTrue((output.getRGB(70,42)&255)<40);
    }
}
