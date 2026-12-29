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
    // One process per JVM configuration, not one heavyweight model per page.
    private static OcrWorkerPool worker;
    private static List<String> workerCommand=List.of();
    private static Duration workerTimeout;
    private static long workerWeights;
    private static List<Integer> workerBudget=List.of();
    static {Runtime.getRuntime().addShutdownHook(new Thread(TrocrOcrEngine::closeSharedWorker,"extractpdf4j-trocr-shutdown"));}
    public static synchronized void closeSharedWorker(){if(worker!=null){worker.close();worker=null;workerCommand=List.of();workerTimeout=null;workerBudget=List.of();}}
    public static synchronized OcrWorkerPool.Metrics sharedWorkerMetrics(){return worker==null?new OcrWorkerPool.Metrics(0,0,0,0,0,0,0):worker.metrics();}
    private static synchronized OcrWorkerPool worker(List<String> command,Duration timeout,long weights)throws IOException{
        int workers=bounded("extractpdf4j.trocr.workers",1,1,2),queued=bounded("extractpdf4j.trocr.queue",4,0,32),
                maxPixels=bounded("extractpdf4j.trocr.inflightPixels",40_000_000,10_000,160_000_000),idle=bounded("extractpdf4j.trocr.idleSeconds",120,1,1800);
        List<Integer> budget=List.of(workers,queued,maxPixels,idle);
        if(worker==null||workerWeights!=weights||!workerCommand.equals(command)||!timeout.equals(workerTimeout)||!workerBudget.equals(budget)){
            closeSharedWorker();worker=new OcrWorkerPool(command,timeout,workers,queued,maxPixels,Duration.ofSeconds(idle),weights);workerWeights=weights;workerCommand=List.copyOf(command);workerTimeout=timeout;workerBudget=budget;
        }
        return worker;
    }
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
                "--det-limit",Integer.toString(bounded("extractpdf4j.trocr.detLimit",1536,960,1920)),
                "--beams",Integer.toString(bounded("extractpdf4j.trocr.beams",1,1,4))));
        boolean persistent=Boolean.getBoolean("extractpdf4j.trocr.persistent");
        long weights=Files.size(model.resolve("model.safetensors"));
        String onnx=System.getProperty("extractpdf4j.trocr.encoderOnnx");
        if(Boolean.getBoolean("extractpdf4j.trocr.enhanceLines"))command.add("--enhance-lines");
        if(onnx!=null){if(!Boolean.getBoolean("extractpdf4j.trocr.experimentalOnnx"))throw new IOException("ONNX encoder requires explicit experimental opt-in after validation");Path path=Path.of(onnx).toAbsolutePath();if(!Files.isRegularFile(path))throw new IOException("Provision local ONNX encoder");weights=ModelAdmission.include(weights,path);command.addAll(List.of("--encoder-onnx",path.toString()));}
        if(request.psm()==7&&!persistent)command.add("--single-line");
        else if(request.psm()!=7||TrocrOcrEngine.provisioned()){
            Path det=file("extractpdf4j.trocr.detModel",null,"local handwriting detection model");
            if(!Files.isRegularFile(det.resolve("inference.yml"))||!Files.isRegularFile(det.resolve("inference.pdiparams")))
                throw new IOException("Provision local handwriting detection model");
            weights=ModelAdmission.include(weights,det.resolve("inference.pdiparams"));
            command.addAll(List.of("--det-model-dir",det.toString()));
        }
        ModelAdmission.check(weights,persistent?bounded("extractpdf4j.trocr.workers",1,1,2):1,ModelAdmission.budget());
        Duration timeout=Duration.ofSeconds(bounded("extractpdf4j.trocr.timeout",120,1,300));
        Result result;
        if(persistent){
            // Request paths live under the worker's private root, never in command arguments.
            var stable=new ArrayList<>(command);int imageArg=stable.indexOf("--image");stable.remove(imageArg+1);stable.remove(imageArg);
            result=worker(stable,timeout,weights).recognize(id(),request);
        }else try(var lease=ModelAdmission.reserve(weights,ModelAdmission.budget())) {
            result=new TsvCommandEngine(id(),command,supportedContent(),timeout).recognize(request);
        }
        if(result.words().stream().anyMatch(w->w.granularity()!=Granularity.LINE||w.confidenceScope()!=ConfidenceScope.UNKNOWN||w.confidence()!=-1))
            throw new IOException("TrOCR must return actual line geometry and unknown confidence");
        return result;
    }
}
