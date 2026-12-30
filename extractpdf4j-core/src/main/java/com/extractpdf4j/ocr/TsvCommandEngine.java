package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Ocr;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutionException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/** Explicit, local adapter command. No shell, network fallback or automatic document upload. */
public final class TsvCommandEngine implements OcrEngine {
    private final String id;
    private final List<String> command;
    private final Set<Content> content;
    private final Duration timeout;
    public TsvCommandEngine(String id, List<String> command, Set<Content> content, Duration timeout) {
        if (id == null || id.isBlank() || command == null || command.isEmpty() || content == null
                || timeout == null || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofHours(1))>0) throw new IllegalArgumentException("Invalid adapter");
        this.id = id; this.command = List.copyOf(command); this.content = Set.copyOf(content); this.timeout = timeout;
    }
    public String id() { return id; }
    public Set<Content> supportedContent() { return content; }
    /** Optional scope/granularity columns prevent a line score being misrepresented as word confidence. */
    public static Result parse(String id, String tsv) throws IOException {
        String[] lines=tsv.split("\\R");
        if (lines.length==0 || !lines[0].startsWith("level\t")) throw new IOException("Invalid OCR TSV header");
        List<Word> words=new ArrayList<>();
        for(int i=1;i<lines.length;i++) {
            var parsed=Ocr.parseTsv(lines[i]);
            if(parsed.isEmpty()) continue;
            String[] columns=lines[i].split("\t",-1);
            ConfidenceScope scope=ConfidenceScope.WORD; Granularity granularity=Granularity.WORD;
            try {
                if(columns.length>12) scope=ConfidenceScope.valueOf(columns[12]);
                if(columns.length>13) granularity=Granularity.valueOf(columns[13]);
            } catch(IllegalArgumentException e) { throw new IOException("Invalid OCR confidence scope or geometry granularity",e); }
            var w=parsed.get(0);
            if(words.size()>=20_000)throw new IOException("OCR adapter token budget exceeded");
            words.add(new Word(w.text,w.confidence,new Box(w.left,w.top,w.width,w.height),w.block,w.par,w.line,w.word,scope,granularity));
        }
        return new Result(id,words);
    }

    public Result recognize(Request request) throws IOException {
        return parse(id,execute(request,List.of(request.image())));
    }

    String execute(Request request,List<java.awt.image.BufferedImage> images) throws IOException {
        if(images.isEmpty()||images.size()>32)throw new IOException("Invalid OCR batch size");
        if (!content.contains(request.content())) throw new IOException("Engine does not support requested content: " + request.content());
        Path directory=Files.createTempDirectory("ocr-adapter-");
        Path image=directory.resolve(images.size()==1?"page.png":"pages.txt");
        Process process=null;
        Set<ProcessHandle> descendants=new HashSet<>();
        Thread reader=null;
        try {
            List<String> names=new ArrayList<>();
            for(int i=0;i<images.size();i++) {
                Path target=images.size()==1?image:directory.resolve("crop-"+i+".png");
                if(!ImageIO.write(images.get(i),"png",target.toFile()))throw new IOException("PNG encoder unavailable");
                names.add(target.getFileName().toString());
            }
            if(images.size()>1)Files.write(image,names,StandardCharsets.US_ASCII);
            List<String> args = command.stream().map(s -> s.replace("{image}",image.toString())
                    .replace("{language}",request.language()).replace("{psm}",String.valueOf(request.psm()))).toList();
            var builder=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD);
            if(id.equals("tesseract")||id.equals("trocr")){
                // Retain only runtime discovery/localization settings needed by built-in OCR,
                // not application secrets or cloud credentials. Custom adapters remain trusted code.
                var env=builder.environment();
                Set<String> allowed=Set.of("PATH","SYSTEMROOT","WINDIR","SYSTEMDRIVE","TEMP","TMP","TMPDIR","LANG","LC_ALL","LC_CTYPE","TESSDATA_PREFIX","LD_LIBRARY_PATH","DYLD_LIBRARY_PATH","OMP_THREAD_LIMIT");
                env.keySet().removeIf(k->!allowed.contains(k.toUpperCase(Locale.ROOT)));
                env.putIfAbsent("OMP_THREAD_LIMIT","1");
                if(id.equals("tesseract"))builder.directory(directory.toFile());
                else {
                    // Do not inherit cloud credentials or network proxy configuration.
                    env.put("HF_HUB_OFFLINE","1");env.put("TRANSFORMERS_OFFLINE","1");
                    env.put("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK","True");
                    env.put("HOME",directory.toString());env.put("USERPROFILE",directory.toString());
                    builder.directory(directory.toFile());
                }
            }
            process=builder.start();
            process.getOutputStream().close();
            final Process child=process;
            FutureTask<byte[]> output=new FutureTask<>(()->{
                try(var in=child.getInputStream();var data=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];int n;
                    while((n=in.read(buffer))>=0){
                        if(data.size()+n>16_000_000)throw new IOException("OCR adapter output exceeds limit");
                        data.write(buffer,0,n);
                    }
                    return data.toByteArray();
                }
            });
            reader=new Thread(output,"extractpdf4j-ocr-output");reader.setDaemon(true);reader.start();
            long started=System.nanoTime(),limit=timeout.toNanos();
            while(true){
                process.descendants().forEach(descendants::add);
                if(process.waitFor(100,TimeUnit.MILLISECONDS))break;
                if(output.isDone())readOutput(output);
                if(System.nanoTime()-started>limit)throw new IOException("OCR adapter timed out: "+id);
            }
            if(process.exitValue()!=0)throw new IOException("OCR adapter exited "+process.exitValue()+": "+id);
            long remaining=Math.max(1,limit-(System.nanoTime()-started));
            byte[] bytes;
            try{bytes=output.get(remaining,TimeUnit.NANOSECONDS);}
            catch(java.util.concurrent.TimeoutException e){throw new IOException("OCR adapter output stream timed out: "+id,e);}
            catch(ExecutionException e){throw new IOException("OCR adapter output could not be read",e.getCause());}
            return new String(bytes,StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("OCR interrupted");
        } finally {
            if(process!=null){
                process.descendants().forEach(descendants::add);
                descendants.forEach(p->{if(p.isAlive())p.destroyForcibly();});
                if(process.isAlive()){
                    process.destroyForcibly();
                    try{process.waitFor(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                }
                try{process.getInputStream().close();}catch(IOException ignored){}
            }
            if(reader!=null&&reader.isAlive())reader.interrupt();
            try{Files.deleteIfExists(image);}finally{
                if(id.equals("trocr")||images.size()>1){
                    // Local ML runtimes may create caches under the isolated HOME.
                    try(var paths=Files.walk(directory)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
                }else Files.deleteIfExists(directory);
            }
        }
    }
    private static byte[] readOutput(FutureTask<byte[]> output)throws IOException,InterruptedException{
        try{return output.get();}catch(ExecutionException e){throw new IOException("OCR adapter output could not be read",e.getCause());}
    }
}
