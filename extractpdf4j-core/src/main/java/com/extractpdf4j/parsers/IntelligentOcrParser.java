package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.*;
import com.extractpdf4j.ocr.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Unified OCR mode: complete document output with a table-only projection for the legacy
 * BaseParser contract. Instantiate per document; no processing or model calls are made remotely
 * by the built-in Tesseract provider. External providers are controlled by their own configuration.
 */
public final class IntelligentOcrParser extends BaseParser {
    private float renderDpi=300;
    private String language=System.getProperty("tess.lang","eng");
    private int psm=Integer.getInteger("tess.psm",3);
    private int maxPages=200;
    private int maxDocumentTokens=100_000;
    private OcrEngine engine;
    private List<OcrEngine> retries=List.of();
    private OcrOptions options=OcrOptions.quality();
    private OcrImageOptions imageOptions=OcrImageOptions.none();
    private OcrLayoutEngine layoutEngine=new GeometricLayoutEngine();
    private List<OcrTableValidator> validators=List.of();
    private OcrDocumentAnalyzer analyzer=new OcrDocumentAnalyzer();
    private OcrDocument lastDocument=new OcrDocument(List.of());

    public IntelligentOcrParser() { super(); pages="all"; }
    public IntelligentOcrParser(String filepath) { super(filepath); pages="all"; }
    @Override public IntelligentOcrParser pages(String value) { super.pages(value);return this; }
    public IntelligentOcrParser dpi(float dpi) {
        if(!Float.isFinite(dpi)||dpi<=0)throw new IllegalArgumentException("DPI must be positive and finite");
        renderDpi=dpi;return this;
    }
    public IntelligentOcrParser language(String value) {
        if(value==null||value.isBlank())throw new IllegalArgumentException("Blank OCR language");
        language=value;return this;
    }
    public IntelligentOcrParser psm(int value) {
        if(value<0||value>13)throw new IllegalArgumentException("Invalid PSM");
        psm=value;return this;
    }
    public IntelligentOcrParser maxPages(int value) {
        if(value<1)throw new IllegalArgumentException("Invalid page budget");
        maxPages=value;return this;
    }
    public IntelligentOcrParser maxDocumentTokens(int value) {
        if(value<1)throw new IllegalArgumentException("Invalid document token budget");
        maxDocumentTokens=value;return this;
    }
    public IntelligentOcrParser ocrEngine(OcrEngine value) {engine=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser retryEngines(List<OcrEngine> value) {retries=List.copyOf(value);return this;}
    public IntelligentOcrParser ocrOptions(OcrOptions value) {options=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser imagePreparation(OcrImageOptions value) {imageOptions=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser layoutEngine(OcrLayoutEngine value) {layoutEngine=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser tableValidators(List<OcrTableValidator> value) {validators=List.copyOf(value);return this;}
    public IntelligentOcrParser fieldAliases(Map<String,String> value) {analyzer=new OcrDocumentAnalyzer(value);return this;}
    public OcrDocument document() {return lastDocument;}
    public List<OcrEvidence> ocrEvidence() {return lastDocument.pages().stream().map(OcrDocument.Page::evidence).toList();}

    /** Parses PDF files or single-frame PNG/JPEG files. For images, DPI determines coordinate units. */
    public OcrDocument parseDocument() throws IOException {
        lastDocument=new OcrDocument(List.of());
        if(filepath==null)throw new IOException("No input path; supply a PDDocument or BufferedImage");
        Path path=Path.of(filepath);
        String name=path.getFileName().toString().toLowerCase(Locale.ROOT);
        if(name.endsWith(".png")||name.endsWith(".jpg")||name.endsWith(".jpeg")) {
            try(var input=ImageIO.createImageInputStream(path.toFile())){
                if(input==null)throw new IOException("Cannot open image");
                var readers=ImageIO.getImageReaders(input);
                if(!readers.hasNext())throw new IOException("Unsupported image");
                var reader=readers.next();
                try {
                    reader.setInput(input,true,true);
                    checkPixels(reader.getWidth(0),reader.getHeight(0));
                    return parseDocument(reader.read(0),renderDpi);
                } finally {reader.dispose();}
            }
        }
        try(PDDocument pdf=PDDocument.load(path.toFile())) {return parseDocument(pdf);}
    }

    public OcrDocument parseDocument(PDDocument pdf) throws IOException {
        lastDocument=new OcrDocument(List.of());
        Objects.requireNonNull(pdf);
        List<Integer> selected=selectedPages(pdf.getNumberOfPages());
        var pipeline=pipeline();
        var renderer=new PDFRenderer(pdf);
        List<OcrDocument.Page> result=new ArrayList<>();
        int tokenCount=0;
        for(int page:selected) {
            var crop=pdf.getPage(page-1).getCropBox();
            checkPixels(Math.ceil(crop.getWidth()*renderDpi/72.0),Math.ceil(crop.getHeight()*renderDpi/72.0));
            BufferedImage image=renderer.renderImageWithDPI(page-1,renderDpi,ImageType.GRAY);
            try {
                var evidence=pipeline.recognize(image,page,renderDpi,language,psm).evidence();
                if(evidence.fields().size()>maxDocumentTokens-tokenCount)throw new IOException("OCR document token budget exceeded");
                tokenCount+=evidence.fields().size();
                result.add(analyzer.analyze(evidence));
            }
            finally {image.flush();}
        }
        lastDocument=new OcrDocument(result);return lastDocument;
    }

    public OcrDocument parseDocument(BufferedImage image,double sourceDpi) throws IOException {
        lastDocument=new OcrDocument(List.of());
        Objects.requireNonNull(image);
        checkPixels(image.getWidth(),image.getHeight());
        if(selectedPages(1).isEmpty())return lastDocument;
        var evidence=pipeline().recognize(image,1,sourceDpi,language,psm).evidence();
        if(evidence.fields().size()>maxDocumentTokens)throw new IOException("OCR document token budget exceeded");
        lastDocument=new OcrDocument(List.of(analyzer.analyze(evidence)));
        return lastDocument;
    }
    private OcrPipeline pipeline() {
        return new OcrPipeline(engine==null?OcrEngines.configured():engine,retries,options,layoutEngine,imageOptions,validators,false);
    }
    private void checkPixels(double width,double height)throws IOException {
        if(!Double.isFinite(width*height)||width<=0||height<=0||width*height>options.maxPixels())
            throw new IOException("Page exceeds OCR pixel budget; reduce DPI or resize image");
    }
    // Bound page-range expansion before allocation; repeated pages are processed once.
    private List<Integer> selectedPages(int count)throws IOException {
        if(pages==null||pages.isBlank()||pages.equalsIgnoreCase("all")) {
            if(count>maxPages)throw new IOException("OCR page budget exceeded; select a page range");
            return IntStream.rangeClosed(1,count).boxed().toList();
        }
        Set<Integer> result=new LinkedHashSet<>();
        for(String part:pages.split(",",-1)) {
            String[] limits=part.strip().split("-", -1);
            try {
                if(limits.length>2)throw new NumberFormatException();
                int a=Integer.parseInt(limits[0].strip()),b=limits.length==1?a:Integer.parseInt(limits[1].strip());
                if(a<1||b<a||b>count)throw new NumberFormatException();
                if((long)b-a+1>maxPages)throw new IOException("OCR page budget exceeded");
                for(long p=a;p<=b;p++) {
                    result.add((int)p);if(result.size()>maxPages)throw new IOException("OCR page budget exceeded");
                }
            } catch(NumberFormatException e) {throw new IOException("Invalid OCR page selection",e);}
        }
        return List.copyOf(result);
    }
    @Override public List<Table> parse() throws IOException {return parseDocument().tables();}
    @Override public List<Table> parse(PDDocument document)throws IOException {return parseDocument(document).tables();}
    @Override protected List<Table> parsePage(int page)throws IOException {
        String prior=pages;
        try {pages=page==-1?"all":Integer.toString(page);return parse();}
        finally {pages=prior;}
    }
    @Override protected int pagesProcessedCount() {return lastDocument.pages().size();}
    @Override protected ParserSelection parserSelection() {return ParserSelection.OCR;}
    @Override public ExtractionResult parseResult() throws IOException {
        var result=super.parseResult();
        return new ExtractionResult(result.tables(),result.diagnostics(),lastDocument);
    }
}
