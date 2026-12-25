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
        return new TsvCommandEngine(id(),command,supportedContent(),Duration.ofSeconds(timeout)).recognize(request);
    }
}
