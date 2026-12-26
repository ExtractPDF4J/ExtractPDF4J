package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Optional offline English handwriting provider. Detection and recognition models are separately provisioned. */
public final class TrocrOcrEngine implements OcrEngine {
    public String id(){return "trocr";}
    public Set<Content> supportedContent(){return Set.of(Content.HANDWRITTEN);}
    /** Only a trusted operator's explicit model configuration enables automatic handwriting routing. */
    public static boolean provisioned(){
        return System.getProperty("extractpdf4j.trocr.model")!=null && System.getProperty("extractpdf4j.trocr.detModel")!=null;
    }
    private static Path file(String property,String fallback,String description)throws IOException{
        String value=System.getProperty(property,fallback);
        if(value==null||value.isBlank())throw new IOException("Configure "+description);
        return Path.of(value).toAbsolutePath();
    }
    private static int bounded(String property,int defaultValue,int lo,int hi)throws IOException{
        try {
            int value=Integer.parseInt(System.getProperty(property,Integer.toString(defaultValue)));
            if(value<lo||value>hi)throw new NumberFormatException();
            return value;
        }catch(NumberFormatException e){throw new IOException("Invalid bounded TrOCR setting: "+property,e);}
    }
    public Result recognize(Request request)throws IOException{
        if(!supportedContent().contains(request.content()))throw new IOException("TrOCR provider is for English handwriting, not printed or mixed content");
        if(!Set.of("eng","en").contains(request.language().toLowerCase(java.util.Locale.ROOT)))
            throw new IOException("TrOCR English handwriting model requires eng or en language");
        Path adapter=file("extractpdf4j.trocr.adapter","tools/ocr_adapters/trocr_tsv.py","local TrOCR adapter");
        Path model=file("extractpdf4j.trocr.model",null,"local TrOCR model");
        if(!Files.isRegularFile(adapter)||!Files.isRegularFile(model.resolve("model.safetensors")))
            throw new IOException("Provision local TrOCR adapter and safetensors model");
        var command=new ArrayList<>(List.of(System.getProperty("extractpdf4j.trocr.python","python3"),
                adapter.toString(),"--image","{image}","--language",request.language().toLowerCase(java.util.Locale.ROOT),
                "--model-dir",model.toString(),"--threads",Integer.toString(bounded("extractpdf4j.trocr.threads",2,1,4)),
                "--batch-size",Integer.toString(bounded("extractpdf4j.trocr.batch",2,1,4)),
                "--det-limit",Integer.toString(bounded("extractpdf4j.trocr.detLimit",1536,960,1920))));
        if(request.psm()==7)command.add("--single-line");
        else{
            Path det=file("extractpdf4j.trocr.detModel",null,"local handwriting detection model");
            if(!Files.isRegularFile(det.resolve("inference.yml"))||!Files.isRegularFile(det.resolve("inference.pdiparams")))
                throw new IOException("Provision local handwriting detection model");
            command.addAll(List.of("--det-model-dir",det.toString()));
        }
        Result result=new TsvCommandEngine(id(),command,supportedContent(),
                Duration.ofSeconds(bounded("extractpdf4j.trocr.timeout",120,1,300))).recognize(request);
        if(result.words().stream().anyMatch(w->w.granularity()!=Granularity.LINE||w.confidenceScope()!=ConfidenceScope.UNKNOWN||w.confidence()!=-1))
            throw new IOException("TrOCR must return actual line geometry and unknown confidence");
        return result;
    }
}
