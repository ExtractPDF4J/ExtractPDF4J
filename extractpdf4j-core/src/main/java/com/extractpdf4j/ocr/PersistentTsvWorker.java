package com.extractpdf4j.ocr;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import javax.imageio.ImageIO;

/** Single bounded, serialized offline model worker. Frames contain bytes, not shell commands.
 * A timed-out or malformed worker is destroyed before another request may use it. */
public final class PersistentTsvWorker implements AutoCloseable {
    private static final int MAX_BYTES=16_000_000;
    private final List<String> command;
    private final ReentrantLock lock=new ReentrantLock(true);
    private final Duration timeout;
    private final long weights;
    private ModelAdmission.Lease lease;
    private Process process;
    private Path home;
    private BufferedInputStream input;
    private BufferedOutputStream output;
    private boolean closed;
    private long lastUsed=System.nanoTime();
    public PersistentTsvWorker(List<String> command,Duration timeout){
        this(command,timeout,-1);
    }
    PersistentTsvWorker(List<String> command,Duration timeout,long weights){
        this.weights=weights;
        if(command==null||command.isEmpty()||timeout==null||timeout.isZero()||timeout.isNegative()||timeout.compareTo(Duration.ofMinutes(5))>0)
            throw new IllegalArgumentException("Invalid worker configuration");
        this.command=List.copyOf(command);this.timeout=timeout;
    }
    public OcrEngine.Result recognize(String id,OcrEngine.Request request)throws IOException{
        return recognize(id,request,timeout);
    }
    OcrEngine.Result recognize(String id,OcrEngine.Request request,Duration remaining)throws IOException{
        long start=System.nanoTime(),budget=Math.min(timeout.toNanos(),remaining.toNanos());boolean acquired=false;
        Path image=null;
        try{
            acquired=lock.tryLock(budget,TimeUnit.NANOSECONDS);
            if(!acquired)throw new IOException("OCR model worker busy");
            if(closed)throw new IOException("OCR worker closed");
            if(process==null||!process.isAlive()){destroy();start();}
            image=Files.createTempFile(home,"region-",".png");
            if(!ImageIO.write(request.image(),"png",image.toFile()))throw new IOException("PNG encoder unavailable");
            String path=Base64.getEncoder().encodeToString(image.toString().getBytes(StandardCharsets.UTF_8));
            String line="OCR\t"+path+"\t"+(request.psm()==7?"LINE":"PAGE")+"\n";
            final BufferedInputStream in=input;final BufferedOutputStream out=output;
            FutureTask<byte[]> exchange=new FutureTask<>(()->{
                out.write(line.getBytes(StandardCharsets.US_ASCII));out.flush();
                String header=asciiLine(in,96);
                if(header.equals("ERR"))throw new IOException("Local model worker failed recognition");
                if(!header.startsWith("OK\t"))throw new IOException("Malformed model worker frame");
                int n=Integer.parseInt(header.substring(3));
                if(n<0||n>MAX_BYTES)throw new IOException("Worker response exceeds output budget");
                byte[] data=in.readNBytes(n);
                if(data.length!=n)throw new EOFException("Incomplete worker response");
                return data;
            });
            Thread thread=new Thread(exchange,"extractpdf4j-local-model-worker");thread.setDaemon(true);thread.start();
            try{
                long left=budget-(System.nanoTime()-start);
                if(left<=0)throw new TimeoutException();
                byte[] bytes=exchange.get(left,TimeUnit.NANOSECONDS);
                return TsvCommandEngine.parse(id,new String(bytes,StandardCharsets.UTF_8));
            }catch(TimeoutException|ExecutionException e){destroy();exchange.cancel(true);throw new IOException("Local model worker timed out or failed",e);}
        }catch(InterruptedException e){
            if(acquired)destroy();Thread.currentThread().interrupt();throw new InterruptedIOException("Model worker interrupted");
        }catch(IOException|RuntimeException e){if(acquired)destroy();throw e;}
        finally{try{if(image!=null)Files.deleteIfExists(image);}finally{if(acquired){lastUsed=System.nanoTime();lock.unlock();}}}
    }
    private static String asciiLine(InputStream in,int max)throws IOException{
        var b=new ByteArrayOutputStream();int c;
        while((c=in.read())!=-1){if(c=='\n')return b.toString(StandardCharsets.US_ASCII);if(c<32&&c!='\t'||c>126||b.size()>=max)throw new IOException("Invalid model worker header");b.write(c);}
        throw new EOFException("Worker exited");
    }
    private void start()throws IOException{
        if(weights>=0)lease=ModelAdmission.reserve(weights,ModelAdmission.budget());
        home=Files.createTempDirectory("epdf-model-worker-");
        var args=new ArrayList<>(command);args.addAll(List.of("--worker","--worker-root",home.toString()));
        var builder=new ProcessBuilder(args).directory(home.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        var env=builder.environment();
        Set<String> allowed=Set.of("PATH","SYSTEMROOT","WINDIR","SYSTEMDRIVE","TEMP","TMP","TMPDIR","LANG","LC_ALL","LC_CTYPE","LD_LIBRARY_PATH","DYLD_LIBRARY_PATH","OMP_THREAD_LIMIT");
        env.keySet().removeIf(k->!allowed.contains(k.toUpperCase(Locale.ROOT)));
        env.put("HOME",home.toString());env.put("USERPROFILE",home.toString());env.put("HF_HUB_OFFLINE","1");env.put("TRANSFORMERS_OFFLINE","1");env.put("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK","True");
        process=builder.start();input=new BufferedInputStream(process.getInputStream());output=new BufferedOutputStream(process.getOutputStream());
    }
    private void destroy(){
        if(process!=null){process.descendants().forEach(ProcessHandle::destroyForcibly);process.destroyForcibly();
            try{process.waitFor(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            try{process.getInputStream().close();process.getOutputStream().close();}catch(IOException ignored){}process=null;}
        if(home!=null){try(var paths=Files.walk(home)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}catch(IOException ignored){}home=null;}
        input=null;output=null;
        if(lease!=null){lease.close();lease=null;}
    }
    /** Reap only an unused worker; never interrupt an active request. */
    void reapIdle(Duration idle){
        if(lock.tryLock())try{if(process!=null&&System.nanoTime()-lastUsed>=idle.toNanos())destroy();}finally{lock.unlock();}
    }
    boolean running(){if(!lock.tryLock())return true;try{return process!=null&&process.isAlive();}finally{lock.unlock();}}
    @Override public void close(){lock.lock();try{closed=true;destroy();}finally{lock.unlock();}}
}
