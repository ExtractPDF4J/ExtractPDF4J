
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

    private final java.util.concurrent.Semaphore documentSlots = new java.util.concurrent.Semaphore(2);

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
        if(!request.format().equals("json")&&!request.format().equals("csv"))throw new IllegalArgumentException("Binary format requires exportDocument");
        return new String(processDocument(file,request),java.nio.charset.StandardCharsets.UTF_8);
    }
    public byte[] exportDocument(MultipartFile file,DocumentOcrRequest request)throws IOException{
        if(!request.format().equals("xlsx")&&!request.format().equals("pdf"))throw new IllegalArgumentException("Invalid binary format");
        return processDocument(file,request);
    }
    private byte[] processDocument(MultipartFile file,DocumentOcrRequest request)throws IOException {
        if(file==null||file.isEmpty()||file.getSize()>20*1024*1024L)throw new IOException("Invalid document size");
        if(!documentSlots.tryAcquire())throw new java.util.concurrent.RejectedExecutionException("OCR capacity reached");
        try(var input=new java.io.BufferedInputStream(file.getInputStream())){
            input.mark(16);byte[] magic=input.readNBytes(8);input.reset();
            var parser=new com.extractpdf4j.parsers.IntelligentOcrParser().language(request.language()).dpi(request.dpi()).pages(request.pages())
                    .maxPages(50).maxDocumentPixels(300_000_000).maxDocumentTokens(60_000).timeBudget(java.time.Duration.ofMinutes(2))
                    .adaptivePreparation(request.adaptive(),request.autoOrientation()).dedicatedMrzRetry(request.mrzRetry())
                    .pageRecovery(request.pageRecovery()).visualArtifacts(request.visualArtifacts()).fieldSchema(request.schema()).curvedPageDewarp(request.dewarp());
            var content=OcrEngine.Content.valueOf(request.content());
            parser.ocrOptions(OcrOptions.quality().withContent(content));
            if(content!=OcrEngine.Content.PRINTED)parser.ocrEngine(new PaddleOcrEngine(true));
            if(request.neuralRecovery())parser.neuralRecovery(new PaddleOcrEngine(true)).neuralRegionRecovery(true);
            com.extractpdf4j.ocr.OcrDocument result;
            if(magic.length>=5&&new String(magic,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")){
                try(var document=PDDocument.load(input,org.apache.pdfbox.io.MemoryUsageSetting.setupMixed(16*1024*1024,256*1024*1024))){
                    result=parser.parseDocument(document);
                    if(request.format().equals("pdf"))return pdfBytes(document,result);
                }
            }else if(isSupportedImage(magic)){
                // Probe dimensions before decoding raster data. Never trust the uploaded filename or MIME header.
                try(var stream=new javax.imageio.stream.MemoryCacheImageInputStream(input)){
                    var readers=javax.imageio.ImageIO.getImageReaders(stream);
                    if(!readers.hasNext())throw new IOException("Unsupported image");
                    var reader=readers.next();
                    try{
                        reader.setInput(stream,true,true);
                        if((long)reader.getWidth(0)*reader.getHeight(0)>40_000_000L)throw new IOException("Image pixel budget exceeded");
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
            String value=request.format().equals("csv")?OcrDocumentExports.spreadsheetSafeTable(result).toCSV(','):OcrDocumentJson.export(result);
            byte[] bytes=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(bytes.length>32*1024*1024)throw new IOException("Output exceeds size budget");
            return bytes;
        }finally{documentSlots.release();}
    }
    private byte[] pdfBytes(PDDocument pdf,OcrDocument recognized)throws IOException{
        String font=System.getProperty("extractpdf4j.service.unicodeFont");
        SearchablePdfExporter.overlay(pdf,recognized,font==null?null:java.nio.file.Path.of(font));
        var out=new LimitedOutput();pdf.save(out);return out.bytes();
    }
    /** Never materialize arbitrarily large binary exports. */
    private static final class LimitedOutput extends OutputStream {
        private final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        private void reserve(int n)throws IOException{if(n<0||n>32*1024*1024-buffer.size())throw new IOException("Output exceeds size budget");}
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
        if (file == null || file.isEmpty()) {
            throw new IOException("The provided file is null or empty.");
        }

        // Use a try-with-resources statement to ensure the PDDocument is closed automatically
        try (PDDocument document = PDDocument.load(file.getInputStream())) {

            BaseParser parser = ExtractPdfAnnotations.parserFrom(DefaultParserConfig.class);

            // 2. Call the parse method that accepts a PDDocument
            List<Table> tables = parser.parse(document);

            LOGGER.info("Found {} tables in the document.", tables.size());

            // 3. Format the results into a single CSV string
            if (tables.isEmpty()) {
                return "No tables were found in the document.";
            }

            return formatTablesToCsv(tables);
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
        
        for (int i = 0; i < tables.size(); i++) {
            csvOutput.append("--- Table ").append(i + 1).append(" ---\n");
            csvOutput.append(tables.get(i).toCSV(','));
            csvOutput.append("\n\n");
        }
        
        return csvOutput.toString().trim();
    }
}