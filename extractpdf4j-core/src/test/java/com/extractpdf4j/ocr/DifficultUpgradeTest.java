package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DifficultUpgradeTest {
    private static OcrEvidence label(String text) {
        var word=new OcrEvidence.Field(text,new OcrEngine.Box(10,30,60,14),
                95,OcrEvidence.Status.SINGLE_PASS,List.of(),"");
        return new OcrEvidence(1,72,"fixture",List.of(word),List.of(),List.of());
    }

    private static BufferedImage blank() {
        var image=new BufferedImage(300,135,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0,0,300,135);
        g.dispose();
        return image;
    }

    @Test void dewarpPreservesLastScanlineForZeroDisplacement() {
        var image=blank();
        image.setRGB(150,134,Color.BLACK.getRGB());
        var corrected=new OcrDewarp.Warp(300,135,6,0,5,.3).rectify(image);
        assertEquals(Color.BLACK.getRGB(),corrected.getRGB(150,134));
        assertEquals(Color.WHITE.getRGB(),corrected.getRGB(0,134));
    }

    @Test void inlineColoredInkIsOnlyAReviewCandidate() {
        var image=blank();
        assertTrue(OcrVisualArtifacts.detect(image,72,label("Stamp:")).isEmpty());
        var g=image.createGraphics();
        g.setColor(new Color(245,100,100));
        g.setStroke(new BasicStroke(3));
        g.drawOval(90,20,43,32);
        g.dispose();
        assertTrue(OcrVisualArtifacts.detect(image,72,label("Stamp:")).stream()
                .anyMatch(a->a.subtype().equals("STAMP_OR_SEAL_CANDIDATE")&&a.requiresReview()));
    }

    @Test void rightHandFormBoxHasLeftLabelEvidence() {
        var image=blank();
        var g=image.createGraphics();
        g.setColor(Color.BLACK);
        g.drawRect(78,29,16,16);
        g.dispose();
        assertTrue(OcrVisualArtifacts.detect(image,72,label("Accept")).stream()
                .anyMatch(a->a.kind()==OcrVisualArtifacts.Kind.CHECKBOX &&
                        a.labelTokenIndices().equals(List.of(0))&&a.requiresReview()));
    }
}
