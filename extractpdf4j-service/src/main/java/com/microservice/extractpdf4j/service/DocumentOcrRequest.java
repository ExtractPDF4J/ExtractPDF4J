package com.microservice.extractpdf4j.service;

import com.extractpdf4j.ocr.OcrFieldSchema;
import java.util.*;
import java.util.stream.Collectors;

/** Narrow public API options; model paths, commands and resource ceilings are controlled by the server. */
public record DocumentOcrRequest(String language,int dpi,String pages,boolean adaptive,boolean autoOrientation,
        boolean mrzRetry,boolean pageRecovery,boolean visualArtifacts,String requiredKeys,String uniqueKeys,String format) {
    public DocumentOcrRequest{
        if(language==null||!language.matches("[A-Za-z0-9_+]{1,64}")||dpi<100||dpi>300
                ||pages==null||!pages.matches("all|[0-9, -]{1,128}")||!Set.of("json","csv").contains(format))
            throw new IllegalArgumentException("Invalid OCR request options");
        keys(requiredKeys);keys(uniqueKeys);
    }
    public static DocumentOcrRequest defaults(String language){return new DocumentOcrRequest(language,300,"all",false,false,false,true,true,"","","json");}
    public OcrFieldSchema schema(){return new OcrFieldSchema(keys(requiredKeys),keys(uniqueKeys));}
    private static Set<String> keys(String raw){
        if(raw==null||raw.isBlank())return Set.of();
        if(raw.length()>1024)throw new IllegalArgumentException("Schema too large");
        var result=Arrays.stream(raw.split(",",-1)).map(String::strip).collect(Collectors.toSet());
        if(result.size()>32||result.stream().anyMatch(v->!v.matches("[\\p{L}\\p{M}\\p{N}_]{1,64}")))throw new IllegalArgumentException("Invalid schema keys");
        return result;
    }
}
