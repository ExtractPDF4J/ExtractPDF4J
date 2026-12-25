
package com.microservice.extractpdf4j.service;

import com.extractpdf4j.annotations.ExtractPdfAnnotations;
import com.extractpdf4j.annotations.ExtractPdfConfig;
import com.extractpdf4j.annotations.ParserMode;
import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.BaseParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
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
        if(file==null||file.isEmpty()||file.getSize()>20*1024*1024L)throw new IOException("Invalid document size");
        if(!documentSlots.tryAcquire())throw new java.util.concurrent.RejectedExecutionException("OCR capacity reached");
        try(var input=new java.io.BufferedInputStream(file.getInputStream())){
            input.mark(16);byte[] magic=input.readNBytes(8);input.reset();
            var parser=new com.extractpdf4j.parsers.IntelligentOcrParser().language(request.language()).dpi(request.dpi()).pages(request.pages())
                    .maxPages(50).maxDocumentPixels(300_000_000).maxDocumentTokens(60_000).timeBudget(java.time.Duration.ofMinutes(2))
                    .adaptivePreparation(request.adaptive(),request.autoOrientation()).dedicatedMrzRetry(request.mrzRetry())
                    .pageRecovery(request.pageRecovery()).visualArtifacts(request.visualArtifacts()).fieldSchema(request.schema());
            com.extractpdf4j.ocr.OcrDocument result;
            if(magic.length>=5&&new String(magic,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")){
                try(var document=PDDocument.load(input,org.apache.pdfbox.io.MemoryUsageSetting.setupMixed(16*1024*1024,256*1024*1024))){
                    result=parser.parseDocument(document);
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
                        var image=reader.read(0);try{result=parser.parseDocument(image,request.dpi());}finally{image.flush();}
                    }finally{reader.dispose();}
                }
            }else throw new IOException("Unsupported document; PDF, PNG or JPEG required");
            if(request.format().equals("csv"))return com.extractpdf4j.ocr.OcrDocumentExports.spreadsheetSafeTable(result).toCSV(',');
            return com.extractpdf4j.ocr.OcrDocumentJson.export(result);
        }finally{documentSlots.release();}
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