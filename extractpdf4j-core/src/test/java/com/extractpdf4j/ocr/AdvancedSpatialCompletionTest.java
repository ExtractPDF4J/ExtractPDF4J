package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

class AdvancedSpatialCompletionTest {
    static BufferedImage blank(int w,int h){var b=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=b.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.dispose();return b;}
    static void w(List<Word> words,String text,int x,int y,int width,int height,int block,int row,int i){
        words.add(new Word(text,97,new Box(x,y,width,height),block,1,row,i));
    }
    static void w(List<Word> words,String text,int x,int y,int width){w(words,text,x,y,width,12,1,words.size()+1,1);}
    private static void line(Graphics2D g,int x,int y,int x2,int y2){g.drawLine(x,y,x2,y2);}
    @Test void disconnectedNestedRulesDoNotSplitMergedParentCells(){
        var b=blank(620,420);var g=b.createGraphics();g.setColor(Color.BLACK);
        // A full-width merged header and a body row span. The disconnected
        // child's axes are not parent boundaries.
        line(g,20,20,580,20);line(g,20,70,580,70);line(g,220,220,580,220);line(g,20,380,580,380);
        line(g,20,20,20,380);line(g,580,20,580,380);line(g,220,70,220,380);
        for(int y:new int[]{100,145,190})line(g,280,y,530,y);
        for(int x:new int[]{280,405,530})line(g,x,100,x,190);
        g.dispose();
        var words=new ArrayList<Word>();
        w(words,"Summary",45,35,60);w(words,"Group",45,110,50);w(words,"Notes",250,250,50);
        w(words,"Name",300,110,36);w(words,"Count",435,110,42);w(words,"Alpha",300,155,40);w(words,"4",435,155,12);
        var result=AdvancedRuledTopology.reconstruct(b,words,OcrLayout.empty());
        assertEquals(1,result.tables().size(),result.toString());
        var outer=result.tables().get(0);assertEquals(3,outer.rows());assertEquals(2,outer.columns());
        assertTrue(outer.cells().stream().anyMatch(c->c.row()==0&&c.columnSpan()==2));
        assertTrue(outer.cells().stream().anyMatch(c->c.row()==1&&c.column()==0&&c.rowSpan()==2));
        assertEquals(1,result.nestedTables().size(),result.toString());
        var nested=result.nestedTables().get(0);
        assertEquals(2,nested.grid().rows());assertEquals(2,nested.grid().columns());assertEquals(outer.box(),nested.parentTable());
        var primary=outer.cells().stream().flatMap(c->c.tokenIndices().stream()).sorted().toList();
        assertEquals(IntStream.range(0,words.size()).boxed().toList(),primary);
        assertEquals(List.of(3,4,5,6),nested.grid().cells().stream().flatMap(c->c.tokenIndices().stream()).sorted().toList());
        // End-to-end opt-in wrapper cannot let a competing base grid
        // duplicate the child's primary ownership.
        var integrated=new SpatialLayoutReconstruction(new GeometricLayoutEngine()).analyze(b,words);
        assertEquals(1,integrated.tables().size(),integrated.toString());
        assertEquals(2,integrated.tables().get(0).columns(),integrated.toString());
        assertFalse(integrated.nestedTables().isEmpty());
        // OCR may miss a value altogether; a closed inner grid with three
        // observed cells still establishes topology, never the missing text.
        var sparse=AdvancedRuledTopology.reconstruct(b,words.subList(0,6),OcrLayout.empty());
        assertEquals(1,sparse.nestedTables().size());
        var absent=sparse.nestedTables().get(0).grid().cells().stream().filter(c->c.row()==1&&c.column()==1).findFirst().orElseThrow();
        assertTrue(absent.tokenIndices().isEmpty());assertTrue(absent.text().isEmpty());
    }
    @Test void partiallyMissingRuleIsNotEvidenceOfAMerge(){
        var b=blank(500,250);var g=b.createGraphics();g.setColor(Color.BLACK);
        for(int y:new int[]{20,100,220})line(g,20,y,460,y);
        line(g,20,20,20,220);line(g,460,20,460,220);
        line(g,240,20,240,55);line(g,240,100,240,220);g.dispose();
        var words=new ArrayList<Word>();w(words,"Header",40,35,60);w(words,"Amount",270,35,60);w(words,"Item",40,130,45);w(words,"45",270,130,20);
        var result=AdvancedRuledTopology.reconstruct(b,words,OcrLayout.empty());
        assertTrue(result.tables().isEmpty(),result.toString());
    }
    @Test void mixedOrientationRegionKeepsPageAndSourceGeometryUnchanged(){
        var b=blank(520,340);var words=new ArrayList<Word>();
        for(int row=1;row<=3;row++)for(int i=1;i<=3;i++)w(words,"Normal"+i,10+i*75,10+row*35,60,12,1,row,i);
        for(int row=1;row<=2;row++)for(int i=1;i<=3;i++)w(words,"Side"+i,330+row*40,20+i*65,12,48,2,row,i);
        var before=List.copyOf(words);
        var result=new SpatialLayoutReconstruction(new GeometricLayoutEngine()).analyze(b,words);
        var rotated=result.blocks().stream().filter(x->x.role().startsWith("LOCAL_ORIENTATION_CW_")).toList();
        assertEquals(1,rotated.size(),result.toString());assertEquals("LOCAL_ORIENTATION_CW_270",rotated.get(0).role());
        assertEquals(Set.of(9,10,11,12,13,14),new HashSet<>(rotated.get(0).tokenIndices()));
        assertEquals(before,words);
        assertEquals(IntStream.range(0,words.size()).boxed().toList(),result.blocks().stream().flatMap(x->x.tokenIndices().stream()).sorted().toList());
        assertTrue(result.warnings().stream().anyMatch(x->x.contains("cross-region reading order unresolved")));
        // Tesseract often returns one engine block per vertical line.
        var fragmented=new ArrayList<Word>(words);
        for(int i=12;i<15;i++){var a=fragmented.get(i);fragmented.set(i,new Word(a.text(),a.confidence(),a.box(),3,1,1,a.index()));}
        var second=new SpatialLayoutReconstruction(new GeometricLayoutEngine()).analyze(b,fragmented);
        assertEquals(1,second.blocks().stream().filter(x->x.role().equals("LOCAL_ORIENTATION_CW_270")&&x.tokenIndices().size()==6).count());
    }
    @Test void spanningHeadlineAndThreeColumnsDoNotInterleave(){
        var b=blank(850,380);var words=new ArrayList<Word>();
        w(words,"Spanning heading across all three regions",20,10,780,15,1,1,1);
        for(int row=1;row<=4;row++)for(int col=0;col<3;col++)for(int i=0;i<3;i++)
            w(words,List.of("Readable","prose","words").get(i),20+col*280+i*65,50+row*35,52,12,2+col,row,i+1);
        w(words,"Spanning closing note across all regions",20,250,780,15,5,1,1);
        var result=new SpatialLayoutReconstruction(new GeometricLayoutEngine()).analyze(b,words);
        var columns=result.blocks().stream().filter(x->x.role().equals("SPATIAL_COLUMN")).toList();
        assertEquals(3,columns.size(),result.toString());assertEquals(12,columns.get(0).tokenIndices().size());
        assertTrue(columns.get(0).box().x()<columns.get(1).box().x()&&columns.get(1).box().x()<columns.get(2).box().x());
        assertEquals("SPATIAL_SPANNING_BAND",result.blocks().get(0).role());
        assertEquals("SPATIAL_SPANNING_BAND",result.blocks().get(result.blocks().size()-1).role());
        assertTrue(result.tables().isEmpty());
        assertEquals(IntStream.range(0,words.size()).boxed().toList(),result.blocks().stream().flatMap(x->x.tokenIndices().stream()).sorted().toList());
    }
    @Test void explicitFormLabelsCannotBecomeProseColumns(){
        var words=new ArrayList<Word>();
        for(int row=1;row<=5;row++){
            w(words,"Account",10,row*30,50);w(words,"reference",70,row*30,55);w(words,"number:",140,row*30,60);
            w(words,"Selected",430,row*30,55);w(words,"value",495,row*30,35);w(words,"example",540,row*30,52);
        }
        var layout=new SpatialLayoutReconstruction(new GeometricLayoutEngine()).analyze(blank(700,230),words);
        assertTrue(layout.blocks().stream().noneMatch(b->b.role().equals("SPATIAL_COLUMN")));
    }
}
