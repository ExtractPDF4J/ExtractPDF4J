package com.extractpdf4j.ocr;

import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Bounded independent-document parallel processing; callbacks receive completed results without retaining all OCR evidence. */
public final class OcrBatchProcessor {
    private OcrBatchProcessor(){}
    public record Result(int inputIndex,OcrDocument document,String errorCode,long elapsedMillis){
        public boolean success(){return document!=null;}
    }
    public static void process(List<Path> inputs,int workers,Duration deadline,
            Function<Path,IntelligentOcrParser> factory,Consumer<Result> consumer)throws IOException{
        Objects.requireNonNull(factory);Objects.requireNonNull(consumer);
        inputs=List.copyOf(inputs);
        if(inputs.size()>100||workers<1||workers>4||deadline==null||deadline.isZero()||deadline.isNegative()||deadline.compareTo(Duration.ofHours(1))>0)
            throw new IllegalArgumentException("Batch limits: 100 documents, 1-4 workers, positive deadline up to one hour");
        if(inputs.isEmpty())return;
        long start=System.nanoTime(),limit=deadline.toNanos();
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(workers,inputs.size()),r->{Thread t=new Thread(r,"extractpdf4j-ocr-batch");t.setDaemon(true);return t;});
        var completion=new ExecutorCompletionService<Result>(pool);
        List<Future<Result>> active=new ArrayList<>();
        int next=0,done=0;
        try{
            while(next<Math.min(workers,inputs.size())){active.add(submit(completion,inputs,next,factory));next++;}
            while(done<inputs.size()){
                long remaining=limit-(System.nanoTime()-start);
                if(remaining<=0)throw new IOException("OCR batch deadline exceeded; completed callbacks remain valid");
                Future<Result> future=completion.poll(remaining,TimeUnit.NANOSECONDS);
                if(future==null)throw new IOException("OCR batch deadline exceeded; completed callbacks remain valid");
                active.remove(future);
                Result result=future.get();done++;
                consumer.accept(result);
                if(next<inputs.size()){active.add(submit(completion,inputs,next,factory));next++;}
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("OCR batch cancelled");}
        catch(ExecutionException e){throw new IOException("OCR batch worker failed",e.getCause());}
        finally{for(var future:active)future.cancel(true);pool.shutdownNow();}
    }
    private static Future<Result> submit(ExecutorCompletionService<Result> completion,List<Path> inputs,int index,Function<Path,IntelligentOcrParser> factory){
        return completion.submit(()->{
            long started=System.nanoTime();
            try{
                var parser=Objects.requireNonNull(factory.apply(inputs.get(index)));
                var doc=parser.parseDocument();return new Result(index,doc,null,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
            }catch(IOException|RuntimeException e){
                return new Result(index,null,Thread.currentThread().isInterrupted()?"CANCELLED":"PROCESSING_FAILED",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
            }
        });
    }
}
