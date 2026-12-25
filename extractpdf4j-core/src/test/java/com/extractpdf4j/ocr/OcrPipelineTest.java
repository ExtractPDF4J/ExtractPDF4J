package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Ocr;
import com.extractpdf4j.parsers.OcrStreamParser;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.Test;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class OcrPipelineTest {
    private BufferedImage image() { return new BufferedImage(300,200,BufferedImage.TYPE_INT_RGB); }
    private Word word(String text,double confidence) { return new Word(text,confidence,new Box(20,30,60,20),1,1,1,1); }
    private OcrEngine engine(String id,List<Word> words) {
        return new OcrEngine() {
            public String id() {return id;}
            public Result recognize(Request r) {return new Result(id,words);}
        };
    }
    private OcrOptions options(int retries) { return new OcrOptions(false,false,false,75,retries,7,1000000,Content.PRINTED); }

    @Test void preservesFractionalConfidenceAndRejectsMalformedCoordinates() {
        String header="level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext\n";
        var words=Ocr.parseTsv(header+"5\t1\t1\t1\t1\t1\t5\t6\t10\t12\t96.75\t12.50\n"
                +"5\t1\t1\t1\t1\t2\tbad\t6\t10\t12\t88.1\twrong\n");
        assertEquals(1,words.size()); assertEquals(96.75,words.get(0).confidence,0.0001);
        assertEquals(97,words.get(0).conf);
        var unknown=Ocr.parseTsv(header+"5\t1\t1\t1\t1\t1\t5\t6\t10\t12\tNaN\tvalue\n");
        assertEquals(-1,unknown.get(0).confidence);
    }
    @Test void disagreementFlagsReviewAndDoesNotChangeTheAmount() throws Exception {
        var output=new OcrPipeline(engine("primary",List.of(word("12.50",40))),
                List.of(engine("other",List.of(new Word("1250",99,new Box(1,1,10,10),1,1,1,1)))),options(1))
                .recognize(image(),2,144,"eng",6);
        assertEquals("12.50",output.words().get(0).text());
        var field=output.evidence().fields().get(0);
        assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,field.status());
        assertEquals(2,field.observations().size());
        assertEquals(new Box(10,15,30,10),field.sourceBox());
        assertTrue(output.evidence().requiresReview());
        assertTrue(OcrEvidenceJson.export(List.of(output.evidence())).contains("REVIEW_REQUIRED"));
    }
    @Test void retriesAreBudgetedAndFailedRetriesRemainVisible() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        OcrEngine failing=new OcrEngine() {
            public String id(){return "failing";}
            public Result recognize(Request r)throws IOException {calls.incrementAndGet();throw new IOException("unavailable");}
        };
        var output=new OcrPipeline(engine("primary",List.of(word("a",10),word("b",20),word("c",30))),
                List.of(failing),options(1)).recognize(image(),1,72,"eng",6);
        assertEquals(1,calls.get());assertEquals(3,output.words().size());
        assertTrue(output.evidence().fields().stream().allMatch(f->f.status()==OcrEvidence.Status.REVIEW_REQUIRED));
        assertFalse(output.evidence().warnings().isEmpty());
    }
    @Test void agreeingHighConfidenceRetryConfirmsWithoutReplacingRawEvidence() throws Exception {
        var other=engine("other",List.of(new Word("12.50",95,new Box(0,0,10,10),1,1,1,1)));
        var output=new OcrPipeline(engine("primary",List.of(word("12.50",40))),List.of(other),options(1))
                .recognize(image(),1,72,"eng",6);
        assertEquals(OcrEvidence.Status.CONFIRMED,output.evidence().fields().get(0).status());
        assertEquals(40,output.evidence().fields().get(0).confidence());
    }
    @Test void handwritingRequiresAnExplicitlyCapableProvider() {
        var config=options(0).withContent(Content.HANDWRITTEN);
        assertThrows(IOException.class,()->new OcrPipeline(engine("printed",List.of()),List.of(),config)
                .recognize(image(),1,72,"eng",6));
        assertFalse(new TesseractOcrEngine().supportedContent().contains(Content.HANDWRITTEN));
        assertTrue(new PaddleOcrEngine().supportedContent().contains(Content.MIXED));
    }
    @Test void missingProviderFailsRatherThanFallingBackSilently() {
        String old=System.getProperty("extractpdf4j.ocr.engine");
        try {System.setProperty("extractpdf4j.ocr.engine","not-installed");assertThrows(IllegalArgumentException.class,OcrEngines::configured);}
        finally {if(old==null)System.clearProperty("extractpdf4j.ocr.engine");else System.setProperty("extractpdf4j.ocr.engine",old);}
    }
    @Test void coordinateTransformIncludesCropOffsetAndPointScaling() {
        var prepared=new OcrPreprocessor.Prepared(image(),AffineTransform.getTranslateInstance(20,40),144,0);
        assertEquals(new Box(15,25,10,20),prepared.sourceBox(new Box(10,10,20,40)));
        var t=prepared.toOriginal();t.translate(999,999);
        assertEquals(new Box(15,25,10,20),prepared.sourceBox(new Box(10,10,20,40)));
    }
    @Test void deskewCorrectsSmallRotationAndRetainsAnInverseMapping() {
        BufferedImage source=new BufferedImage(400,300,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=source.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,400,300);
        g.rotate(Math.toRadians(2),200,150);g.setColor(Color.BLACK);
        for(int y=50;y<250;y+=30)g.fillRect(50,y,280,3);
        g.dispose();
        var prepared=OcrPreprocessor.prepare(source,144,OcrOptions.quality());
        assertEquals(-2,prepared.angle(),0.5);
        assertFalse(prepared.toOriginal().isIdentity());
        assertTrue(prepared.sourceBox(new Box(50,50,100,20)).width()>0);
    }

    @Test void invalidRetryGeometryCannotConfirmAField() throws Exception {
        var invalid=engine("invalid",List.of(new Word("12.50",99,new Box(500,500,10,10),1,1,1,1)));
        var output=new OcrPipeline(engine("primary",List.of(word("12.50",40))),List.of(invalid),options(1))
                .recognize(image(),1,72,"eng",6);
        assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,output.evidence().fields().get(0).status());
        assertFalse(output.evidence().warnings().isEmpty());
    }

    @Test void pixelBudgetIsEnforcedBeforeExtraImagesAreAllocated() {
        var config=new OcrOptions(true,true,true,75,1,7,100,Content.PRINTED);
        assertThrows(IllegalArgumentException.class,()->OcrPreprocessor.prepare(image(),72,config));
    }
    @Test void tableRegionExcludesMetadataAndPrintedFooter() {
        List<Word> words=List.of(w("Title",0,0),w("Date",10,40),w("Description",60,40),w("Debit",140,40),w("Balance",220,40),
                w("01/01",10,60),w("Shop",60,60),w("10.00",140,60),w("90.00",220,60),w("continuation",60,75),w("Footer",10,120));
        var regions=TableRegionDetector.detect(words);assertEquals(1,regions.size());
        assertTrue(regions.get(0).contains(145,65));assertTrue(regions.get(0).contains(65,80));assertFalse(regions.get(0).contains(10,120));
        assertTrue(TableRegionDetector.detect(List.of(w("Photo",10,10))).isEmpty());
    }
    private Word w(String text,int x,int y){return new Word(text,90,new Box(x,y,30,10),1,1,y,1);}
    @Test void parserUsesInjectedProviderAndExportsRawEvidence() throws Exception {
        try(PDDocument doc=new PDDocument()) {
            doc.addPage(new PDPage());
            var parser=new OcrStreamParser().dpi(72).ocrEngine(engine("test-provider",List.of(w("Example",20,30))))
                    .ocrOptions(options(0));
            assertEquals("Example",parser.parse(doc).get(0).cell(0,0));
            assertEquals("test-provider",parser.ocrEvidence().get(0).engine());
            assertEquals(1,parser.ocrEvidence().get(0).page());
        }
    }
    @Test void hybridRetainsEvidenceForSelectedPagesAndClearsBetweenDocuments(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        var path=temp.resolve("two-pages.pdf");
        try(PDDocument doc=new PDDocument()) {
            doc.addPage(new PDPage());doc.addPage(new PDPage());doc.save(path.toFile());
        }
        var parser=new com.extractpdf4j.parsers.HybridParser(path.toString()).dpi(72)
                .ocrEngine(engine("test-provider",List.of(w("Example",20,30))));
        parser.pages("1,2").parse();
        assertEquals(List.of(1,2),parser.ocrEvidence().stream().map(OcrEvidence::page).toList());
        parser.pages("1").parse();
        assertEquals(List.of(1),parser.ocrEvidence().stream().map(OcrEvidence::page).toList());
    }

    @Test void blankRecognitionIsMarkedForReview() throws Exception {
        var output=new OcrPipeline(engine("empty",List.of()),List.of(),options(0)).recognize(image(),1,72,"eng",6);
        assertTrue(output.evidence().requiresReview());
    }
}
