package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Bounded trusted local model subprocess; no shell, remote fallback or inherited cloud credentials. */
final class LocalDocumentModel {
    private LocalDocumentModel(){}
    static List<String[]> run(String kind,Path model,BufferedImage image,String tokens,double threshold)throws IOException{
        Path adapter=Path.of(System.getProperty("extractpdf4j.models.adapter","tools/ocr_adapters/document_models.py")).toAbsolutePath();
        if(!Files.isRegularFile(adapter)||!Files.isDirectory(model))throw new IOException("Provision local "+kind+" model and adapter");
        Path dir=Files.createTempDirectory("epdf-document-model-");Process process=null;
        try{
            Path png=dir.resolve("page.png");if(!ImageIO.write(image,"png",png.toFile()))throw new IOException("PNG unavailable");
            var command=new ArrayList<>(List.of(System.getProperty("extractpdf4j.models.python","python3"),adapter.toString(),
                    "--kind",kind,"--model",model.toAbsolutePath().toString(),"--image",png.toString(),"--threshold",Double.toString(threshold)));
            if(tokens!=null){Path path=dir.resolve("tokens.tsv");Files.writeString(path,tokens,StandardCharsets.UTF_8);command.addAll(List.of("--tokens",path.toString()));}
            var builder=new ProcessBuilder(command).directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            var env=builder.environment();Set<String> allowed=Set.of("PATH","SYSTEMROOT","WINDIR","SYSTEMDRIVE","TEMP","TMP","TMPDIR","LANG","LC_ALL","LC_CTYPE","LD_LIBRARY_PATH","DYLD_LIBRARY_PATH","OMP_THREAD_LIMIT");
            env.keySet().removeIf(k->!allowed.contains(k.toUpperCase(Locale.ROOT)));env.put("HOME",dir.toString());env.put("USERPROFILE",dir.toString());
            env.put("HF_HUB_OFFLINE","1");env.put("TRANSFORMERS_OFFLINE","1");env.put("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK","True");
            process=builder.start();process.getOutputStream().close();final Process child=process;
            var read=new FutureTask<byte[]>(()->{try(var input=child.getInputStream()){byte[] bytes=input.readNBytes(2_000_001);if(bytes.length>2_000_000)throw new IOException("Model output budget");return bytes;}});
            Thread thread=new Thread(read,"extractpdf4j-model-output");thread.setDaemon(true);thread.start();
            int seconds=Math.max(1,Math.min(180,Integer.getInteger("extractpdf4j.models.timeout",90)));
            long begin=System.nanoTime();
            byte[] bytes=read.get(seconds,TimeUnit.SECONDS);
            long left=Math.max(1,TimeUnit.SECONDS.toNanos(seconds)-(System.nanoTime()-begin));
            if(!process.waitFor(left,TimeUnit.NANOSECONDS)||process.exitValue()!=0)throw new IOException("Local "+kind+" model failed");
            String[] lines=new String(bytes,StandardCharsets.UTF_8).split("\\R");
            if(lines.length==0||!lines[0].equals("MODEL_TSV_V1")||lines.length>2001)throw new IOException("Malformed model response");
            List<String[]> result=new ArrayList<>();for(int i=1;i<lines.length;i++)if(!lines[i].isBlank())result.add(lines[i].split("\\t",-1));return result;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Local model cancelled");}
        catch(TimeoutException|ExecutionException e){throw new IOException("Local model deadline/output failure",e);}
        finally{
            if(process!=null){process.descendants().forEach(ProcessHandle::destroyForcibly);if(process.isAlive())process.destroyForcibly();}
            try(var paths=Files.walk(dir)){for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
        }
    }
    static List<NeuralLayoutEngine.Detection> detect(String kind,Path model,BufferedImage image,double threshold)throws IOException{
        List<NeuralLayoutEngine.Detection> out=new ArrayList<>();
        try{
            for(String[] v:run(kind,model,image,null,threshold)){
                if(v.length!=6)throw new IOException("Invalid detection");
                var d=new NeuralLayoutEngine.Detection(v[0],Double.parseDouble(v[1]),new OcrEngine.Box(Double.parseDouble(v[2]),Double.parseDouble(v[3]),Double.parseDouble(v[4]),Double.parseDouble(v[5])));
                if(d.box().x()<0||d.box().y()<0||d.box().x()+d.box().width()>image.getWidth()+1||d.box().y()+d.box().height()>image.getHeight()+1)throw new IOException("Out-of-image detection");
                out.add(d);
            }
        }catch(IllegalArgumentException e){throw new IOException("Invalid detection",e);}
        return List.copyOf(out);
    }
}
