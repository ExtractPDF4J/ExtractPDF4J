package com.microservice.extractpdf4j.controller;

import com.microservice.extractpdf4j.service.PdfExtractService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/api/extract")
public class PdfExtractController {

    private static final Logger LOGGER = LoggerFactory.getLogger(PdfExtractController.class);
    private final PdfExtractService pdfExtractService;

    public PdfExtractController(PdfExtractService pdfExtractService) {
        this.pdfExtractService = pdfExtractService;
    }

    /**
     * Multipart document OCR endpoint. The default JSON remains the legacy
     * OCR document; selecting business returns the separate versioned
     * evidence-first financial and insurance projection. The existing legacy
     * table CSV endpoint is unchanged. The enterprise profile enforces a
     * parent-side isolated worker deadline and returns HTTP 504 on timeout.
     */
    @PostMapping(value="/document", consumes=MediaType.MULTIPART_FORM_DATA_VALUE, produces={MediaType.APPLICATION_JSON_VALUE,"text/csv","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",MediaType.APPLICATION_PDF_VALUE})
    public ResponseEntity<?> extractDocument(@RequestParam("file") MultipartFile file,
            @RequestParam(value="language", defaultValue="eng") String language,
            @RequestParam(value="dpi",defaultValue="300") int dpi,
            @RequestParam(value="pages",defaultValue="all") String pages,
            @RequestParam(value="adaptive",defaultValue="false") boolean adaptive,
            @RequestParam(value="autoOrientation",defaultValue="false") boolean autoOrientation,
            @RequestParam(value="mrzRetry",defaultValue="false") boolean mrzRetry,
            @RequestParam(value="pageRecovery",defaultValue="true") boolean pageRecovery,
            @RequestParam(value="visualArtifacts",defaultValue="true") boolean visualArtifacts,
            @RequestParam(value="requiredKeys",defaultValue="") String requiredKeys,
            @RequestParam(value="uniqueKeys",defaultValue="") String uniqueKeys,
            @RequestParam(value="format",defaultValue="json") String format,
            @RequestParam(value="dewarp",defaultValue="false") boolean dewarp,
            @RequestParam(value="content",defaultValue="PRINTED") String content,
            @RequestParam(value="neuralRecovery",defaultValue="false") boolean neuralRecovery) {
        if (file.isEmpty() || !language.matches("[A-Za-z0-9_+]{1,64}"))
            return ResponseEntity.badRequest().header("Cache-Control","no-store").body("{\"error\":\"Invalid file or language\"}");
        try {
            var request=new com.microservice.extractpdf4j.service.DocumentOcrRequest(language,dpi,pages,adaptive,autoOrientation,mrzRetry,pageRecovery,visualArtifacts,requiredKeys,uniqueKeys,format,dewarp,content,neuralRecovery);
            if(format.equals("xlsx")||format.equals("pdf")){
                byte[] bytes=pdfExtractService.exportDocument(file,request);
                return ResponseEntity.ok().header("Cache-Control","no-store")
                        .header("Content-Disposition","attachment; filename=\"document."+format+"\"")
                        .contentType(format.equals("pdf")?MediaType.APPLICATION_PDF:MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(bytes);
            }
            String result=pdfExtractService.extractDocument(file,request);
            return ResponseEntity.ok().header("Cache-Control","no-store").contentType(format.equals("csv")?MediaType.parseMediaType("text/csv; charset=UTF-8"):MediaType.APPLICATION_JSON).body(result);
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"Invalid document OCR settings\"}");
        } catch (com.microservice.extractpdf4j.service.OcrDeadlineExceededException deadline) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"Document processing deadline exceeded\"}");
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Cache-Control","no-store").header("Retry-After","3")
                    .body("{\"error\":\"OCR capacity reached; retry later\"}");
        } catch (Exception e) {
            // Do not expose sensitive document content or internal file paths in the error response.
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).header("Cache-Control","no-store")
                    .body("{\"error\":\"Document could not be processed; verify format, size and OCR language availability\"}");
        }
    }

     @PostMapping(
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.TEXT_PLAIN_VALUE 
    )
    public ResponseEntity<String> extractPdf(@RequestParam("file") MultipartFile file) {
        
        LOGGER.info("Received a file upload request");

        if (file.isEmpty()) {
            return ResponseEntity.badRequest().header("Cache-Control","no-store").body("Please select a file to upload.");
        }

        try {
            // 1. Call the async method. This returns immediately with a CompletableFuture.
            CompletableFuture<String> futureResult = pdfExtractService.extractTablesAsCsv(file);

            // 2. Wait for the future to complete and get the result.
            //    The .join() method will block here until the async task is done.
            String csvResult = futureResult.join();
            
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.TEXT_PLAIN);
            headers.setCacheControl("no-store");

            return new ResponseEntity<>(csvResult, headers, HttpStatus.OK);

        } catch (Exception e) {
            Throwable cause=e instanceof java.util.concurrent.CompletionException&&e.getCause()!=null?e.getCause():e;
            if(cause instanceof com.microservice.extractpdf4j.service.OcrDeadlineExceededException)return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).header("Cache-Control","no-store").body("Document processing deadline exceeded.");
            if(cause instanceof java.util.concurrent.RejectedExecutionException)return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After","3").header("Cache-Control","no-store").body("OCR capacity reached; retry later.");
            LOGGER.warn("PDF extraction failed");
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .header("Cache-Control","no-store").body("An internal error occurred during extraction.");
        }
    }
}