package com.extractpdf4j.ocr;
import org.junit.jupiter.api.Test;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class OcrVisualRegionsTest{
    @Test void sourceLinkedPictureAndAxisCandidatesNeverInventContent(){
        var image=new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,512,512);
        for(int y=48;y<208;y+=8)for(int x=48;x<208;x+=8){g.setColor((x+y)%16==0?new Color(175,40,80):new Color(35,165,200));g.fillRect(x,y,8,8);}
        g.setColor(Color.BLACK);g.fillRect(260,260,2,150);g.fillRect(260,410,160,2);
        for(int i=0;i<5;i++)g.fillRect(280+i*24,375-i*16,10,35+i*16);
        g.dispose();
        var e=new OcrEvidence(1,72,"fixture",List.of(),List.of(),List.of());
        var result=OcrVisualRegions.detect(image,72,e);
        assertTrue(result.stream().anyMatch(a->a.subtype().equals("COLORED_PICTURE_CANDIDATE")));
        assertTrue(result.stream().anyMatch(a->a.subtype().equals("AXIS_DRAWING_CANDIDATE")));
        assertTrue(result.stream().allMatch(a->a.requiresReview()&&a.value().equals("REGION_OBSERVED")));
    }
}
