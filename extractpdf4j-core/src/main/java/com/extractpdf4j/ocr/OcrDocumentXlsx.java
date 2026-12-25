package com.extractpdf4j.ocr;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

/** Dependency-free, formula-safe XLSX semantic export. All cells are explicitly typed as strings. */
public final class OcrDocumentXlsx {
    private OcrDocumentXlsx(){}
    public static void write(OcrDocument document,OutputStream output)throws IOException {
        var rows=OcrDocumentExports.semanticTable(document).asList();
        if(rows.size()>1_048_576)throw new IOException("XLSX row limit exceeded");
        // Do not close the caller-owned output, including when the ZIP writer fails.
        try(var zip=new ZipOutputStream(new FilterOutputStream(output){@Override public void close()throws IOException{flush();}},StandardCharsets.UTF_8)){
            entry(zip,"[Content_Types].xml","<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");
            entry(zip,"_rels/.rels","<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            entry(zip,"xl/workbook.xml","<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"OCR fields\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            entry(zip,"xl/_rels/workbook.xml.rels","<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            write(zip,"<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
            for(int r=0;r<rows.size();r++){
                write(zip,"<row r=\""+(r+1)+"\">");
                var row=rows.get(r);
                for(int col=0;col<row.size();col++){
                    if(col>=26)throw new IOException("Unexpected semantic column count");
                    String v=row.get(col);
                    if(v.length()>32767)throw new IOException("XLSX cell length limit exceeded; use JSON for complete evidence");
                    write(zip,"<c r=\""+(char)('A'+col)+(r+1)+"\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"+xml(v)+"</t></is></c>");
                }
                write(zip,"</row>");
            }
            write(zip,"</sheetData></worksheet>");
            zip.closeEntry();
        }
    }
    private static void entry(ZipOutputStream zip,String name,String value)throws IOException{
        zip.putNextEntry(new ZipEntry(name));write(zip,value);zip.closeEntry();
    }
    private static void write(OutputStream output,String value)throws IOException{output.write(value.getBytes(StandardCharsets.UTF_8));}
    private static String xml(String s){
        // OOXML escape literal escape sequences before encoding XML-illegal characters.
        s=s.replaceAll("_(?=[xX][0-9a-fA-F]{4}_)","_x005F_");
        var out=new StringBuilder();
        for(int i=0;i<s.length();){
            int cp=s.codePointAt(i);i+=Character.charCount(cp);
            switch(cp){
                case '&'->out.append("&amp;");case '<'->out.append("&lt;");case '>'->out.append("&gt;");
                case 13->out.append("&#13;");
                default->{if(cp<32&&cp!=9&&cp!=10||cp>=0xD800&&cp<=0xDFFF||cp==0xFFFE||cp==0xFFFF)out.append(String.format(java.util.Locale.ROOT,"_x%04X_",cp));else out.appendCodePoint(cp);}
            }
        }
        return out.toString();
    }
}
