package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LuminanceUpgradeTest {
    @Test void scanlinesMatchOriginalPixelMathEvenWithOffsetsAndAlpha() {
        for(int type=1;type<=13;type++) {
            var source=new BufferedImage(47,23,type).getSubimage(3,4,39,18);
            var random=new java.util.Random(5);
            var scan=new LuminanceRows(source);
            for(int y=0;y<18;y++){
                for(int x=0;x<39;x++)source.setRGB(x,y,random.nextInt());
                int[] row=scan.read(y);
                for(int x=0;x<39;x++){
                    int c=source.getRGB(x,y);
                    assertEquals(((c>>16&255)*30+(c>>8&255)*59+(c&255)*11)/100,row[x]);
                }
            }
        }
    }
}
