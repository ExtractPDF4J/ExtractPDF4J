package com.extractpdf4j.ocr;

import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.oned.Code128Writer;
import org.junit.jupiter.api.Test;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class OcrAdvancedDocumentTest {
    private static OcrEvidence evidence(String... lines) {
        List<OcrEvidence.Field> fields=new ArrayList<>();
        for(int i=0;i<lines.length;i++)fields.add(token(lines[i],10,20+i*24,350));
        return new OcrEvidence(1,72,"fixture",fields,List.of(),List.of());
    }
    private static OcrEvidence.Field token(String text,int x,int y,int width) {
        return new OcrEvidence.Field(text,new OcrEngine.Box(x,y,width,12),96,OcrEvidence.Status.SINGLE_PASS,List.of(),"synthetic");
    }
    private static String digit(String s) {
        int total=0;int[] w={7,3,1};
        for(int i=0;i<s.length();i++){char c=s.charAt(i);total+=(c=='<'?0:Character.isDigit(c)?c-'0':c-'A'+10)*w[i%3];}
        return ""+(total%10);
    }
    @Test void td1AndTd2DecodeAndRejectChecksumDisagreements() {
        String doc="ZZ0000001",birth="900101",expiry="350101";
        String a="I<ZZZ"+doc+digit(doc)+"<".repeat(15);
        String b=birth+digit(birth)+"F"+expiry+digit(expiry)+"ZZZ"+"<".repeat(11);
        b+=digit(a.substring(5,30)+b.substring(0,7)+b.substring(8,15)+b.substring(18,29));
        String c="EXAMPLE<<SAMPLE"+"<".repeat(15);
        assertEquals(30,c.length());
        var td1=MrzDecoder.decode(List.of(a,b,c)).orElseThrow();
        assertEquals(MrzDecoder.Format.TD1,td1.format());assertTrue(td1.checksumsValid());
        Page identity=new OcrDocumentAnalyzer().analyze(evidence(a,b,c));
        assertEquals(Type.IDENTITY_DOCUMENT,identity.classification().type());
        assertTrue(identity.fields().stream().anyMatch(f->f.key().equals("mrz_document_number")&&f.value().equals(doc)));
        String td2a="I<ZZZEXAMPLE<<SAMPLE"+"<".repeat(16);
        String td2b=doc+digit(doc)+"ZZZ"+birth+digit(birth)+"F"+expiry+digit(expiry)+"<".repeat(7);
        td2b+=digit(td2b.substring(0,10)+td2b.substring(13,20)+td2b.substring(21,35));
        var td2=MrzDecoder.decode(List.of(td2a,td2b)).orElseThrow();
        assertEquals(MrzDecoder.Format.TD2,td2.format());assertTrue(td2.checksumsValid());
        String broken=td2b.substring(0,35)+(td2b.endsWith("0")?"1":"0");
        assertFalse(MrzDecoder.decode(List.of(td2a,broken)).orElseThrow().checksumsValid());
        assertTrue(MrzDecoder.decode(List.of(td2a,td2b.substring(1))).isEmpty());
    }
    @Test void recognizesObservedLocalQrAndCode128() throws Exception {
        BufferedImage image=new BufferedImage(800,500,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,800,500);g.dispose();
        var qr=new QRCodeWriter().encode("SYNTHETIC-QR-TEST",BarcodeFormat.QR_CODE,220,220);
        var bar=new Code128Writer().encode("SYNTHETIC123",BarcodeFormat.CODE_128,380,90);
        paint(image,qr,30,30);paint(image,bar,350,330);
        var artifacts=OcrVisualArtifacts.detect(image,72,evidence());
        assertTrue(artifacts.stream().anyMatch(a->a.subtype().equals("QR_CODE")&&a.value().equals("SYNTHETIC-QR-TEST")),artifacts.toString());
        assertTrue(artifacts.stream().anyMatch(a->a.subtype().equals("CODE_128")&&a.value().equals("SYNTHETIC123")),artifacts.toString());
    }
    private static void paint(BufferedImage image,com.google.zxing.common.BitMatrix bits,int x,int y) {
        for(int row=0;row<bits.getHeight();row++)for(int col=0;col<bits.getWidth();col++)
            image.setRGB(x+col,y+row,bits.get(col,row)?Color.BLACK.getRGB():Color.WHITE.getRGB());
    }
    @Test void detectsEmptyAndMarkedCheckboxCandidatesWithSourceLabels() {
        BufferedImage image=new BufferedImage(400,200,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,400,200);g.setColor(Color.BLACK);
        g.drawRect(20,30,16,16);g.drawRect(20,80,16,16);g.drawLine(23,83,33,93);g.drawLine(23,93,33,83);g.dispose();
        var source=new OcrEvidence(1,72,"fixture",List.of(token("Option A",42,32,80),token("Option B",42,82,80)),List.of(),List.of());
        var artifacts=OcrVisualArtifacts.detect(image,72,source);
        assertTrue(artifacts.stream().anyMatch(a->a.kind()==OcrVisualArtifacts.Kind.CHECKBOX&&a.value().equals("EMPTY_CANDIDATE")),artifacts.toString());
        assertTrue(artifacts.stream().anyMatch(a->a.kind()==OcrVisualArtifacts.Kind.CHECKBOX&&a.value().equals("MARKED_CANDIDATE")),artifacts.toString());
        assertTrue(artifacts.stream().filter(a->a.kind()==OcrVisualArtifacts.Kind.CHECKBOX).allMatch(OcrVisualArtifacts.Artifact::requiresReview));
    }
    private static OcrDocument.Page tablePage(int page,Type type,List<List<String>> data) {
        List<OcrEvidence.Field> tokens=new ArrayList<>();List<OcrLayout.Cell> cells=new ArrayList<>();
        int columns=data.get(0).size();
        for(int r=0;r<data.size();r++)for(int c=0;c<columns;c++){
            String value=data.get(r).get(c);int id=tokens.size();
            var tok=token(value,c*100+10,r*20+10,90);tokens.add(tok);
            cells.add(new OcrLayout.Cell(r,c,1,1,tok.sourceBox(),value,List.of(id)));
        }
        var grid=new OcrLayout.Grid(OcrLayout.Kind.RULED_TABLE,new OcrEngine.Box(10,10,columns*100,data.size()*20),data.size(),columns,cells,List.of());
        var layout=new OcrLayout(List.of(),List.of(grid),List.of());
        var evidence=new OcrEvidence(page,72,"fixture",tokens,List.of(grid.box()),List.of(),layout);
        return new Page(page,new Classification(type,List.of()),"",List.of(),List.of(),evidence);
    }
    @Test void dataOnlyContinuationPreservesFirstRowOfSecondPage(){
        var first=tablePage(1,Type.INVOICE,List.of(List.of("Item","Qty","Amount"),List.of("Item A","2","$4.00")));
        var second=tablePage(2,Type.UNKNOWN,List.of(List.of("Item B","3","$6.00"),List.of("Item C","1","$2.00")));
        var sequences=new OcrDocument(List.of(first,second)).tableSequences();
        assertEquals(1,sequences.size());assertEquals(4,sequences.get(0).rows().size());
        assertEquals("Item B",sequences.get(0).rows().get(2).cells().get(0));
    }
    @Test void labRecordKeepsObservedResultUnitAndReferenceRange() {
        var p=tablePage(1,Type.LAB_REPORT,List.of(List.of("Test","Result","Unit","Reference range"),List.of("Example analyte","12.3","mmol/L","2–20")));
        var record=p.records().get(0);
        assertEquals(OcrSemanticRecords.Kind.LAB_RESULT,record.kind());
        assertEquals("12.3",record.values().get("result").text());
        assertEquals("2–20",record.values().get("reference_range").text());
        assertTrue(record.validations().isEmpty());
    }
    @Test void abbreviatedLabReportRequiresObservedPatientSpecimenAndResult(){
        var page=new OcrDocumentAnalyzer().analyze(evidence("LABORATORY REPORT","Patient name: TEST PERSON",
                "Specimen: SAMPLE","Test Result Unit Reference"));
        assertEquals(Type.LAB_REPORT,page.classification().type());
        var unrelated=new OcrDocumentAnalyzer().analyze(evidence("Laboratory report template","Reference: 123","Notes: EMPTY"));
        assertNotEquals(Type.LAB_REPORT,unrelated.classification().type());
        var lab=tablePage(1,Type.LAB_REPORT,List.of(List.of("Test","Result","Unit","Reference"),List.of("TEST A","7.2","U","5.0 - 9.0")));
        assertEquals("5.0 - 9.0",lab.records().get(0).values().get("reference_range").text());
        var other=tablePage(1,Type.FORM,List.of(List.of("Test","Result","Unit","Reference"),List.of("TEST A","7.2","U","X01")));
        assertFalse(other.records().get(0).values().containsKey("reference_range"));
    }
    @Test void abbreviatedClaimHeaderUsesOnlyActualClaimedValue(){
        var page=tablePage(1,Type.INSURANCE_CLAIM,List.of(List.of("Date","Service","Claimed","Paid"),List.of("12/12/26","Consultation","$90.00","$80.00")));
        var record=page.records().get(0);
        assertEquals(OcrSemanticRecords.Kind.CLAIM_LINE,record.kind());
        assertEquals("$90.00",record.values().get("claimed_amount").text());
        assertEquals("$80.00",record.values().get("paid").text());
        assertFalse(record.values().containsKey("benefit"));
    }
    @Test void linksExplicitRxGroupsWithoutInventingDoseOrFrequency() {
        var p=new OcrDocumentAnalyzer().analyze(evidence("Prescription","Medication: FICTIONAL A","Dosage: SAMPLE DOSE","Frequency: SAMPLE FREQUENCY","Medication: FICTIONAL B","Dosage: OTHER DOSE"));
        assertEquals(2,p.records().size());
        assertEquals("FICTIONAL B",p.records().get(1).values().get("medication").text());
        assertFalse(p.records().get(1).values().containsKey("frequency"));
        assertTrue(p.records().stream().allMatch(OcrSemanticRecords.Record::requiresReview));
    }
    @Test void checksLineAmountsAndExplicitInvoiceAdjustments() {
        var p=tablePage(1,Type.INVOICE,List.of(List.of("Item","Qty","Unit price","Total"),List.of("Example","3","$2.00","$7.00")));
        assertEquals(ValidationStatus.FAILED,p.records().get(0).validations().get(0).status());
        var fields=new OcrDocumentAnalyzer().analyze(evidence("Tax invoice","Subtotal: $50.00","Tax: $5.00","Discount: $3.00","Shipping: $2.00","Total: $54.00"));
        assertTrue(fields.validations().stream().anyMatch(v->v.code().equals("ADJUSTED_INVOICE_TOTAL")&&v.status()==ValidationStatus.PASSED));
    }
    @Test void linksMatchingHeadersAcrossAdjacentPagesWithoutChangingOriginalTables() {
        var p1=tablePage(1,Type.BANK_STATEMENT,List.of(List.of("Date","Description","Balance"),List.of("2026-01-01","A","10")));
        var p2=tablePage(2,Type.BANK_STATEMENT,List.of(List.of("Date","Description","Balance"),List.of("2026-01-02","B","20")));
        var doc=new OcrDocument(List.of(p1,p2));assertEquals(2,doc.tables().size());
        var seq=doc.tableSequences().get(0);assertEquals(3,seq.rows().size());assertEquals(2,seq.rows().get(2).page());
        assertTrue(seq.requiresReview());assertTrue(doc.requiresReview());
        assertTrue(new OcrDocument(List.of(p1,tablePage(3,Type.BANK_STATEMENT,List.of(List.of("Date","Description","Balance"),List.of("x","x","x"))))).tableSequences().isEmpty());
    }
    @Test void multilingualLabelsAreObservedNotTranslatedValues() {
        var p=new OcrDocumentAnalyzer().analyze(evidence("रोगी का नाम: काल्पनिक","मरीज का नाम: दूसरा","Fecha de nacimiento: 25/12/1990"));
        assertEquals(2,p.fields().stream().filter(f->f.key().equals("patient_name")).count());
        assertTrue(p.fields().stream().anyMatch(f->f.key().equals("date_of_birth")&&f.value().equals("25/12/1990")));
    }

    @Test void adaptivePhotoDetectsBrightQuadrilateralWithoutCroppingPlainPage() {
        BufferedImage photo=new BufferedImage(500,400,BufferedImage.TYPE_INT_RGB);
        var g=photo.createGraphics();g.setColor(new Color(45,45,45));g.fillRect(0,0,500,400);
        g.setColor(Color.WHITE);g.fillPolygon(new int[]{60,440,415,90},new int[]{50,70,350,365},4);g.dispose();
        var decision=OcrAdaptivePreparation.propose(photo,OcrImageOptions.none(),true,false);
        assertEquals(4,decision.options().documentCorners().size());
        assertTrue(decision.options().normalizeIllumination());
        var prepared=OcrPreprocessor.prepare(photo,72,OcrOptions.defaults(),decision.options());
        assertTrue(prepared.image().getWidth()<photo.getWidth());
        assertTrue(prepared.image().getHeight()<photo.getHeight());
        assertTrue(prepared.sourceBox(new OcrEngine.Box(0,0,prepared.image().getWidth(),prepared.image().getHeight())).x()>30);
        var clear=new BufferedImage(300,400,BufferedImage.TYPE_INT_RGB);
        var cg=clear.createGraphics();cg.setColor(Color.WHITE);cg.fillRect(0,0,300,400);cg.dispose();
        assertTrue(OcrAdaptivePreparation.propose(clear,OcrImageOptions.none(),true,false).options().documentCorners().isEmpty());
    }
    @Test void adaptivePhotoFindsPageOnLightUnevenBackdrop() {
        var photo=new BufferedImage(560,480,BufferedImage.TYPE_INT_RGB);
        var polygon=new java.awt.Polygon(new int[]{52,512,480,32},new int[]{48,24,444,412},4);
        for(int y=0;y<480;y++)for(int x=0;x<560;x++){
            int base=polygon.contains(x,y)?255:210;
            int value=(int)Math.round(base*(.72+.28*x/560.0));
            photo.setRGB(x,y,value*0x010101);
        }
        var detected=OcrAdaptivePreparation.propose(photo,OcrImageOptions.none(),true,false);
        assertEquals(4,detected.options().documentCorners().size());
        assertTrue(detected.options().normalizeIllumination());
        for(int i=0;i<4;i++){
            var point=detected.options().documentCorners().get(i);
            assertEquals(polygon.xpoints[i],point.x(),6);
            assertEquals(polygon.ypoints[i],point.y(),6);
        }
        // PDFRenderer's TYPE_BYTE_GRAY stores encoded sample values. Exercise
        // the same physical intensity as a PDF (not RGB->gray conversion).
        var grayPhoto=new BufferedImage(560,480,BufferedImage.TYPE_BYTE_GRAY);
        for(int y=0;y<480;y++)for(int x=0;x<560;x++)
            grayPhoto.getRaster().setSample(x,y,0,photo.getRGB(x,y)&255);
        var grayDetected=OcrAdaptivePreparation.quadrilateral(grayPhoto);
        assertEquals(4,grayDetected.size());
        for(int i=0;i<4;i++){
            assertEquals(polygon.xpoints[i],grayDetected.get(i).x(),6);
            assertEquals(polygon.ypoints[i],grayDetected.get(i).y(),6);
        }
        // A shadow on a full-page scan is not evidence of a document boundary.
        for(int y=0;y<480;y++)for(int x=0;x<560;x++){
            int value=(int)Math.round(255*(.72+.28*x/560.0));
            photo.setRGB(x,y,value*0x010101);
        }
        assertTrue(OcrAdaptivePreparation.quadrilateral(photo).isEmpty());
    }

    @Test void photoBoundaryDoesNotClipTheShadowedPaperEdge(){
        var photo=new BufferedImage(500,650,BufferedImage.TYPE_BYTE_GRAY);
        var polygon=new java.awt.Polygon(new int[]{55,455,430,30},new int[]{40,66,603,558},4);
        for(int y=0;y<photo.getHeight();y++)for(int x=0;x<photo.getWidth();x++){
            // A broad left-hand/lower shadow makes the paper darker than the
            // original absolute seed threshold, but the real edge remains visible.
            double shadow=1-.46*(1-x/500.0)*(y/650.0);
            int value=(int)Math.round((polygon.contains(x,y)?241:128)*shadow);
            photo.getRaster().setSample(x,y,0,value);
        }
        var detected=OcrAdaptivePreparation.quadrilateral(photo);
        assertEquals(4,detected.size());
        for(int i=0;i<4;i++){
            assertEquals(polygon.xpoints[i],detected.get(i).x(),9);
            assertEquals(polygon.ypoints[i],detected.get(i).y(),9);
        }
    }

    @Test void searchablePdfRetainsOriginalAndAddsSelectableText(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp)throws Exception {
        var source=temp.resolve("source.pdf");var output=temp.resolve("searchable.pdf");
        try(var doc=new org.apache.pdfbox.pdmodel.PDDocument()){doc.addPage(new org.apache.pdfbox.pdmodel.PDPage());doc.save(source.toFile());}
        var p=new OcrDocumentAnalyzer().analyze(evidence("Patient: SAMPLE PERSON"));
        var result=SearchablePdfExporter.export(source,output,new OcrDocument(List.of(p)),null);
        assertEquals(List.of(1),result.overlaidPages());
        try(var doc=org.apache.pdfbox.pdmodel.PDDocument.load(output.toFile())){
            assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(doc).contains("SAMPLE PERSON"));
        }
        try(var doc=org.apache.pdfbox.pdmodel.PDDocument.load(source.toFile())){
            assertTrue(new org.apache.pdfbox.text.PDFTextStripper().getText(doc).isBlank());
        }
        assertThrows(java.io.IOException.class,()->SearchablePdfExporter.export(source,source,new OcrDocument(List.of(p)),null));
        assertEquals(List.of(1),SearchablePdfExporter.export(output,temp.resolve("no-duplicates.pdf"),new OcrDocument(List.of(p)),null).pagesWithExistingText());
    }
    @Test void semanticExportHasRawValuesAndProvenance() {
        var p=new OcrDocumentAnalyzer().analyze(evidence("Patient: SAMPLE PERSON","Custom reference: TEST-01"));
        var output=OcrDocumentExports.semanticTable(new OcrDocument(List.of(p)));
        assertEquals(3,output.nrows());
        assertEquals("SAMPLE PERSON",output.cell(1,6));assertEquals("[0]",output.cell(1,11));
    }
    @Test void defaultRoutingUsesContentAndExplicitProvidersRemainSupported() {
        String previous=System.getProperty("extractpdf4j.ocr.engine");
        try{
            System.clearProperty("extractpdf4j.ocr.engine");
            assertEquals("tesseract",OcrEngines.forContent(OcrEngine.Content.PRINTED).id());
            assertEquals("paddleocr",OcrEngines.forContent(OcrEngine.Content.HANDWRITTEN).id());
            System.setProperty("extractpdf4j.ocr.engine","tesseract");
            assertEquals("tesseract",OcrEngines.forContent(OcrEngine.Content.MIXED).id());
        } finally {if(previous==null)System.clearProperty("extractpdf4j.ocr.engine");else System.setProperty("extractpdf4j.ocr.engine",previous);}
    }

    @Test void schemaFlagsMissingAndConflictingFieldsWithoutInventingValues() {
        var first=new OcrDocumentAnalyzer().analyze(evidence("Patient name: SAMPLE A","Patient name: SAMPLE B"));
        var schema=new OcrFieldSchema(Set.of("claim_number"),Set.of("patient_name"));
        var issues=schema.validate(List.of(first));
        assertEquals(2,issues.size());
        assertTrue(issues.stream().anyMatch(x->x.code().equals("REQUIRED_FIELD_MISSING")&&x.sources().isEmpty()));
        assertTrue(new OcrDocument(List.of(first),issues).requiresReview());
        assertTrue(OcrDocumentJson.export(new OcrDocument(List.of(first),issues)).contains("REQUIRED_FIELD_MISSING"));
    }
    @Test void labelledSignatureInkIsReviewCandidateNotAuthentication() {
        var image=new BufferedImage(500,200,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,500,200);g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(3));g.drawPolyline(new int[]{30,70,40,90,65,125},new int[]{52,75,85,49,76,61},6);g.dispose();
        var source=new OcrEvidence(1,72,"fixture",List.of(token("Signature:",20,20,70)),List.of(),List.of());
        var artifacts=OcrVisualArtifacts.detect(image,72,source);
        assertTrue(artifacts.stream().anyMatch(a->a.subtype().equals("SIGNATURE_CANDIDATE")&&a.requiresReview()),artifacts.toString());
    }
    @Test void dedicatedMrzCropKeepsSeparateSourceEvidence() throws Exception {
        var image=new BufferedImage(700,600,BufferedImage.TYPE_BYTE_GRAY);
        var page=new OcrDocumentAnalyzer().analyze(evidence("Passport","Passport number: ZZ0000001"));
        String doc="ZZ0000001",birth="900101",expiry="350101",optional="<".repeat(14);
        String first="P<ZZZEXAMPLE<<TEST"+"<".repeat(26);
        String line=doc+digit(doc)+"ZZZ"+birth+digit(birth)+"F"+expiry+digit(expiry)+optional+digit(optional);
        String second=line+digit(line.substring(0,10)+line.substring(13,20)+line.substring(21,43));
        OcrEngine fixture=new OcrEngine(){
            public String id(){return "fixture";}
            public Result recognize(Request r){return new Result(id(),List.of(new Word(first,95,new Box(10,30,500,18),1,1,1,1),new Word(second,95,new Box(10,60,500,18),1,1,2,1)));}
        };
        var result=OcrMrzRetry.tryRead(image,72,page,fixture,5_000_000).orElseThrow();
        assertTrue(result.checksumVerified());
        assertTrue(result.evidence().fields().get(0).sourceBox().y()>300);
        assertTrue(page.fields().stream().noneMatch(f->f.key().equals("mrz_document_number")));
        var json=OcrDocumentJson.export(new OcrDocument(List.of(page.withMrzRetry(result))));
        assertTrue(json.contains("\"mrzRetry\":{\"checksumVerified\":true"),json);
    }
}
