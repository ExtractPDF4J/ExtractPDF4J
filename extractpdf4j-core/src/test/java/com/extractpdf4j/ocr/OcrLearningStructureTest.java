package com.extractpdf4j.ocr;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;
import static org.junit.jupiter.api.Assertions.*;

class OcrLearningStructureTest {
    @TempDir Path dir;
    static Box b(double x,double y,double w,double h){return new Box(x,y,w,h);}
    static Word w(String s,int x,int y){return new Word(s,90,b(x,y,14,8),0,0,0,0);}
    static BufferedImage blank(int w,int h){var im=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=im.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.dispose();return im;}
    @Test void learnedCoefficientsRoundTripAndRejectMalformedModel()throws Exception{
        var model=OcrLinearModel.train("test_v1",List.of(new OcrLinearModel.Sample("A",new double[]{0,1}),new OcrLinearModel.Sample("A",new double[]{0,0}),new OcrLinearModel.Sample("A",new double[]{.2,.2}),new OcrLinearModel.Sample("A",new double[]{.1,.3}),new OcrLinearModel.Sample("B",new double[]{3,4}),new OcrLinearModel.Sample("B",new double[]{4,4}),new OcrLinearModel.Sample("B",new double[]{3.5,4.5}),new OcrLinearModel.Sample("B",new double[]{4.1,3.5})),50,29);
        var file=dir.resolve("model.tsv");model.save(file);
        var read=OcrLinearModel.load(file,"test_v1",2);
        assertEquals("B",read.predict(new double[]{3.9,4.1}).label());assertEquals(model.predict(new double[]{0,.3}),read.predict(new double[]{0,.3}));
        assertThrows(IOException.class,()->OcrLinearModel.load(file,"wrong",2));assertThrows(IllegalArgumentException.class,()->read.predict(new double[]{Double.NaN,0}));
    }
    @Test void regionFeaturesDistinguishVisibleGridFromBlank(){
        var image=blank(200,120);double[] empty=OcrRegionFeatures.extract(image);var g=image.createGraphics();g.setColor(Color.BLACK);for(int x=10;x<200;x+=35)g.drawLine(x,10,x,110);for(int y=10;y<115;y+=25)g.drawLine(10,y,185,y);g.dispose();
        var grid=OcrRegionFeatures.extract(image);assertNotEquals(empty[4],grid[4]);assertTrue(grid[12]>empty[12]);
    }
    @Test void nativeSemanticFeaturesActuallyUseVisualEvidence(){
        var image=blank(200,100);var tokens=List.of(new OcrNativeMultimodalModel.Token(0,20,50,200,200,"Total"),new OcrNativeMultimodalModel.Token(1,400,50,650,200,"$42"));
        var first=OcrNativeMultimodalModel.features(image,tokens,1);var g=image.createGraphics();g.setColor(Color.BLACK);g.fillRect(80,5,40,14);g.dispose();
        var second=OcrNativeMultimodalModel.features(image,tokens,1);assertNotEquals(first[11],second[11]);assertEquals(first[0],second[0]);
        assertThrows(IOException.class,()->OcrNativeMultimodalModel.parse("0\t0\t0\t1001\t1000\tYQ=="));
    }
    @Test void nestedGridKeepsOriginalParentAndTokenOrder(){
        var image=blank(300,240);var g=image.createGraphics();g.setColor(Color.BLACK);g.setStroke(new BasicStroke(2));
        for(int x:new int[]{40,100,160})g.drawLine(x,60,x,140);for(int y:new int[]{60,100,140})g.drawLine(40,y,160,y);g.dispose();
        var words=List.of(w("a",52,72),w("b",113,72),w("c",52,114),w("d",113,114));
        var parent=new Grid(Kind.RULED_TABLE,b(10,10,270,210),1,1,List.of(new Cell(0,0,1,1,b(10,10,270,210),"a b c d",List.of(0,1,2,3))),List.of());
        var primary=new OcrLayout(List.of(new Block(Kind.RULED_TABLE,parent.box(),"a b c d",List.of(0,1,2,3),0)),List.of(parent),List.of());
        var layout=new OcrHierarchicalLayoutEngine((im,ws)->primary).analyze(image,words);
        assertEquals(primary.blocks(),layout.blocks());assertEquals(primary.tables(),layout.tables());
        assertEquals(1,layout.nestedTables().size());var nested=layout.nestedTables().get(0).grid();
        assertEquals(2,nested.rows());assertEquals(2,nested.columns());assertEquals(List.of(0,1,2,3),nested.cells().stream().flatMap(c->c.tokenIndices().stream()).sorted().toList());
        var mapped=layout.mapGeometry(z->new Box(z.x()*2,z.y()*2,z.width()*2,z.height()*2),z->List.of());
        assertEquals(nested.box().width()*2,mapped.nestedTables().get(0).grid().box().width());
    }
    @Test void uniqueFootnoteAndCaptionLinksAreReviewOnly(){
        var blocks=List.of(new Block(Kind.TEXT,b(10,20,200,12),"Details [2]",List.of(0),0),new Block(Kind.TEXT,b(10,145,140,12),"Table 1: costs",List.of(1),1),
                new Block(Kind.TEXT,b(10,280,200,14),"[2] Fictional note",List.of(2),2,"footnote"));
        var grid=new Grid(Kind.RULED_TABLE,b(10,165,180,60),2,2,List.of(),List.of());
        var ev=new OcrEvidence(1,72,"test",List.of(),List.of(grid.box()),List.of(),new OcrLayout(blocks,List.of(grid),List.of()));
        var p=new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.FORM,List.of()),"",List.of(),List.of(),ev);
        var d=new OcrDocument(List.of(p));var links=d.structureLinks();assertEquals(2,links.size());assertTrue(links.stream().allMatch(OcrStructureGraph.Link::requiresReview));
        assertTrue(OcrDocumentJson.export(d).contains("FOOTNOTE_REFERENCE"));
    }
    @Test void boundedPoolHandlesParallelWorkAndReapsIdleChildren()throws Exception{
        try{Assumptions.assumeTrue(new ProcessBuilder("python3","--version").start().waitFor()==0);}catch(IOException e){Assumptions.assumeTrue(false);}
        Path script=dir.resolve("worker.py");
        Files.writeString(script,"""
                import sys,time
                tab=bytes([9]);nl=bytes([10])
                data=tab.join([b'level',b'page_num',b'block_num',b'par_num',b'line_num',b'word_num',b'left',b'top',b'width',b'height',b'conf',b'text'])+nl+tab.join([b'5',b'1',b'1',b'1',b'1',b'1',b'1',b'1',b'2',b'2',b'90',b'ok'])+nl
                for line in sys.stdin:
                    time.sleep(.003)
                    sys.stdout.buffer.write(('OK'+chr(9)+str(len(data))+chr(10)).encode()+data)
                    sys.stdout.buffer.flush()
                """);
        var request=new Request(blank(50,50),1,72,"eng",7,Content.PRINTED);
        var threads=Executors.newFixedThreadPool(4);
        try(var pool=new OcrWorkerPool(List.of("python3",script.toString()),Duration.ofSeconds(10),2,4,100000,Duration.ofSeconds(1))){
            List<Future<String>> jobs=new ArrayList<>();for(int i=0;i<120;i++)jobs.add(threads.submit(()->pool.recognize("fake",request).words().get(0).text()));
            for(var f:jobs)assertEquals("ok",f.get(10,TimeUnit.SECONDS));
            var m=pool.metrics();assertEquals(120,m.completed());assertEquals(0,m.failed());assertEquals(0,m.admittedPixels());assertTrue(m.peakPixels()<=10000);assertTrue(m.runningWorkers()<=2);
            assertThrows(IOException.class,()->pool.recognize("fake",new Request(blank(400,400),1,72,"eng",7,Content.PRINTED)));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(pool.metrics().runningWorkers()>0&&System.nanoTime()<deadline)Thread.sleep(100);
            assertEquals(0,pool.metrics().runningWorkers());assertEquals("ok",pool.recognize("fake",request).words().get(0).text());
            System.out.println("pool protocol diagnostic: "+m);
        }finally{threads.shutdownNow();}
    }
}
