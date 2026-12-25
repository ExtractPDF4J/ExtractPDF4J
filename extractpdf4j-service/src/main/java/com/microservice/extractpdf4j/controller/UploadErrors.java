package com.microservice.extractpdf4j.controller;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.*;
import org.springframework.web.bind.*;
import java.util.Map;

/** Uniform, non-sensitive errors even when validation fails before controller execution. */
@RestControllerAdvice
public final class UploadErrors {
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,String>> size(MaxUploadSizeExceededException e){return error(413,"Upload too large");}
    @ExceptionHandler({MultipartException.class,MissingServletRequestParameterException.class,org.springframework.web.multipart.support.MissingServletRequestPartException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String,String>> invalid(Exception e){return error(400,"Invalid upload or request options");}
    private static ResponseEntity<Map<String,String>> error(int status,String message){
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(Map.of("error",message));
    }
}
