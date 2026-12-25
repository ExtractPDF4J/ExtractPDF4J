package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.awt.*;
import java.awt.image.BufferedImage;
import static org.junit.jupiter.api.Assertions.*;

class OcrDewarpTest {
    static BufferedImage page(){
        var image=new BufferedImage(900,750,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,900,750);g.setColor(Color.BLACK);
        g.setFont(new Font("Monospaced",Font.PLAIN,17));
        int[] rows={95,132,177,240,272,321,385,446,481,562,620};
        for(int i=0;i<rows.length;i++)g.drawString(("TRAVEL MEDICAL RECORD "+i+"   ").repeat(4),12,rows[i]);
        g.dispose();return image;
    }
    @Test void estimatesCommonCurvatureAndAbstainsOnFlatPage(){
        var flat=page();
        assertTrue(OcrDewarp.detect(flat).isEmpty());
        var curved=new OcrDewarp.Warp(900,750,-32,-5,9,0).rectify(flat);
        var estimated=OcrDewarp.detect(curved).orElseThrow();
        assertEquals(32,estimated.quadratic(),6);
        assertEquals(5,estimated.linear(),6);
        var aligned=estimated.rectify(curved);
        assertTrue(OcrDewarp.detect(aligned).isEmpty());
        var p=estimated.source(800,100);
        assertEquals(100+estimated.shift(800),p.y(),1e-8);
        assertEquals(800,p.x(),1e-8);
    }
    @Test void abstainsWhenRectificationWouldCropEdgeInk(){
        var curved=new OcrDewarp.Warp(900,750,-32,-5,9,0).rectify(page());
        var g=curved.createGraphics();g.setColor(Color.BLACK);g.fillRect(5,1,45,6);g.dispose();
        assertTrue(OcrDewarp.detect(curved).isEmpty());
    }
    @Test void blankPageAndExcessiveWarpAreRejected(){
        var blank=new BufferedImage(600,600,BufferedImage.TYPE_BYTE_GRAY);
        assertTrue(OcrDewarp.detect(blank).isEmpty());
        assertThrows(IllegalArgumentException.class,()->new OcrDewarp.Warp(600,600,65,0,9,0));
    }
}
