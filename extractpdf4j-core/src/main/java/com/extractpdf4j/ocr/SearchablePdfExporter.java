package com.extractpdf4j.ocr;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.util.Matrix;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Adds an invisible text layer over selected image-only PDF pages. The input PDF is never modified. */
public final class SearchablePdfExporter {
    private SearchablePdfExporter() {}
    public record Result(List<Integer> overlaidPages,List<Integer> pagesWithExistingText) {
        public Result {overlaidPages=List.copyOf(overlaidPages);pagesWithExistingText=List.copyOf(pagesWithExistingText);}
    }
    public static Result export(Path source,Path destination,OcrDocument recognized,Path unicodeFont)throws IOException {
        var out=destination.toAbsolutePath().normalize();
        if(source.toAbsolutePath().normalize().equals(out)||(Files.exists(out)&&Files.isSameFile(source,out)))
            throw new IOException("Searchable PDF output must be different from source");
        Path temporary=Files.createTempFile(out.getParent(),".extractpdf4j-",".pdf");
        try {
            Result result;
            try(PDDocument pdf=PDDocument.load(source.toFile())) {
                result=overlay(pdf,recognized,unicodeFont);
                pdf.save(temporary.toFile());
            }
            Files.move(temporary,out,StandardCopyOption.REPLACE_EXISTING);
            return result;
        }finally{Files.deleteIfExists(temporary);}
    }
    /** Adds the invisible layer to the caller-owned in-memory document. Save to a new output. */
    public static Result overlay(PDDocument pdf,OcrDocument recognized,Path unicodeFont)throws IOException {
        List<Integer> overlaid=new ArrayList<>(),skipped=new ArrayList<>();
        PDFont font=unicodeFont==null?PDType1Font.HELVETICA:PDType0Font.load(pdf,unicodeFont.toFile());
        PDFTextStripper stripper=new PDFTextStripper();
        for(var recognizedPage:recognized.pages()) {
            int n=recognizedPage.number();
            if(n<1||n>pdf.getNumberOfPages())throw new IOException("OCR page does not belong to source PDF");
            stripper.setStartPage(n);stripper.setEndPage(n);
            if(!stripper.getText(pdf).isBlank()){skipped.add(n);continue;}
            PDPage page=pdf.getPage(n-1);var crop=page.getCropBox();int rotation=Math.floorMod(page.getRotation(),360);
            if(rotation%90!=0)throw new IOException("Unsupported PDF page rotation");
            try(var content=new PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,true)) {
                for(var field:recognizedPage.evidence().fields()) {
                    String text=field.rawText().replaceAll("[\\p{Cc}]"," ").strip();
                    var box=field.sourceBox();if(text.isEmpty()||box.width()<=0||box.height()<=0)continue;
                    float size=(float)Math.max(1,Math.min(150,box.height()*.8));
                    float width;
                    try {width=font.getStringWidth(text)*size/1000;}catch(IllegalArgumentException e){throw new IOException("Selected font cannot encode recognized text; supply a suitable Unicode font",e);}
                    if(width<=0)continue;
                    double x=box.x(),y=box.y()+box.height()*.82;
                    double ux,uy;
                    switch(rotation){
                        case 90 -> {ux=y;uy=x;}
                        case 180 -> {ux=crop.getWidth()-x;uy=y;}
                        case 270 -> {ux=crop.getWidth()-y;uy=crop.getHeight()-x;}
                        default -> {ux=x;uy=crop.getHeight()-y;}
                    }
                    content.beginText();content.setRenderingMode(RenderingMode.NEITHER);content.setFont(font,size);
                    content.setHorizontalScaling((float)Math.max(5,Math.min(1000,box.width()/width*100)));
                    content.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(rotation),(float)(crop.getLowerLeftX()+ux),(float)(crop.getLowerLeftY()+uy)));
                    content.showText(text);content.endText();
                }
            }
            overlaid.add(n);
        }
        return new Result(overlaid,skipped);
    }
}
