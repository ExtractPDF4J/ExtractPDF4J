package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

class RoutingAndValidationTest {
    private OcrLayout.Grid grid(String[][] values) {
        List<OcrLayout.Cell> cells=new ArrayList<>();
        for(int r=0;r<values.length;r++)for(int c=0;c<values[r].length;c++)cells.add(new OcrLayout.Cell(r,c,1,1,new Box(c*50,r*20,50,20),values[r][c],List.of(r*values[r].length+c)));
        return new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new Box(0,0,values[0].length*50,values.length*20),values.length,values[0].length,cells,List.of());
    }
    @Test void ledgerMismatchIdentifiesTheRowAndPreviousBalanceWithoutRepairingValues() {
        var table=grid(new String[][]{{"Debit","Credit","Balance"},{"-","-","100.00"},{"10.00","-","99.00"}});
        var issues=new LedgerBalanceValidator(0,1,2,1).validate(table);
        assertTrue(issues.stream().anyMatch(i->i.row()==2&&i.column()==2&&i.code().equals("BALANCE_MISMATCH")));
        assertTrue(issues.stream().anyMatch(i->i.row()==1&&i.column()==2));assertEquals("99.00",table.asTable().cell(2,2));
    }
    @Test void validLedgerUsesExactDecimalsAndRejectsAnAmbiguousLocale() {
        var validator=new LedgerBalanceValidator(0,1,2,1);
        assertTrue(validator.validate(grid(new String[][]{{"D","C","B"},{"-","-","1,000.10"},{"0.10","-","1,000.00"}})).isEmpty());
        assertTrue(validator.validate(grid(new String[][]{{"D","C","B"},{"-","-","1.000,10"}})).stream().anyMatch(i->i.code().equals("INVALID_BALANCE")));
    }
    @Test void semanticValidationKeepsHighConfidenceFieldsInReviewEvenIfRetryAgrees() throws Exception {
        var table=grid(new String[][]{{"D","C","B"},{"-","-","100.00"},{"10.00","-","99.00"}});
        List<Word> words=new ArrayList<>();for(var cell:table.cells())words.add(new Word(cell.text(),99,new Box(cell.box().x()+2,cell.box().y()+2,20,10),1,1,cell.row(),cell.column()));
        OcrEngine engine=new OcrEngine(){public String id(){return "fixture";}public Result recognize(Request r){return new Result(id(),words);}};
        var options=new OcrOptions(false,false,true,75,4,7,100_000,Content.PRINTED);
        var retryValues=List.of("100.00","10.00","-","99.00");AtomicInteger retries=new AtomicInteger();
        OcrEngine retry=new OcrEngine(){public String id(){return "retry";}public Result recognize(Request r){return new Result(id(),List.of(new Word(retryValues.get(retries.getAndIncrement()),99,new Box(1,1,10,5),1,1,1,1)));}};
        var output=new OcrPipeline(engine,List.of(retry),options,(image,w)->new OcrLayout(List.of(),List.of(table),List.of()),OcrImageOptions.none(),List.of(new LedgerBalanceValidator(0,1,2,1)))
            .recognize(new BufferedImage(180,100,BufferedImage.TYPE_INT_RGB),1,72,"eng",6);
        assertEquals("99.00",output.evidence().fields().get(8).rawText());assertEquals(OcrEvidence.Status.REVIEW_REQUIRED,output.evidence().fields().get(8).status());assertFalse(output.evidence().layout().tables().get(0).issues().isEmpty());assertEquals(2,output.evidence().fields().get(8).observations().size());
    }
    @Test void qualityHybridSkipsOcrForUsableNativePrintedText() throws Exception {
        AtomicInteger calls=new AtomicInteger();
        OcrEngine engine=new OcrEngine(){public String id(){return "must-not-run";}public Result recognize(Request r)throws IOException{calls.incrementAndGet();throw new IOException("OCR should be skipped");}};
        try(PDDocument doc=new PDDocument()) {
            PDPage page=new PDPage();doc.addPage(page);
            try(PDPageContentStream stream=new PDPageContentStream(doc,page)){stream.beginText();stream.setFont(PDType1Font.HELVETICA,12);stream.newLineAtOffset(50,700);stream.showText("Date Description Amount Balance");stream.newLineAtOffset(0,-20);stream.showText("01 Jan Example purchase 10.00 90.00");stream.endText();}
            var parser=new com.extractpdf4j.parsers.HybridParser().dpi(72).ocrEngine(engine).ocrOptions(OcrOptions.quality());
            assertFalse(parser.parse(doc).isEmpty());assertEquals(0,calls.get());assertEquals(com.extractpdf4j.helpers.ParserSelection.STREAM,parser.routingDecisions().get(0).parser());
            assertTrue(parser.ocrEvidence().isEmpty());
        }
    }
}
