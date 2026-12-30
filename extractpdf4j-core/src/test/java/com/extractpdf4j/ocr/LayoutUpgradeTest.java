package com.extractpdf4j.ocr;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class LayoutUpgradeTest {
    private static OcrLayout.Grid grid(int gap) {return grid(gap,0);}
    private static OcrLayout.Grid grid(int gap,int offset) {
        var image=new BufferedImage(330,230,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0,0,330,230);
        g.setColor(Color.BLACK);
        for(int y:new int[]{10,110,210})g.drawLine(10,y,310,y);
        for(int x:new int[]{10,310})g.drawLine(x,10,x,210);
        g.drawLine(120,10,120,60-gap);
        g.drawLine(120+offset,60+gap,120+offset,210);
        g.dispose();
        var words=List.of(new Word("Item",98,new Box(25,40,45,15),1,1,1,1),
                new Word("Units",98,new Box(160,40,45,15),1,1,1,2),
                new Word("Box",98,new Box(25,140,45,15),1,1,2,1));
        return new GeometricLayoutEngine().analyze(image,new Result("fixture",words)).tables().get(0);
    }

    @Test void fragmentedDividerKeepsColumnsAndWideGapKeepsSpan() {
        assertEquals(4,grid(4).cells().size());
        assertEquals(2,grid(4,2).cells().get(0).columnSpan());
        assertEquals(2,grid(25).cells().get(0).columnSpan());
    }

    private static OcrDocument.Page page(int n,boolean header,String invoice) {
        var cells=new ArrayList<OcrLayout.Cell>();
        for(int row=0;row<2;row++) {
            String[] values=header&&row==0?new String[]{"Item","Units","Price"}:
                    new String[]{"Parts","3","21.00"};
            for(int c=0;c<3;c++)cells.add(new OcrLayout.Cell(row,c,1,1,
                    new Box(c*100,row*20,100,20),values[c],List.of()));
        }
        var box=new Box(0,0,300,40);
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,box,2,3,cells,List.of());
        var layout=new OcrLayout(List.of(),List.of(grid),List.of());
        var evidence=new OcrEvidence(n,72,"fixture",List.of(),List.of(box),List.of(),layout);
        var fields=new ArrayList<OcrDocument.Field>();
        if(invoice!=null)fields.add(new OcrDocument.Field("invoice_number","Invoice",invoice,
                box,List.of(),98,false,"inline"));
        var type=n==1?OcrDocument.Type.INVOICE:OcrDocument.Type.UNKNOWN;
        return new OcrDocument.Page(n,new OcrDocument.Classification(type,List.of()),"",
                fields,List.of(),evidence);
    }

    @Test void chainUsesFirstHeaderButNeverCrossesConflictingIdentifier() {
        var doc=new OcrDocument(List.of(page(1,true,"A"),page(2,false,null),page(3,false,null),
                page(4,true,"A"),page(5,true,"B")));
        var seq=doc.tableSequences().get(0);
        assertEquals(4,seq.sourceTables().size());
        assertEquals(7,seq.rows().size());
        assertEquals(3,doc.structureLinks().size());
        assertEquals(1,seq.rows().get(6).rowIndex());
    }

    @Test void tiltedRowsStayInOneGrid() {
        var image=new BufferedImage(600,340,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0,0,600,340);
        g.setColor(Color.BLACK);
        g.setStroke(new java.awt.BasicStroke(3));
        for(int x:new int[]{40,290,560})g.drawLine(x,20,x,305);
        for(int y:new int[]{20,90,160,230,300})g.drawLine(40,y,560,y+4);
        g.dispose();
        var words=List.of(new Word("Item",98,new Box(60,45,45,15),1,1,1,1),
                new Word("Units",98,new Box(320,45,45,15),1,1,1,2),
                new Word("Box",98,new Box(60,120,45,15),1,1,2,1));
        var tables=new GeometricLayoutEngine().analyze(image,words).tables();
        assertEquals(1,tables.size());
        assertEquals(4,tables.get(0).rows());
        assertEquals(8,tables.get(0).cells().size());
    }

    @Test void adjacentProseLinesRemainTogetherAcrossOneColumn() {
        var image=new BufferedImage(600,340,BufferedImage.TYPE_INT_RGB);
        var words=new ArrayList<Word>();
        for(int y:new int[]{30,65,160,195})for(int x:new int[]{30,90,150})
            words.add(new Word("text",98,new Box(x,y,54,16),1,1,y,x));
        var blocks=new GeometricLayoutEngine().analyze(image,words).blocks();
        assertEquals(2,blocks.size());
        assertEquals(6,blocks.get(0).tokenIndices().size());
    }
    @Test void ruleInsideTokenIsOmittedOnlyFromDisplayText() {
        var image=new BufferedImage(400,240,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0,0,400,240);
        g.setColor(Color.BLACK);
        for(int x:new int[]{20,200,380})g.drawLine(x,20,x,220);
        for(int y:new int[]{20,120,220})g.drawLine(20,y,380,y);
        g.dispose();
        var words=List.of(new Word("West",90,new Box(40,50,60,30),1,1,1,1),
                new Word("|",90,new Box(115,50,5,30),1,1,1,2),
                new Word("|",41,new Box(194,50,10,30),1,1,1,3),
                new Word("Zone",95,new Box(240,50,70,30),1,1,1,4));
        var grid=new GeometricLayoutEngine().analyze(image,words).tables().get(0);
        assertEquals("West |",grid.cells().get(0).text());
        assertEquals(List.of(0,1,2),grid.cells().get(0).tokenIndices());
        assertTrue(grid.warnings().stream().anyMatch(s->s.contains("Vertical rule")));
    }

    @Test void shortPartialDuplicateOfCompleteRowBoundaryDoesNotShiftItems(){
        for(boolean fullWidth:List.of(false,true)){
            var image=new java.awt.image.BufferedImage(320,170,java.awt.image.BufferedImage.TYPE_BYTE_GRAY);
            var g=image.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,320,170);g.setColor(java.awt.Color.BLACK);
            for(int y:new int[]{20,55,90,125})g.drawLine(20,y,280,y);
            for(int x:new int[]{20,145,280})g.drawLine(x,20,x,125);
            g.drawLine(fullWidth?20:145,60,280,60);
            g.dispose();
            var words=List.of(new OcrEngine.Word("Item",95,new OcrEngine.Box(35,30,40,12),0,0,0,0),
                    new OcrEngine.Word("Amount",95,new OcrEngine.Box(170,30,50,12),0,0,0,1),
                    new OcrEngine.Word("Filter",95,new OcrEngine.Box(35,65,40,12),0,0,0,2),
                    new OcrEngine.Word("12.00",95,new OcrEngine.Box(185,65,40,12),0,0,0,3),
                    new OcrEngine.Word("Clamp",95,new OcrEngine.Box(35,100,40,12),0,0,0,4),
                    new OcrEngine.Word("8.00",95,new OcrEngine.Box(190,100,35,12),0,0,0,5));
            var grid=new GeometricLayoutEngine().analyze(image,words).tables().get(0);
            assertEquals(fullWidth?4:3,grid.rows());
            assertEquals("Filter",grid.asTable().cell(fullWidth?2:1,0));
        }
    }
}
