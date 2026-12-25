package com.extractpdf4j.ocr;

import com.extractpdf4j.parsers.IntelligentOcrParser;
import org.junit.jupiter.api.Test;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrRecoveryIntelligenceTest {
    private static BufferedImage image(){
        var im=new BufferedImage(800,400,BufferedImage.TYPE_INT_RGB);var g=im.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,800,400);g.setColor(Color.BLACK);g.setFont(new Font("SansSerif",Font.PLAIN,28));
        g.drawString("Invoice number: TEST-1",30,70);g.drawString("Total: $50.00",30,120);g.dispose();return im;
    }
    private static Word word(String text,int y,double conf){return new Word(text,conf,new Box(30,y,250,18),1,1,y,1);}
    @Test void enhancedImagePreservesOriginalAndBoundedScale(){
        var im=image();int color=im.getRGB(50,50);
        try(var a=OcrImageEnhancement.enhance(im,OcrImageEnhancement.Strategy.DETAIL,true,2_000_000)){
            assertEquals(1600,a.image().getWidth());assertEquals(800,a.image().getHeight());assertEquals(2,a.scaleX());assertEquals(color,im.getRGB(50,50));
        }
        try(var a=OcrImageEnhancement.enhance(im,OcrImageEnhancement.Strategy.LOCAL_CONTRAST,true,400_000)){
            assertEquals(800,a.image().getWidth());assertEquals(1,a.scaleX());
        }
    }
    @Test void recoversEmptyPrimaryWithEvidenceAndReview() throws Exception{
        AtomicInteger calls=new AtomicInteger();
        OcrEngine provider=new OcrEngine(){public String id(){return "fixture";}public Result recognize(Request r){
            calls.incrementAndGet();return new Result(id(),r.psm()==6?List.of():List.of(word("Invoice number: TEST-1",30,96),word("Total: $50.00",65,95)));
        }};
        var parsed=new IntelligentOcrParser().dpi(72).psm(6).ocrEngine(provider).ocrOptions(OcrOptions.defaults()).visualArtifacts(false).parseDocument(image(),72);
        var p=parsed.pages().get(0);
        assertEquals(2,calls.get());assertEquals(2,p.recoveryAttempts().size());assertEquals("ORIGINAL_EMPTY",p.recoveryAttempts().get(0).strategy());
        assertTrue(p.recoveryAttempts().get(1).selected());assertTrue(p.requiresReview());assertEquals("TEST-1",p.fields().get(0).value());
        assertTrue(OcrDocumentJson.export(parsed).contains("\"recoveryAttempts\""));
    }
    @Test void neverOverwritesNonemptyWeakPrimaryAndRoutesOptionalNeural() throws Exception{
        AtomicInteger neuralCalls=new AtomicInteger();
        OcrEngine printed=new OcrEngine(){public String id(){return "fixture";}public Result recognize(Request r){
            return new Result(id(),List.of(word("Invoice number: ORIGINAL",30,35),word("Total: $50.00",65,35),word("Note: RAW",100,35)));}};
        OcrEngine neural=new OcrEngine(){public String id(){return "neural";}public Set<Content> supportedContent(){return Set.of(Content.MIXED);}public Result recognize(Request r){
            neuralCalls.incrementAndGet();assertEquals(Content.MIXED,r.content());return new Result(id(),List.of(word("Invoice number: CANDIDATE",30,99)));}};
        var p=new IntelligentOcrParser().ocrEngine(printed).ocrOptions(OcrOptions.defaults()).neuralRecovery(neural).visualArtifacts(false).parseDocument(image(),72).pages().get(0);
        assertEquals(1,neuralCalls.get());assertEquals("ORIGINAL",p.fields().get(0).value());assertEquals(2,p.recoveryAttempts().size());
        assertTrue(p.recoveryAttempts().stream().noneMatch(OcrPageRecovery.Attempt::selected));assertTrue(p.recoveryAttempts().get(1).fields().stream().anyMatch(f->f.value().equals("CANDIDATE")));
        assertTrue(p.requiresReview());
    }
    @Test void twoAgreeingRecoveryPassesCanPromoteAdditionalObservedFields()throws Exception{
        OcrEngine provider=new OcrEngine(){public String id(){return "fixture";}public Result recognize(Request r){
            var base=word("Invoice number: TEST-1",30,50);
            var second=word("Subtotal: $45.00",65,50);
            var third=word("Tax: $5.00",95,50);
            if(r.psm()==6)return new Result(id(),List.of(base,second,third));
            var observed=List.of(base,second,third,word("Total: $50.00",125,95));
            double scale=r.dpi()/72.0;
            return new Result(id(),observed.stream().map(w->new Word(w.text(),w.confidence(),new Box(w.box().x()*scale,w.box().y()*scale,w.box().width()*scale,w.box().height()*scale),1,1,w.line(),1)).toList());
        }};
        var p=new IntelligentOcrParser().ocrEngine(provider).psm(6).ocrOptions(OcrOptions.defaults()).visualArtifacts(false).parseDocument(image(),72).pages().get(0);
        assertEquals(3,p.recoveryAttempts().size());assertTrue(p.recoveryAttempts().stream().anyMatch(OcrPageRecovery.Attempt::selected));
        assertTrue(p.fields().stream().anyMatch(f->f.key().equals("total")&&f.value().equals("$50.00")));
        assertTrue(p.fields().stream().allMatch(OcrDocument.Field::requiresReview));
    }
    @Test void batchResultsAreIndependentAndErrorsDoNotExposePaths()throws Exception{
        var dir=java.nio.file.Files.createTempDirectory("epdf-batch-test-");
        try{
            var good=dir.resolve("fictional.png");javax.imageio.ImageIO.write(image(),"png",good.toFile());
            var missing=dir.resolve("not-found.png");
            OcrEngine provider=new OcrEngine(){public String id(){return "fixture";}public Result recognize(Request r){return new Result(id(),List.of(word("Invoice number: TEST-1",30,95)));}};
            var results=new java.util.ArrayList<OcrBatchProcessor.Result>();
            OcrBatchProcessor.process(List.of(good,missing),2,Duration.ofSeconds(10),path->new IntelligentOcrParser(path.toString()).dpi(72).ocrEngine(provider).ocrOptions(OcrOptions.defaults()).pageRecovery(false).visualArtifacts(false),results::add);
            assertEquals(2,results.size());assertTrue(results.stream().anyMatch(r->r.inputIndex()==0&&r.success()));
            assertTrue(results.stream().anyMatch(r->r.inputIndex()==1&&"PROCESSING_FAILED".equals(r.errorCode())));
        }finally{try(var files=java.nio.file.Files.list(dir)){for(var path:files.toList())java.nio.file.Files.deleteIfExists(path);}java.nio.file.Files.deleteIfExists(dir);}
    }
    @Test void visualLabelConfusionsAreCanonicalizedButValuesRemainObserved(){
        var p=new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",List.of(
                field("Custorner name: EXAMPLE PERSON",20),field("‘Invoice number: TEST-707,",50),field("Custom serial code: STR-1",80)),List.of(),List.of()));
        var map=p.fields().stream().collect(java.util.stream.Collectors.toMap(OcrDocument.Field::key,f->f));
        assertEquals("EXAMPLE PERSON",map.get("customer_name").value());
        assertEquals("Custorner name",map.get("customer_name").label());assertTrue(map.get("customer_name").requiresReview());
        assertEquals("TEST-707,",map.get("invoice_number").value());assertTrue(map.get("invoice_number").requiresReview());
        assertEquals("STR-1",map.get("custom_serial_code").value());
    }
    @Test void empiricalConfidenceRequiresMatchingWordEvidenceAndSupport(){
        var p=new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",List.of(field("Invoice number: TEST-1",20)),List.of(),List.of()));
        var profile=new OcrConfidenceProfile("fixture-training","fixture","v1","synthetic-test",List.of(new OcrConfidenceProfile.Bin(90,101,50,45)));
        var estimate=profile.estimate(p,p.fields().get(0)).orElseThrow();
        assertEquals(.9,estimate.empiricalAccuracy(),.0001);assertEquals(50,estimate.samples());assertTrue(estimate.lower95()<.9);assertTrue(estimate.upper95()>.9);
        var undersampled=new OcrConfidenceProfile("fixture-training","fixture","v1","synthetic-test",List.of(new OcrConfidenceProfile.Bin(90,101,2,2)));
        assertTrue(undersampled.estimate(p,p.fields().get(0)).isEmpty());
        assertTrue(OcrDocumentJson.export(new OcrDocument(List.of(p)),profile).contains("\"empiricalCalibration\""));
    }
    @Test void spreadsheetFormulaCandidatesAreEscapedWithoutChangingJsonValues(){
        assertEquals("'=SUM(A1:A2)",OcrDocumentExports.safeCell("=SUM(A1:A2)"));
        assertEquals("ordinary text",OcrDocumentExports.safeCell("ordinary text"));
    }
    @Test void repeatedMarginTextRemainsSourceLinked(){
        var p1=new OcrDocumentAnalyzer().analyze(new OcrEvidence(1,72,"fixture",List.of(
                field("SYNTHETIC STATEMENT",20),field("First row",50),field("Second row",80),field("Page 1 of 2",200)),List.of(),List.of()));
        var p2=new OcrDocumentAnalyzer().analyze(new OcrEvidence(2,72,"fixture",List.of(
                field("SYNTHETIC STATEMENT",20),field("Third row",50),field("Fourth row",80),field("Page 2 of 2",200)),List.of(),List.of()));
        var zones=new OcrDocument(List.of(p1,p2)).repeatedMarginCandidates();
        assertEquals(2,zones.size());assertTrue(zones.stream().allMatch(z->z.occurrences().size()==2&&z.requiresReview()));
    }
    private static OcrEvidence.Field field(String value,int y){return new OcrEvidence.Field(value,new Box(10,y,150,10),98,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture");}
    @Test void scriptModelRoutingDoesNotInventUnavailableLanguages()throws Exception{
        assertEquals("ben+eng",OcrScriptRouting.select("Bengali",11,Set.of("eng","ben")).language());
        assertEquals("eng",OcrScriptRouting.select("Arabic",10,Set.of("eng")).language());
        assertThrows(IOException.class,()->OcrScriptRouting.select("Bengali",12,Set.of("fra")));
    }
    @Test void rtlLogicalOrderDoesNotReverseNumbers(){
        var words=List.of(new Word("123",99,new Box(10,20,20,10),1,1,1,1),
                new Word("456",99,new Box(40,20,20,10),1,1,1,2),
                new Word("المريض",99,new Box(80,20,60,10),1,1,1,3),
                new Word("اسم",99,new Box(150,20,30,10),1,1,1,4));
        assertEquals(List.of(3,2,0,1),OcrTextOrder.logical(List.of(0,1,2,3),words));
    }
    @Test void unlabelledEntitiesRetainRawTextAndTokenIndices(){
        var fields=List.of(new OcrEvidence.Field("Contact example@example.invalid",new Box(10,10,160,15),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"),
                new OcrEvidence.Field("IBAN GB82 WEST 1234 5698 7654 32",new Box(10,40,300,15),95,OcrEvidence.Status.SINGLE_PASS,List.of(),"fixture"));
        var e=new OcrEvidence(1,72,"fixture",fields,List.of(),List.of());
        var entities=OcrEntityExtractor.extract(e);
        assertTrue(entities.stream().anyMatch(x->x.kind()==OcrEntityExtractor.Kind.EMAIL&&x.observedText().equals("example@example.invalid")&&x.tokenIndices().equals(List.of(0))));
        assertTrue(entities.stream().anyMatch(x->x.kind()==OcrEntityExtractor.Kind.IBAN&&x.validation().equals("CHECKSUM_MATCH")&&x.tokenIndices().equals(List.of(1))));
        assertFalse(OcrEntityExtractor.ibanChecksum("GB81WEST12345698765432"));
    }
    @Test void subprocessErrorsAreNotBlankSuccessAndTimeoutIsBounded()throws Exception{
        String javaBin=java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString();
        var command=List.of(javaBin,"-cp",System.getProperty("java.class.path"),Child.class.getName(),"exit");
        var engine=new TsvCommandEngine("exit",command,Set.of(Content.PRINTED),Duration.ofSeconds(5));
        assertThrows(IOException.class,()->engine.recognize(new Request(image(),1,72,"eng",6,Content.PRINTED)));
        var sleeping=new TsvCommandEngine("timeout",List.of(javaBin,"-cp",System.getProperty("java.class.path"),Child.class.getName(),"sleep"),Set.of(Content.PRINTED),Duration.ofMillis(150));
        assertThrows(IOException.class,()->sleeping.recognize(new Request(image(),1,72,"eng",6,Content.PRINTED)));
    }
    public static class Child {
        public static void main(String[] args)throws Exception{if(args[0].equals("sleep"))Thread.sleep(30_000);else System.exit(7);}
    }
}
