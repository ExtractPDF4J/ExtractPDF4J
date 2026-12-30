package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Strict local printed provider: an unavailable engine or language is not a successful blank page. */
public final class TesseractOcrEngine implements OcrEngine {
    public String id() { return "tesseract"; }
    public Result recognize(Request request) throws IOException {
        return adapter(request).recognize(request);
    }

    List<Result> retryBatch(Request request,List<java.awt.image.BufferedImage> crops) throws IOException {
        return splitPages(adapter(request).execute(request,crops),crops.size());
    }

    static List<Result> splitPages(String tsv,int expected) throws IOException {
        String[] rows=tsv.split("\\R");
        if(rows.length==0 || !rows[0].startsWith("level\t"))throw new IOException("Invalid batch header");
        var results=new java.util.ArrayList<Result>();
        StringBuilder page=new StringBuilder();
        for(int i=1;i<rows.length;i++) {
            String row=rows[i];
            if(row.startsWith("1\t")) {
                if(page.length()>0)results.add(TsvCommandEngine.parse("tesseract",page.toString()));
                page.setLength(0);
                page.append(rows[0]).append('\n');
            }
            if(page.length()==0 || results.size()>=expected || row.length()<3 ||
                    !row.startsWith("\t"+(results.size()+1)+"\t",1))
                throw new IOException("Unaligned batch evidence");
            page.append(row).append('\n');
        }
        if(page.length()>0)results.add(TsvCommandEngine.parse("tesseract",page.toString()));
        if(results.size()!=expected)throw new IOException("Incomplete batch evidence");
        return List.copyOf(results);
    }

    private TsvCommandEngine adapter(Request request) throws IOException {
        if (!supportedContent().contains(request.content())) throw new IOException("Tesseract provider does not declare handwriting support");
        if(!request.language().matches("[A-Za-z0-9_+/-]{1,64}")||request.language().startsWith("-")||request.language().contains("..")||request.language().contains("/"))
            throw new IOException("Invalid OCR language identifier");
        String bin=System.getProperty("tesseract.bin");
        if(bin==null||bin.isBlank()){
            bin="tesseract";
            for(String fallback:List.of("/opt/homebrew/bin/tesseract","/usr/local/bin/tesseract","/usr/bin/tesseract","C:\\Program Files\\Tesseract-OCR\\tesseract.exe"))
                if(Files.isExecutable(Path.of(fallback))){bin=fallback;break;}
        }
        long timeout=Math.max(1,Math.min(300,Long.getLong("tess.timeoutSeconds",45)));
        String dpi=Long.toString(Math.max(70,Math.min(2400,Math.round(request.dpi()))));
        List<String> command=List.of(bin,"{image}","stdout","-l","{language}","--oem",System.getProperty("tess.oem","1"),
                "--psm","{psm}","--dpi",dpi,"-c","preserve_interword_spaces=1","tsv");
        return new TsvCommandEngine(id(),command,supportedContent(),Duration.ofSeconds(timeout));
    }
}
