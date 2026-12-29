package com.extractpdf4j.ocr;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/** Optional local PP-OCRv5 adapter; no Python/ML dependencies are installed by the Java library. */
public final class PaddleOcrEngine implements OcrEngine {
    private final boolean provisionedOnly;
    public PaddleOcrEngine(){this(false);}
    public PaddleOcrEngine(boolean provisionedOnly){this.provisionedOnly=provisionedOnly;}
    public String id() { return "paddleocr"; }
    public Set<Content> supportedContent() { return Set.of(Content.PRINTED, Content.HANDWRITTEN, Content.MIXED); }
    public Result recognize(Request request) throws IOException {
        ModelAdmission.check(0,1,ModelAdmission.budget());
        Path adapter=Path.of(System.getProperty("extractpdf4j.paddle.adapter", "tools/ocr_adapters/paddleocr_tsv.py"));
        if (!Files.isRegularFile(adapter)) throw new IOException("Install the local PaddleOCR adapter and set extractpdf4j.paddle.adapter");
        var command=new java.util.ArrayList<>(List.of(System.getProperty("extractpdf4j.paddle.python", "python3"), adapter.toAbsolutePath().toString(),
                "--image", "{image}", "--language", "{language}"));
        // Keep 960 as the memory-conscious default. A trusted operator may
        // opt in to higher detector resolution and a local orientation model.
        String limit=System.getProperty("extractpdf4j.paddle.detLimit");
        if(limit!=null){
            try {
                int value=Integer.parseInt(limit);
                if(value<960||value>1920)throw new NumberFormatException();
                command.addAll(List.of("--det-limit",Integer.toString(value)));
            }catch(NumberFormatException e){throw new IOException("Paddle detection limit must be 960..1920",e);}
        }
        String det=System.getProperty("extractpdf4j.paddle.detModel"),rec=System.getProperty("extractpdf4j.paddle.recModel");
        long weights=0;
        if(provisionedOnly||det!=null||rec!=null){
            if(det==null||rec==null||!Files.isDirectory(Path.of(det))||!Files.isDirectory(Path.of(rec)))throw new IOException("Provision local Paddle detection and recognition model directories before enabling automatic neural recovery");
            for(String directory:List.of(det,rec)) {
                Path file=Path.of(directory,"inference.pdiparams");
                if(Files.isRegularFile(file))weights=ModelAdmission.include(weights,file);
            }
            command.addAll(List.of("--det-model-dir",Path.of(det).toAbsolutePath().toString(),"--rec-model-dir",Path.of(rec).toAbsolutePath().toString()));
        }
        String orientation=System.getProperty("extractpdf4j.paddle.orientationModel");
        if(orientation!=null){
            if(!Files.isDirectory(Path.of(orientation)))throw new IOException("Provision local Paddle text-line orientation model");
            Path file=Path.of(orientation,"inference.pdiparams");
            if(Files.isRegularFile(file))weights=ModelAdmission.include(weights,file);
            command.addAll(List.of("--textline-orientation","--orientation-model-dir",Path.of(orientation).toAbsolutePath().toString()));
        }
        try(var lease=ModelAdmission.reserve(weights,ModelAdmission.budget())) {
            return new TsvCommandEngine(id(),command,supportedContent(),Duration.ofSeconds(120)).recognize(request);
        }
    }
}
