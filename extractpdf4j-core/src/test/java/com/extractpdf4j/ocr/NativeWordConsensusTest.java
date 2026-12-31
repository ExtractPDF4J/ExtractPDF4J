package com.extractpdf4j.ocr;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class NativeWordConsensusTest {
    @Test void exactPositionedNativeTextCanCorroborateButNeverReplaceRenderedWord() throws Exception{
        try(var pdf=new PDDocument()){
            var physical=new PDPage();pdf.addPage(physical);
            try(var out=new PDPageContentStream(pdf,physical)){
                out.beginText();out.setFont(PDType1Font.HELVETICA,12);
                out.newLineAtOffset(50,physical.getMediaBox().getHeight()-100);out.showText("Description");out.endText();
            }
            var box=new Box(49,89,66,14);
            var source=new OcrEvidence.Field("Description",box,0,OcrEvidence.Status.REVIEW_REQUIRED,
                    List.of(new OcrEvidence.Observation("fixture","Description",0,3),new OcrEvidence.Observation("fixture","Descriptioh",0,7)),"disagreement");
            var bounds=new Box(40,80,90,40);
            var cell=new OcrLayout.Cell(0,0,1,1,bounds,"Description",List.of(0));
            var layout=new OcrLayout(List.of(),List.of(new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,bounds,1,1,List.of(cell),List.of(),List.of())),List.of());
            var analyzer=new OcrDocumentAnalyzer();
            var before=analyzer.analyze(new OcrEvidence(1,72,"fixture",List.of(source),List.of(),List.of(),layout));
            var after=OcrNativeWordConsensus.recover(pdf,before,analyzer,()->{});
            assertEquals(OcrEvidence.Status.CONFIRMED,after.evidence().fields().get(0).status());
            assertEquals(0,after.evidence().fields().get(0).confidence());
            assertEquals("Description",after.evidence().fields().get(0).rawText());
            assertEquals(2,after.recoveryAttempts().size());
            physical.setRotation(90);
            assertSame(before,OcrNativeWordConsensus.recover(pdf,before,analyzer,()->{}));
            assertFalse(OcrNativeWordConsensus.aligned(box,new Box(200,89,66,14)));
        }
    }
}
