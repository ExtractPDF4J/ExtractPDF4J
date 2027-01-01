
package com.microservice.extractpdf4j.service;

import com.extractpdf4j.annotations.ExtractPdfAnnotations;
import com.extractpdf4j.annotations.ExtractPdfConfig;
import com.extractpdf4j.annotations.ParserMode;
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.BaseParser;
import com.extractpdf4j.ocr.*;
import java.io.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 *
 * @author ronaldopaulino
 */



@Service
public class PdfExtractService {

    private final java.util.concurrent.Semaphore documentSlots;
    private final IsolatedOcrWorker isolatedWorker;
    private static final long PAGE_PIXELS=12_000_000L, DOCUMENT_PIXELS=72_000_000L;
    private static final int MAX_PAGES=20, MAX_OUTPUT_BYTES=16*1024*1024;
    public PdfExtractService(){this(2);}
    public PdfExtractService(int slots){this(slots,false,120,384);}
    @org.springframework.beans.factory.annotation.Autowired
    public PdfExtractService(@org.springframework.beans.factory.annotation.Value("${extractpdf4j.service.max-concurrent-uploads:2}") int slots,
            @org.springframework.beans.factory.annotation.Value("${extractpdf4j.service.isolated-worker:false}") boolean isolated,
            @org.springframework.beans.factory.annotation.Value("${extractpdf4j.service.hard-timeout-seconds:120}") int timeout,
            @org.springframework.beans.factory.annotation.Value("${extractpdf4j.service.worker-heap-mib:384}") int workerHeap){
        if(slots<1||slots>8)throw new IllegalArgumentException("Invalid service concurrency");
        documentSlots=new java.util.concurrent.Semaphore(slots);
        isolatedWorker=isolated?new IsolatedOcrWorker(timeout,workerHeap):null;
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(PdfExtractService.class);

    @ExtractPdfConfig(
            parser = ParserMode.HYBRID,
            pages = "all"
    )
    private static class DefaultParserConfig {
    }

    /**
     * Asynchronously extracts tables from a given PDF file.
     * This method is executed on a background thread pool managed by Spring.
     *
     * @param file The PDF file uploaded by the user.
     * @return A CompletableFuture containing the extracted tables formatted as a single CSV string.
     *         The future will complete exceptionally if an error occurs during processing.
     */
    @Async
    public CompletableFuture<String> extractTablesAsCsv(MultipartFile file) {
        LOGGER.info("Starting ASYNC PDF parsing");
        
        try {
            String result = processFile(file);
            // Wrap the successful result in a completed CompletableFuture
            return CompletableFuture.completedFuture(result);
        } catch (IOException e) {
            LOGGER.warn("An I/O error occurred during ASYNC PDF processing.");
            // Wrap the exception in a failed CompletableFuture
            return CompletableFuture.failedFuture(e);
        } catch (Exception e) {
            LOGGER.warn("An unexpected error occurred during ASYNC PDF processing.");
            // Catch any other unexpected errors
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Full document OCR; no document content, filename or extracted values are logged here. */
    public String extractDocumentAsJson(MultipartFile file, String language) throws IOException {
        return extractDocument(file,DocumentOcrRequest.defaults(language));
    }
    public String extractDocument(MultipartFile file,DocumentOcrRequest request)throws IOException{
        if(!java.util.Set.of("json","csv","business").contains(request.format()))throw new IllegalArgumentException("Binary format requires exportDocument");
        return new String(processDocument(file,request),java.nio.charset.StandardCharsets.UTF_8);
    }
    public byte[] exportDocument(MultipartFile file,DocumentOcrRequest request)throws IOException{
        if(!request.format().equals("xlsx")&&!request.format().equals("pdf"))throw new IllegalArgumentException("Invalid binary format");
        return processDocument(file,request);
    }
    private byte[] processDocument(MultipartFile file,DocumentOcrRequest request)throws IOException {
        if(file==null||file.isEmpty()||file.getSize()>20*1024*1024L)throw new IOException("Invalid document size");
        if(!documentSlots.tryAcquire())throw new java.util.concurrent.RejectedExecutionException("OCR capacity reached");
        try {
            if(isolatedWorker!=null)return isolatedWorker.run(file,request,false);
            return processDocumentInProcess(file,request);
        }finally{documentSlots.release();}
    }
    private byte[] processDocumentInProcess(MultipartFile file,DocumentOcrRequest request)throws IOException {
        try(var input=new java.io.BufferedInputStream(file.getInputStream())){
            input.mark(16);byte[] magic=input.readNBytes(8);input.reset();
            var parser=new com.extractpdf4j.parsers.IntelligentOcrParser().language(request.language()).dpi(request.dpi()).pages(request.pages())
                    .maxPages(MAX_PAGES).maxDocumentPixels(DOCUMENT_PIXELS).maxDocumentTokens(40_000).timeBudget(java.time.Duration.ofMinutes(2))
                    .adaptivePreparation(request.adaptive(),request.autoOrientation()).dedicatedMrzRetry(request.mrzRetry())
                    .pageRecovery(request.pageRecovery()).visualArtifacts(request.visualArtifacts()).fieldSchema(request.schema()).curvedPageDewarp(request.dewarp());
            if(request.format().equals("business"))parser.advancedLayoutReconstruction(true);
            var content=OcrEngine.Content.valueOf(request.content());
            parser.ocrOptions(new OcrOptions(true,false,true,75,4,7,PAGE_PIXELS,content));
            if(content==OcrEngine.Content.PRINTED)parser.ocrEngine(new TesseractOcrEngine());
            if(content==OcrEngine.Content.HANDWRITTEN&&TrocrOcrEngine.provisioned())parser.ocrEngine(new TrocrOcrEngine());
            else if(content!=OcrEngine.Content.PRINTED)parser.ocrEngine(new PaddleOcrEngine(true));
            if(Boolean.getBoolean("extractpdf4j.regionRouting.enabled"))parser.regionRouting(OcrRegionRouter.configured());
            if(Boolean.getBoolean("extractpdf4j.neuralLayout.enabled"))parser.layoutEngine(NeuralLayoutEngine.configured());
            if(Boolean.getBoolean("extractpdf4j.hierarchicalLayout.enabled"))parser.hierarchicalLayout();
            if(Boolean.getBoolean("extractpdf4j.multimodal.enabled"))parser.multimodalTagger(OcrMultimodalTagger.configured());
            if(request.neuralRecovery())parser.neuralRecovery(new PaddleOcrEngine(true)).neuralRegionRecovery(true);
            com.extractpdf4j.ocr.OcrDocument result;
            if(magic.length>=5&&new String(magic,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")){
                try(var document=PDDocument.load(input,org.apache.pdfbox.io.MemoryUsageSetting.setupMixed(16*1024*1024,256*1024*1024))){
                    validatePdf(document);
                    result=parser.parseDocument(document);
                    if(request.format().equals("pdf"))return rasterPdfBytes(document,result,request.dpi());
                }
            }else if(isSupportedImage(magic)){
                // Probe dimensions before decoding raster data. Never trust the uploaded filename or MIME header.
                try(var stream=new javax.imageio.stream.MemoryCacheImageInputStream(input)){
                    var readers=javax.imageio.ImageIO.getImageReaders(stream);
                    if(!readers.hasNext())throw new IOException("Unsupported image");
                    var reader=readers.next();
                    try{
                        reader.setInput(stream,true,true);
                        if((long)reader.getWidth(0)*reader.getHeight(0)>PAGE_PIXELS)throw new IOException("Image pixel budget exceeded");
                        var image=reader.read(0);try{
                            result=parser.parseDocument(image,request.dpi());
                            if(request.format().equals("pdf")){
                                try(var pdf=new PDDocument()){
                                    float width=image.getWidth()*72f/request.dpi(),height=image.getHeight()*72f/request.dpi();
                                    var page=new org.apache.pdfbox.pdmodel.PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(width,height));pdf.addPage(page);
                                    try(var streamOut=new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf,page)){
                                        streamOut.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf,image),0,0,width,height);
                                    }
                                    return pdfBytes(pdf,result);
                                }
                            }
                        }finally{image.flush();}
                    }finally{reader.dispose();}
                }
            }else throw new IOException("Unsupported document; PDF, PNG or JPEG required");
            if(request.format().equals("xlsx")){
                var out=new LimitedOutput();OcrDocumentXlsx.write(result,out);return out.bytes();
            }
            String value=request.format().equals("csv")?OcrDocumentExports.spreadsheetSafeTable(result).toCSV(','):
                    request.format().equals("business")?com.extractpdf4j.intelligence.DocumentIntelligenceJson.export(result.businessIntelligence()):OcrDocumentJson.export(result);
            byte[] bytes=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(bytes.length>MAX_OUTPUT_BYTES)throw new IOException("Output exceeds size budget");
            return bytes;
        }
    }
    private static void validatePdf(PDDocument doc)throws IOException{
        if(doc.isEncrypted()||doc.getNumberOfPages()<1||doc.getNumberOfPages()>MAX_PAGES)throw new IOException("Unsupported PDF encryption or page count");
        for(var page:doc.getPages()){
            var crop=page.getCropBox();
            if(!Float.isFinite(crop.getWidth())||!Float.isFinite(crop.getHeight())||crop.getWidth()<=0||crop.getHeight()<=0)
                throw new IOException("Invalid PDF page geometry");
        }
    }
    /** Rebuild a PDF using only pixels and the verified OCR text layer. Never copy untrusted actions,
     * attachments, form scripts, annotations, metadata or original document objects to a download.
     * Selected pages are returned in requested order (not the original unselected pages).
     */
    private byte[] rasterPdfBytes(PDDocument source,OcrDocument recognized,int dpi)throws IOException{
        try(var clean=new PDDocument(org.apache.pdfbox.io.MemoryUsageSetting.setupMixed(8*1024*1024,128*1024*1024))){
            var renderer=new org.apache.pdfbox.rendering.PDFRenderer(source);
            renderer.setSubsamplingAllowed(true);
            var pages=new java.util.ArrayList<OcrDocument.Page>();
            for(var observed:recognized.pages()){
                var image=renderer.renderImageWithDPI(observed.number()-1,dpi,org.apache.pdfbox.rendering.ImageType.RGB);
                try{
                    float width=image.getWidth()*72f/dpi,height=image.getHeight()*72f/dpi;
                    var page=new org.apache.pdfbox.pdmodel.PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(width,height));
                    clean.addPage(page);
                    try(var out=new org.apache.pdfbox.pdmodel.PDPageContentStream(clean,page)){
                        out.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(clean,image),0,0,width,height);
                    }
                    pages.add(new OcrDocument.Page(clean.getNumberOfPages(),observed.classification(),observed.text(),observed.fields(),observed.validations(),observed.evidence(),observed.artifacts(),observed.preparation(),observed.mrzRetry(),observed.recoveryAttempts()));
                }finally{image.flush();}
            }
            return pdfBytes(clean,new OcrDocument(pages));
        }
    }
    private byte[] pdfBytes(PDDocument pdf,OcrDocument recognized)throws IOException{
        String font=System.getProperty("extractpdf4j.service.unicodeFont");
        SearchablePdfExporter.overlay(pdf,recognized,font==null?null:java.nio.file.Path.of(font));
        var out=new LimitedOutput();pdf.save(out);return out.bytes();
    }
    /** Never materialize arbitrarily large binary exports. */
    private static final class LimitedOutput extends OutputStream {
        private final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        private void reserve(int n)throws IOException{if(n<0||n>MAX_OUTPUT_BYTES-buffer.size())throw new IOException("Output exceeds size budget");}
        @Override public void write(int b)throws IOException{reserve(1);buffer.write(b);}
        @Override public void write(byte[] b,int off,int len)throws IOException{reserve(len);buffer.write(b,off,len);}
        byte[] bytes(){return buffer.toByteArray();}
    }
    static boolean isSupportedImage(byte[] m){
        return m.length>=3&&(m[0]&255)==255&&(m[1]&255)==216&&(m[2]&255)==255
                ||m.length>=8&&(m[0]&255)==137&&m[1]==80&&m[2]==78&&m[3]==71&&m[4]==13&&m[5]==10&&m[6]==26&&m[7]==10;
    }

    /**
     * The core synchronous processing logic for a single PDF file.
     *
     * @param file The PDF file to process.
     * @return The formatted string of extracted tables.
     * @throws IOException if the file is empty or a PDFBox error occurs.
     */
    private String processFile(MultipartFile file) throws IOException {
        if(file==null||file.isEmpty()||file.getSize()>20*1024*1024L)throw new IOException("Invalid document size");
        if(!documentSlots.tryAcquire())throw new java.util.concurrent.RejectedExecutionException("OCR capacity reached");
        try {
            if(isolatedWorker!=null)return new String(isolatedWorker.run(file,null,true),java.nio.charset.StandardCharsets.UTF_8);
            return processFileInProcess(file);
        }finally{documentSlots.release();}
    }
    private String processFileInProcess(MultipartFile file)throws IOException {
        try(var input=new BufferedInputStream(file.getInputStream())){
            input.mark(8);
            if(!new String(input.readNBytes(5),java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))throw new IOException("Unsupported document");
            input.reset();
            try(var document=PDDocument.load(input,org.apache.pdfbox.io.MemoryUsageSetting.setupMixed(16*1024*1024,256*1024*1024))){
                validatePdf(document);
                long pixels=0;
                for(var page:document.getPages()){
                    var crop=page.getCropBox();double area=Math.ceil(crop.getWidth()*150/72.0)*Math.ceil(crop.getHeight()*150/72.0);
                    if(!Double.isFinite(area)||area<=0||area>PAGE_PIXELS||area>DOCUMENT_PIXELS-pixels)throw new IOException("PDF pixel budget exceeded");
                    pixels+=(long)area;
                }
                var parser=new com.extractpdf4j.parsers.HybridParser().dpi(150).ocrEngine(new TesseractOcrEngine()).ocrOptions(new OcrOptions(false,false,false,75,0,7,PAGE_PIXELS,OcrEngine.Content.PRINTED));
                var tables=parser.parse(document);
                return tables.isEmpty()?"No tables were found in the document.":formatTablesToCsv(tables);
            }
        }
    }

    /**
     * Formats a list of Table objects into a single, human-readable string.
     *
     * @param tables The list of tables to format.
     * @return A string with each table represented in CSV format, separated by headers.
     */
    private String formatTablesToCsv(List<Table> tables) {
        StringBuilder csvOutput = new StringBuilder();
        long outputBytes=0;
        
        for (int i = 0; i < tables.size(); i++) {
            String prefix="--- Table "+(i+1)+" ---\n";
            var safe=tables.get(i).asList().stream().map(row->row.stream().map(PdfExtractService::safeSpreadsheetCell).toList()).toList();
            String csv=new Table(safe,List.of(),List.of()).toCSV(',');
            outputBytes+=(long)prefix.length()+csv.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+2;
            if(outputBytes>MAX_OUTPUT_BYTES)throw new IllegalArgumentException("CSV output too large");
            csvOutput.append(prefix).append(csv).append("\n\n");
        }
        
        if(csvOutput.length()>MAX_OUTPUT_BYTES)throw new IllegalArgumentException("CSV output too large");
        return csvOutput.toString().trim();
    }
    private static String safeSpreadsheetCell(String v){
        if(v==null)return "";
        var trimmed=v.stripLeading();
        return !trimmed.isEmpty()&&"=+-@".indexOf(trimmed.charAt(0))>=0?"'"+v:v;
    }
}