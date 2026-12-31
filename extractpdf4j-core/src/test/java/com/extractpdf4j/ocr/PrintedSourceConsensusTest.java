package com.extractpdf4j.ocr;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class PrintedSourceConsensusTest {
    static OcrEvidence page(int psm,boolean missing){
        var fs=new ArrayList<OcrEvidence.Field>();var boxes=new ArrayList<Box>();
        for(int i=0;i<20-(missing?2:0);i++){
            Box b=new Box(10+30*i,30,14,10);String t="word"+i;
            fs.add(new OcrEvidence.Field(t,b,95,OcrEvidence.Status.SINGLE_PASS,List.of(new OcrEvidence.Observation("fixture",t,95,psm)),"fixture"));boxes.add(b);
        }
        return new OcrEvidence(1,72,"fixture",fs,List.of(),List.of(),OcrLayout.empty(),boxes);
    }
    @Test void independentlySegmentedPageRetainsRawEvidenceAndRefusesLowCoverage(){
        var first=page(3,false);var a=OcrPageOrientationRecovery.confirmUpright(first,page(4,false)).orElseThrow();
        assertEquals(first.fields().stream().map(OcrEvidence.Field::rawText).toList(),a.fields().stream().map(OcrEvidence.Field::rawText).toList());
        assertTrue(a.fields().stream().allMatch(f->f.status()==OcrEvidence.Status.CONFIRMED&&f.observations().size()==2));
        assertTrue(OcrPageOrientationRecovery.confirmUpright(first,page(4,true)).isEmpty());
    }
    static BufferedImage glyph(boolean caret){
        var image=new BufferedImage(35,30,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,35,30);g.setColor(Color.BLACK);g.setStroke(new BasicStroke(2));
        g.drawLine(6,19,17,8);g.drawLine(17,8,28,19);
        if(!caret){g.drawLine(6,9,28,19);g.drawLine(17,6,17,23);}
        g.dispose();return image;
    }
    @Test void caretRequiresTwoThinArmsAndRejectsCrossingSymbol(){
        assertTrue(OcrPrintedCellConsensus.caret(glyph(true),1,0,100));
        assertTrue(OcrPrintedCellConsensus.caret(glyph(true),1,0,180));
        assertFalse(OcrPrintedCellConsensus.caret(glyph(false),1,0,100));
        assertFalse(OcrPrintedCellConsensus.caret(glyph(true),2,0,100));
    }
}
