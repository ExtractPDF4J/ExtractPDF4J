package com.extractpdf4j.ocr;
import java.util.*;
import java.util.regex.Pattern;
import static com.extractpdf4j.ocr.OcrEngine.Box;

/** Source-addressed logical document relationships. Links are candidates,
 * not inferred chart data, footnote text, identity or document authenticity.
 */
public final class OcrStructureGraph {
    private OcrStructureGraph(){}
    public enum Kind { FOOTNOTE_REFERENCE, TABLE_CAPTION, FIGURE_CAPTION, TABLE_CONTINUATION }
    public enum Source { BLOCK, TABLE, ARTIFACT }
    public record Ref(int page,Source source,int index){}
    public record Link(Kind kind,Ref from,Ref to,boolean requiresReview){}
    private static final Pattern NOTE=Pattern.compile("^\\s*\\[(\\d{1,3})]\\s*\\S");
    private static final Pattern MARKER=Pattern.compile("\\[(\\d{1,3})]");
    private static final Pattern CAPTION=Pattern.compile("(?i)^\\s*(table|figure|fig\\.|chart)\\s+([0-9]+[a-z]?|[a-z])(?:[.:\\s]|$)");
    public static List<Link> infer(OcrDocument document){
        List<Link> links=new ArrayList<>();
        for(var page:document.pages()){
            var blocks=page.evidence().layout().blocks();var tables=page.evidence().layout().tables();
            if(blocks.size()>1000)continue;
            double maxY=blocks.stream().mapToDouble(b->b.box().y()+b.box().height()).max().orElse(0);
            Map<String,List<Integer>> notes=new HashMap<>();
            for(int i=0;i<blocks.size();i++){
                var b=blocks.get(i);var m=NOTE.matcher(b.text());
                if(m.find()&&(b.role().toLowerCase(Locale.ROOT).contains("footnote")||b.box().y()>=maxY*.72))
                    notes.computeIfAbsent(m.group(1),k->new ArrayList<>()).add(i);
            }
            for(int i=0;i<blocks.size();i++){
                var b=blocks.get(i);
                if(NOTE.matcher(b.text()).find())continue;
                var marker=MARKER.matcher(b.text());Set<String> ids=new HashSet<>();while(marker.find()&&ids.size()<16)ids.add(marker.group(1));
                for(String id:ids){if(links.size()>=4096)return List.copyOf(links);var target=notes.getOrDefault(id,List.of());if(target.size()==1&&target.get(0)!=i&&blocks.get(target.get(0)).box().y()>b.box().y())links.add(new Link(Kind.FOOTNOTE_REFERENCE,new Ref(page.number(),Source.BLOCK,i),new Ref(page.number(),Source.BLOCK,target.get(0)),true));}
                var cap=CAPTION.matcher(b.text());if(!cap.find())continue;
                boolean table=cap.group(1).equalsIgnoreCase("table");List<Map.Entry<Ref,Double>> candidates=new ArrayList<>();
                if(table){for(int j=0;j<tables.size();j++){double dist=distance(b.box(),tables.get(j).box());if(dist>=0)candidates.add(Map.entry(new Ref(page.number(),Source.TABLE,j),dist));}}
                else for(int j=0;j<page.artifacts().size();j++){
                    var a=page.artifacts().get(j);if(a.kind()!=OcrVisualArtifacts.Kind.VISUAL_REGION_CANDIDATE)continue;
                    double d=distance(b.box(),a.sourceBox());if(d>=0)candidates.add(Map.entry(new Ref(page.number(),Source.ARTIFACT,j),d));
                }
                candidates.sort(Map.Entry.comparingByValue());
                if(!candidates.isEmpty()&&(candidates.size()==1||candidates.get(1).getValue()-candidates.get(0).getValue()>Math.max(6,b.box().height()*.5)))
                    links.add(new Link(table?Kind.TABLE_CAPTION:Kind.FIGURE_CAPTION,new Ref(page.number(),Source.BLOCK,i),candidates.get(0).getKey(),true));
                if(links.size()>=4096)return List.copyOf(links.subList(0,4096));
            }
        }
        for(var seq:document.tableSequences())for(int i=1;i<seq.sourceTables().size()&&links.size()<4096;i++){
            var a=seq.sourceTables().get(i-1);var b=seq.sourceTables().get(i);
            links.add(new Link(Kind.TABLE_CONTINUATION,new Ref(a.page(),Source.TABLE,a.tableIndex()),new Ref(b.page(),Source.TABLE,b.tableIndex()),true));
        }
        return List.copyOf(links);
    }
    private static double distance(Box a,Box b){
        double overlap=Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()));
        if(overlap<.25*Math.min(a.width(),b.width()))return -1;
        double gap=Math.max(0,Math.max(a.y(),b.y())-Math.min(a.y()+a.height(),b.y()+b.height()));
        if(gap==0||gap>Math.max(40,3*a.height()))return -1;
        return gap;
    }
}
