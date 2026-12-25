package com.extractpdf4j.ocr;

import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Repeated top/bottom line candidates, based on text and source geometry; never removes content. */
public final class OcrPageZones {
    private OcrPageZones(){}
    public enum Kind { HEADER_CANDIDATE, FOOTER_CANDIDATE }
    public record Occurrence(int page,Box sourceBox,List<Integer> tokenIndices,String observedText){
        public Occurrence{tokenIndices=List.copyOf(tokenIndices);}
    }
    public record Zone(Kind kind,List<Occurrence> occurrences,boolean requiresReview){
        public Zone{occurrences=List.copyOf(occurrences);}
    }
    private record Key(Kind kind,String text){}
    public static List<Zone> detect(List<OcrDocument.Page> pages){
        if(pages.size()<2)return List.of();
        Map<Key,List<Occurrence>> groups=new LinkedHashMap<>();
        for(var page:pages){
            var words=page.evidence().fields().stream().map(f->new Word(f.rawText(),f.confidence(),f.sourceBox(),0,0,0,0)).toList();
            if(words.size()<4)continue;
            var lines=GeometricLayoutEngine.lines(java.util.stream.IntStream.range(0,words.size()).boxed().toList(),words);
            if(lines.size()<4)continue;
            for(Kind kind:Kind.values()){
                var ids=OcrTextOrder.logical(kind==Kind.HEADER_CANDIDATE?lines.get(0):lines.get(lines.size()-1),words);
                String raw=ids.stream().map(i->words.get(i).text()).collect(java.util.stream.Collectors.joining(" "));
                String key=raw.toLowerCase(Locale.ROOT).strip().replaceAll("\\s+"," ");
                // Explicit page-number patterns may vary. Other numbers (e.g. account, amounts) remain exact.
                key=key.replaceAll("(?i)\\bpage\\s+\\d+(?:\\s+(?:of|/)\\s*\\d+)?\\b","page #");
                if(key.length()<5||key.length()>240)continue;
                double x=Double.POSITIVE_INFINITY,y=x,r=0,b=0;
                for(int i:ids){var box=words.get(i).box();x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());}
                groups.computeIfAbsent(new Key(kind,key),k->new ArrayList<>()).add(new Occurrence(page.number(),new Box(x,y,r-x,b-y),ids,raw));
            }
        }
        List<Zone> zones=new ArrayList<>();
        for(var entry:groups.entrySet()){
            var all=entry.getValue();
            if(all.size()<2)continue;
            // Repeated first/last line at nearly the same source position; no claim of true page margin without page geometry.
            var first=all.get(0);
            var aligned=all.stream().filter(o->Math.abs(o.sourceBox().x()-first.sourceBox().x())<=24&&Math.abs(o.sourceBox().y()-first.sourceBox().y())<=36).toList();
            if(aligned.stream().map(Occurrence::page).distinct().count()>=2)zones.add(new Zone(entry.getKey().kind(),aligned,true));
        }
        return List.copyOf(zones);
    }
}
