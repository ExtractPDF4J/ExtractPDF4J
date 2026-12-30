package com.extractpdf4j.ocr;

import java.io.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Bounded model-worker pool. Admission covers waiting and active pixel
 * footprint, wall deadline and worker count. Not an OS memory sandbox.
 */
public final class OcrWorkerPool implements AutoCloseable {
    public record Metrics(long completed,long failed,long rejected,long peakPixels,long admittedPixels,int runningWorkers,long latencyP95UpperMillis){}
    private static final long[] BUCKETS={10,25,50,100,250,500,1000,2000,5000,10000,30000,60000,120000,300000};
    private final List<PersistentTsvWorker> all;
    private final ArrayBlockingQueue<PersistentTsvWorker> available;
    private final Semaphore admission;
    private final Duration timeout;
    private final long maxPixels;
    private final AtomicLong pixels=new AtomicLong(),peak=new AtomicLong(),completed=new AtomicLong(),failed=new AtomicLong(),rejected=new AtomicLong();
    private final AtomicLongArray latency=new AtomicLongArray(BUCKETS.length);
    private final ScheduledExecutorService reaper;
    private final AtomicBoolean closed=new AtomicBoolean();
    public OcrWorkerPool(List<String> command,Duration timeout,int workers,int queued,long maxPixels,Duration idle){
        this(command,timeout,workers,queued,maxPixels,idle,-1);
    }
    OcrWorkerPool(List<String> command,Duration timeout,int workers,int queued,long maxPixels,Duration idle,long weights){
        if(workers<1||workers>2||queued<0||queued>32||maxPixels<10_000||maxPixels>160_000_000||idle==null||idle.toSeconds()<1||idle.toMinutes()>30||timeout==null||timeout.isNegative()||timeout.isZero()||timeout.toMinutes()>5)
            throw new IllegalArgumentException("Invalid model-worker resource budget");
        this.timeout=timeout;this.maxPixels=maxPixels;admission=new Semaphore(workers+queued,true);available=new ArrayBlockingQueue<>(workers,true);
        var list=new ArrayList<PersistentTsvWorker>();for(int i=0;i<workers;i++){var v=new PersistentTsvWorker(command,timeout,weights);list.add(v);available.add(v);}all=List.copyOf(list);
        reaper=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"extractpdf4j-model-idle-reaper");t.setDaemon(true);return t;});
        reaper.scheduleWithFixedDelay(()->all.forEach(w->w.reapIdle(idle)),Math.max(1,idle.toSeconds()/2),Math.max(1,idle.toSeconds()/2),TimeUnit.SECONDS);
    }
    public OcrEngine.Result recognize(String engine,OcrEngine.Request request)throws IOException{
        long start=System.nanoTime(),size=(long)request.image().getWidth()*request.image().getHeight();
        if(closed.get()||!admission.tryAcquire()){rejected.incrementAndGet();throw new IOException("Local model admission limit");}
        boolean reserved=false;PersistentTsvWorker worker=null;
        try{
            for(;;){long current=pixels.get();if(size>maxPixels-current){rejected.incrementAndGet();throw new IOException("Local model in-flight pixel limit");}
                if(pixels.compareAndSet(current,current+size)){reserved=true;peak.accumulateAndGet(current+size,Math::max);break;}}
            long left=timeout.toNanos()-(System.nanoTime()-start);
            if(left<=0||(worker=available.poll(left,TimeUnit.NANOSECONDS))==null){failed.incrementAndGet();throw new IOException("Local model queue deadline");}
            if(closed.get())throw new IOException("Local model pool closed");
            left=timeout.toNanos()-(System.nanoTime()-start);if(left<=0)throw new IOException("Local model queue deadline");
            try{var result=worker.recognize(engine,request,Duration.ofNanos(left));completed.incrementAndGet();recordLatency(start);return result;}
            catch(IOException|RuntimeException e){failed.incrementAndGet();throw e;}
        }catch(InterruptedException e){Thread.currentThread().interrupt();failed.incrementAndGet();throw new InterruptedIOException("Local model pool cancelled");}
        finally{if(worker!=null)available.offer(worker);if(reserved)pixels.addAndGet(-size);admission.release();}
    }
    private void recordLatency(long start){long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);for(int i=0;i<BUCKETS.length;i++)if(ms<=BUCKETS[i]||i==BUCKETS.length-1){latency.incrementAndGet(i);break;}}
    public Metrics metrics(){
        long count=0;for(int i=0;i<BUCKETS.length;i++)count+=latency.get(i);
        long target=(long)Math.ceil(count*.95),sum=0,p95=0;for(int i=0;i<BUCKETS.length&&count>0;i++){sum+=latency.get(i);if(sum>=target){p95=BUCKETS[i];break;}}
        return new Metrics(completed.get(),failed.get(),rejected.get(),peak.get(),pixels.get(),(int)all.stream().filter(PersistentTsvWorker::running).count(),p95);
    }
    @Override public void close(){if(closed.compareAndSet(false,true)){reaper.shutdownNow();all.forEach(PersistentTsvWorker::close);}}
}
