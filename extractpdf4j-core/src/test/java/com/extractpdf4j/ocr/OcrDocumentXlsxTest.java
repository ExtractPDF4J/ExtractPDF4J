package com.extractpdf4j.ocr;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import static org.junit.jupiter.api.Assertions.*;
import static com.extractpdf4j.ocr.OcrDocument.*;

class OcrDocumentXlsxTest{
    @Test void exportsRawFormulaLikeTextOnlyAsInlineStrings()throws Exception{
        var field=new Field("reference","Reference","=SUM(1,2) & <observed>",new OcrEngine.Box(0,0,12,12),List.of(0),90,true,"inline");
        var e=new OcrEvidence(1,72,"fixture",List.of(),List.of(),List.of());
        var page=new Page(1,new Classification(Type.FORM,List.of()),"",List.of(field),List.of(),e);
        var buffer=new ByteArrayOutputStream();
        OcrDocumentXlsx.write(new OcrDocument(List.of(page)),buffer);
        var parts=new HashSet<String>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(buffer.toByteArray()))){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                parts.add(entry.getName());byte[] payload=zip.readAllBytes();
                var xml=DocumentBuilderFactory.newInstance();xml.setNamespaceAware(true);
                var parsed=xml.newDocumentBuilder().parse(new ByteArrayInputStream(payload));
                if(entry.getName().endsWith("sheet1.xml")){
                    assertEquals(0,parsed.getElementsByTagNameNS("*","f").getLength());
                    assertTrue(parsed.getDocumentElement().getTextContent().contains(field.value()));
                    assertTrue(new String(payload,StandardCharsets.UTF_8).contains("t=\"inlineStr\""));
                }
            }
        }
        assertEquals(Set.of("[Content_Types].xml","_rels/.rels","xl/workbook.xml","xl/_rels/workbook.xml.rels","xl/worksheets/sheet1.xml"),parts);
    }
}
