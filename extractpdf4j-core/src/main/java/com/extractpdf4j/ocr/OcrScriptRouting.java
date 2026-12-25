package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Local script-to-installed-model routing. OSD identifies script, not the spoken language. */
public final class OcrScriptRouting {
    private OcrScriptRouting(){}
    private static final Map<String,List<String>> SCRIPTS=Map.ofEntries(
            Map.entry("Latin",List.of("eng")),Map.entry("Bengali",List.of("ben")),
            Map.entry("Devanagari",List.of("hin","mar","nep","san")),
            Map.entry("Arabic",List.of("ara","fas","urd")),Map.entry("Hebrew",List.of("heb")),
            Map.entry("Cyrillic",List.of("rus","ukr","bul","srp")),
            Map.entry("Han",List.of("chi_sim","chi_tra")),Map.entry("Japanese",List.of("jpn")),
            Map.entry("Korean",List.of("kor")),Map.entry("Tamil",List.of("tam")),Map.entry("Telugu",List.of("tel")),
            Map.entry("Greek",List.of("ell")),Map.entry("Thai",List.of("tha")),Map.entry("Gujarati",List.of("guj")),
            Map.entry("Gurmukhi",List.of("pan")));
    public record Decision(String language,String note){}
    static Decision select(String script,double confidence,Set<String> installed)throws IOException{
        boolean known=confidence>=5&&SCRIPTS.containsKey(script);
        List<String> matching=known?SCRIPTS.get(script).stream().filter(installed::contains).limit(3).toList():List.of();
        if(!matching.isEmpty()){
            var models=new ArrayList<>(matching);
            if(installed.contains("eng")&&!models.contains("eng"))models.add("eng");
            return new Decision(String.join("+",models),"Detected script "+script+"; selected installed models "+String.join("+",models)+
                    ("Latin".equals(script)?"; Latin script alone cannot distinguish languages":"; script routing is not language identification"));
        }
        if(installed.contains("eng"))return new Decision("eng","Script routing inconclusive or suitable model unavailable; English fallback, verify other scripts");
        throw new IOException("Automatic script routing could not select an installed language; configure --ocr-language explicitly");
    }
    public static Decision route(BufferedImage source)throws IOException{
        var data=OcrAdaptivePreparation.probe(source).orElse("");
        var script=Pattern.compile("(?m)^Script:\\s*([A-Za-z]+)\\s*$").matcher(data);
        var confidence=Pattern.compile("(?m)^Script confidence:\\s*([0-9]+(?:\\.[0-9]+)?)\\s*$").matcher(data);
        return select(script.find()?script.group(1):"",confidence.find()?Double.parseDouble(confidence.group(1)):0,installed());
    }
    private static Set<String> installed()throws IOException{
        var output=Files.createTempFile("epdf-langs-",".txt");Process proc=null;
        try{
            proc=new ProcessBuilder(System.getProperty("tesseract.bin","tesseract"),"--list-langs")
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if(!proc.waitFor(5,TimeUnit.SECONDS)||proc.exitValue()!=0||Files.size(output)>65536)throw new IOException("Could not enumerate local Tesseract models");
            var installed=new HashSet<String>();
            for(String line:Files.readAllLines(output))if(line.matches("[A-Za-z0-9_]+"))installed.add(line);
            return Set.copyOf(installed);
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("OCR language discovery interrupted");}
        finally{if(proc!=null&&proc.isAlive())proc.destroyForcibly();Files.deleteIfExists(output);}
    }
}
