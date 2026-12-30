package com.extractpdf4j.ocr;

import com.extractpdf4j.annotations.ExtractPdfAnnotations;
import com.extractpdf4j.annotations.ExtractPdfConfig;
import com.extractpdf4j.annotations.ParserMode;
import com.extractpdf4j.helpers.ExtractionResult;
import com.extractpdf4j.helpers.JsonExporter;
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.*;
import java.awt.image.BufferedImage;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Consumer-facing compatibility, independent of OCR executable/model.
 * New document intelligence must be additive to existing legacy APIs.
 */
class DocumentIntelligenceCompatibilityTest {
    @ExtractPdfConfig(parser=ParserMode.OCR)
    static class OcrConsumer {}
    @ExtractPdfConfig(parser=ParserMode.OCRSTREAM)
    static class LegacyOcrConsumer {}
    @ExtractPdfConfig(parser=ParserMode.HYBRID)
    static class HybridConsumer {}

    @Test void legacyParserFactoriesAndTableContractRemainAvailable() {
        assertInstanceOf(IntelligentOcrParser.class,ExtractPdfAnnotations.parserFrom(OcrConsumer.class));
        assertInstanceOf(OcrStreamParser.class,ExtractPdfAnnotations.parserFrom(LegacyOcrConsumer.class));
        assertInstanceOf(HybridParser.class,ExtractPdfAnnotations.parserFrom(HybridConsumer.class));
        assertTrue(EnumSet.allOf(ParserMode.class).containsAll(Set.of(ParserMode.STREAM,ParserMode.LATTICE,
                ParserMode.HYBRID,ParserMode.OCRSTREAM,ParserMode.OCR)));
        List<BaseParser> legacy=List.of(new StreamParser(),new LatticeParser(),new OcrStreamParser(),new HybridParser());
        for(BaseParser p:legacy)assertSame(p,p.pages("1").stripText(true).diagnostics(false));
        Table table=new Table(List.of(List.of("Description","Amount"),List.of("Repair","19.50")),List.of(),List.of());
        assertEquals(2,table.nrows());assertEquals(2,table.ncols());assertEquals("19.50",table.cell(1,1));
        assertTrue(table.toCSV(',').contains("Repair,19.50"));
        assertTrue(JsonExporter.export(List.of(table)).contains("[\"Repair\",\"19.50\"]"));
        assertEquals(List.of(table),new ExtractionResult(List.of(table),null).tables());
        assertTrue(new ExtractionResult(List.of(table),null).document().isEmpty());
    }

    @Test void engineExtensionAndUnifiedDocumentEntrypointRetainEvidence() throws Exception {
        OcrEngine engine=new OcrEngine() {
            public String id(){return "contract";}
            public Result recognize(Request request) {
                assertEquals(1,request.page());assertEquals(150,request.dpi(),.0001);
                return new Result(id(),List.of(new Word("Receipt",95,new Box(10,10,75,20),1,1,1,0),
                        new Word("Currency:",95,new Box(10,50,80,20),1,1,2,1),
                        new Word("CAD",94,new Box(130,50,35,20),1,1,2,2)));
            }
        };
        var parser=new IntelligentOcrParser().dpi(150).ocrEngine(engine)
                .ocrOptions(OcrOptions.defaults()).adaptivePreparation(false,false)
                .pageRecovery(false).visualArtifacts(false);
        OcrDocument doc=parser.parseDocument(new BufferedImage(300,200,BufferedImage.TYPE_INT_RGB),150);
        assertSame(doc,parser.document());assertEquals(1,doc.pages().size());
        assertEquals("contract",parser.ocrEvidence().get(0).engine());
        assertEquals("Receipt",doc.pages().get(0).evidence().fields().get(0).rawText());
        assertEquals(List.of(),doc.tables());
        String json=OcrDocumentJson.export(doc);
        for(String key:List.of("schemaVersion","mode","documentType","requiresReview","text","pages","fields",
                "validations","records","evidence","sourceBox","tokenIndices","minimumOcrConfidence","association",
                "observedSourceText","normalizedValue","tableSequences","structureLinks"))
            assertTrue(json.contains("\""+key+"\""),key);
        assertTrue(json.startsWith("{\"schemaVersion\":1,\"mode\":\"OCR\""));
        assertTrue(json.contains("\"value\":\"CAD\""));
        assertEquals(List.of("page","document_type","kind","group","key","label","value","source_x","source_y",
                        "source_width","source_height","token_indices","review_required"),
                OcrDocumentExports.semanticTable(doc).asList().get(0));
    }

    @Test void legacyConstructorsAndOptionalDocumentAreAdditive() {
        OcrDocument empty=new OcrDocument(List.of());
        ExtractionResult result=new ExtractionResult(List.of(),null,empty);
        assertSame(empty,result.document().orElseThrow());
        OcrEngine.Box box=new OcrEngine.Box(1,2,3,4);
        OcrEngine.Word word=new OcrEngine.Word("legacy",80,box,1,2,3,4);
        assertEquals(OcrEngine.Granularity.WORD,word.granularity());
        OcrEvidence evidence=new OcrEvidence(1,72,"test",List.of(new OcrEvidence.Field("legacy",box,80,
                OcrEvidence.Status.SINGLE_PASS,List.of(),"")),List.of(),List.of());
        var page=new OcrDocument.Page(1,new OcrDocument.Classification(OcrDocument.Type.UNKNOWN,List.of()),
                "legacy",List.of(),List.of(),evidence);
        assertEquals("legacy",page.text());assertTrue(page.records().isEmpty());
        assertEquals(0,page.recoveryAttempts().size());
    }
}
