package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/** Opt-in trained region detection and table topology proposals, grounded in original OCR tokens. */
public final class NeuralLayoutEngine implements OcrLayoutEngine {
    public record Detection(String role,double score,Box box){
        public Detection{
            if(role==null||!role.matches("[a-z0-9_]{1,80}")||!Double.isFinite(score)||score<0||score>1||box==null||box.width()<=0||box.height()<=0)
                throw new IllegalArgumentException("Invalid neural detection");
        }
    }
    @FunctionalInterface public interface Detector {List<Detection> detect(BufferedImage image)throws IOException;}
    private final Detector layout,table;
    private final GeometricLayoutEngine geometric=new GeometricLayoutEngine();
    public NeuralLayoutEngine(Detector layout,Detector table){
        if(layout==null&&table==null)throw new IllegalArgumentException("At least one local model is required");
        this.layout=layout;this.table=table;
    }
    public static NeuralLayoutEngine configured(){
        String l=System.getProperty("extractpdf4j.layout.model",""),t=System.getProperty("extractpdf4j.table.model","");
        return new NeuralLayoutEngine(l.isBlank()?null:i->LocalDocumentModel.detect("layout",Path.of(l),i,.5),
                t.isBlank()?null:i->LocalDocumentModel.detect("table",Path.of(t),i,.6));
    }
    @Override public OcrLayout analyze(BufferedImage image,Result result){
        // Line-level HTR does not supply word-cell geometry. Never partition it.
        if(result.words().stream().anyMatch(w->w.granularity()==Granularity.LINE)){
            OcrLayout base=geometric.analyze(image,result);return warn(base,"Neural topology skipped for line-granularity OCR");
        }
        return analyze(image,result.words());
    }
    @Override public OcrLayout analyze(BufferedImage image,List<Word> words){
        OcrLayout base=geometric.analyze(image,words);
        if(words.size()>6000||words.stream().anyMatch(w->w.granularity()==Granularity.LINE))return warn(base,"Neural layout token/granularity budget");
        List<String> warnings=new ArrayList<>(base.warnings());
        List<Detection> detected=List.of();
        try{if(layout!=null)detected=checked(layout.detect(image),image);}
        catch(IOException|RuntimeException e){warnings.add("Local neural layout unavailable; geometric fallback");}
        List<Grid> grids=new ArrayList<>(base.tables());
        if(table!=null){
            List<Box> proposals=new ArrayList<>(detected.stream().filter(d->d.role().equals("table")).map(Detection::box).toList());
            for(Grid g:grids)if(g.kind()==Kind.BORDERLESS_TABLE&&proposals.stream().noneMatch(p->intersection(p,g.box())>.5*area(g.box())))proposals.add(g.box());
            int attempts=0;
            for(Box p:proposals){
                if(attempts>=4)break;
                // Do not replace independently detected ruled grids.
                if(grids.stream().anyMatch(g->g.kind()==Kind.RULED_TABLE&&intersection(p,g.box())>0))continue;
                int x=Math.max(0,(int)Math.floor(p.x())),y=Math.max(0,(int)Math.floor(p.y()));
                int w=Math.min(image.getWidth()-x,(int)Math.ceil(p.x()+p.width())-x),h=Math.min(image.getHeight()-y,(int)Math.ceil(p.y()+p.height())-y);
                if(w<12||h<12||(long)w*h>4_000_000)continue;
                attempts++;
                try{
                    BufferedImage crop=image.getSubimage(x,y,w,h);
                    List<Detection> structures=checked(table.detect(crop),crop).stream().map(d->new Detection(d.role(),d.score(),new Box(d.box().x()+x,d.box().y()+y,d.box().width(),d.box().height()))).toList();
                    Grid proposal=topology(new Box(x,y,w,h),structures,words);
                    if(proposal==null){warnings.add("Neural table did not yield usable topology");continue;}
                    List<Grid> overlaps=grids.stream().filter(g->intersection(g.box(),proposal.box())>0).toList();
                    Set<Integer> ids=tokenIds(proposal);
                    if(overlaps.stream().anyMatch(g->g.kind()==Kind.RULED_TABLE||!ids.containsAll(tokenIds(g))))continue;
                    grids.removeAll(overlaps);grids.add(proposal);warnings.add("Neural table topology proposal requires review");
                }catch(IOException|RuntimeException e){warnings.add("Local neural table unavailable; geometric fallback");}
            }
        }
        if(detected.isEmpty()&&grids.equals(base.tables()))return new OcrLayout(base.blocks(),base.tables(),warnings);
        List<Block> blocks=new ArrayList<>();Set<Integer> assigned=new HashSet<>();
        for(Grid g:grids){
            List<Integer> ids=new ArrayList<>(tokenIds(g));
            if(ids.stream().anyMatch(assigned::contains))return warn(base,"Conflicting neural table assignments; geometric fallback");
            assigned.addAll(ids);
            String text=g.cells().stream().map(Cell::text).filter(s->!s.isBlank()).collect(Collectors.joining("\n"));
            blocks.add(new Block(g.kind(),g.box(),text,ids,0,"table"));
        }
        for(Detection d:detected.stream().filter(v->!v.role().equals("table")).sorted(Comparator.comparingDouble(Detection::score).reversed()).toList()){
            List<Integer> ids=new ArrayList<>();
            for(int i=0;i<words.size();i++)if(!assigned.contains(i)&&coverage(words.get(i).box(),d.box())>=.65)ids.add(i);
            if(ids.isEmpty())continue;
            assigned.addAll(ids);blocks.add(block(d.box(),ids,words,d.role()));
        }
        // Preserve all remaining source observations, including text a detector missed.
        for(Block b:base.blocks()){
            List<Integer> ids=b.tokenIndices().stream().filter(i->!assigned.contains(i)).toList();
            if(!ids.isEmpty()){assigned.addAll(ids);blocks.add(block(bounds(ids,words),ids,words,b.role()));}
        }
        for(int i=0;i<words.size();i++)if(assigned.add(i))blocks.add(block(words.get(i).box(),List.of(i),words,"text"));
        if(blocks.isEmpty())return new OcrLayout(base.blocks(),grids,warnings);
        List<Word> proxies=new ArrayList<>();
        for(int i=0;i<blocks.size();i++){Block b=blocks.get(i);proxies.add(new Word(b.text(),-1,b.box(),0,0,0,i));}
        double[] heights=words.stream().mapToDouble(w->w.box().height()).filter(v->v>0).sorted().toArray();
        double height=heights.length==0?10:heights[heights.length/2];
        List<Integer> order=OcrReadingOrder.regions(java.util.stream.IntStream.range(0,blocks.size()).boxed().toList(),proxies,height).stream().flatMap(List::stream).toList();
        List<Block> ordered=new ArrayList<>();
        for(int i:order){Block b=blocks.get(i);ordered.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size(),b.role()));}
        if(!detected.isEmpty())warnings.add("Trained layout regions used; reading order requires validation");
        return new OcrLayout(ordered,grids,warnings);
    }
    private static List<Detection> checked(List<Detection> detections,BufferedImage image){
        if(detections==null||detections.size()>128)throw new IllegalArgumentException("Detection budget");
        return detections.stream().filter(d->d.score()>=.5&&d.box().x()>=0&&d.box().y()>=0&&d.box().x()+d.box().width()<=image.getWidth()+1&&d.box().y()+d.box().height()<=image.getHeight()+1).toList();
    }
    static Grid topology(Box region,List<Detection> detections,List<Word> words){
        List<Detection> rows=detections.stream().filter(d->d.role().equals("table_row")).sorted(Comparator.comparingDouble(d->d.box().y()+d.box().height()/2)).toList();
        List<Detection> cols=detections.stream().filter(d->d.role().equals("table_column")).sorted(Comparator.comparingDouble(d->d.box().x()+d.box().width()/2)).toList();
        if(rows.size()<2||cols.size()<2||(long)rows.size()*cols.size()>4000)return null;
        double[] ys=axis(rows,false,region),xs=axis(cols,true,region);
        if(xs==null||ys==null)return null;
        int nr=rows.size(),nc=cols.size();boolean[][] used=new boolean[nr][nc];
        List<int[]> spans=new ArrayList<>();
        for(Detection d:detections.stream().filter(v->v.role().equals("table_spanning_cell")||v.role().equals("table_projected_row_header")).sorted(Comparator.comparingDouble(Detection::score).reversed()).toList()){
            int r0=nr,r1=-1,c0=nc,c1=-1,count=0;
            for(int r=0;r<nr;r++)for(int c=0;c<nc;c++){
                Box b=cellBox(xs,ys,r,c,1,1);
                if(coverage(b,d.box())>=.65){r0=Math.min(r0,r);r1=Math.max(r1,r);c0=Math.min(c0,c);c1=Math.max(c1,c);count++;}
            }
            if(count<2||count!=(r1-r0+1)*(c1-c0+1))continue;
            boolean conflict=false;
            for(int r=r0;r<=r1;r++)for(int c=c0;c<=c1;c++)conflict|=used[r][c];
            if(conflict)continue;
            for(int r=r0;r<=r1;r++)for(int c=c0;c<=c1;c++)used[r][c]=true;
            spans.add(new int[]{r0,c0,r1-r0+1,c1-c0+1});
        }
        for(int r=0;r<nr;r++)for(int c=0;c<nc;c++)if(!used[r][c])spans.add(new int[]{r,c,1,1});
        spans.sort(Comparator.comparingInt((int[] s)->s[0]).thenComparingInt(s->s[1]));
        List<Cell> cells=new ArrayList<>();int assigned=0;
        for(int[] s:spans){
            Box b=cellBox(xs,ys,s[0],s[1],s[2],s[3]);List<Integer> ids=new ArrayList<>();
            for(int i=0;i<words.size();i++)if(coverage(words.get(i).box(),b)>=.8)ids.add(i);
            assigned+=ids.size();cells.add(new Cell(s[0],s[1],s[2],s[3],b,text(ids,words),ids));
        }
        if(assigned<2)return null;
        Box table=new Box(xs[0],ys[0],xs[nc]-xs[0],ys[nr]-ys[0]);
        return new Grid(Kind.BORDERLESS_TABLE,table,nr,nc,cells,List.of("Neural table topology proposal; verify against source"));
    }
    private static double[] axis(List<Detection> d,boolean x,Box region){
        double[] out=new double[d.size()+1];double min=x?region.x():region.y(),max=min+(x?region.width():region.height());
        double previousEnd=0,previousCenter=-1;
        for(int i=0;i<d.size();i++){
            Box b=d.get(i).box();double start=x?b.x():b.y(),end=start+(x?b.width():b.height()),center=(start+end)/2;
            if(i>0&&(center-previousCenter<2||previousEnd-start>.4*(end-start)))return null;
            out[i]=i==0?Math.max(min,start):(previousEnd+start)/2;
            previousEnd=end;previousCenter=center;
        }
        out[d.size()]=Math.min(max,previousEnd);
        for(int i=1;i<out.length;i++)if(out[i]-out[i-1]<2)return null;
        return out;
    }
    private static Box cellBox(double[] x,double[] y,int r,int c,int rs,int cs){return new Box(x[c],y[r],x[c+cs]-x[c],y[r+rs]-y[r]);}
    private static Set<Integer> tokenIds(Grid g){return g.cells().stream().flatMap(c->c.tokenIndices().stream()).collect(Collectors.toCollection(LinkedHashSet::new));}
    private static double area(Box b){return b.width()*b.height();}
    private static double intersection(Box a,Box b){return OcrRegionRouter.overlap(a,b);}
    private static double coverage(Box a,Box b){return area(a)>0?intersection(a,b)/area(a):0;}
    private static String text(List<Integer> ids,List<Word> words){return GeometricLayoutEngine.lines(ids,words).stream().map(l->OcrTextOrder.logical(l,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" "))).collect(Collectors.joining("\n"));}
    private static Block block(Box b,List<Integer> ids,List<Word> w,String role){var order=GeometricLayoutEngine.lines(ids,w).stream().flatMap(l->OcrTextOrder.logical(l,w).stream()).toList();return new Block(Kind.TEXT,b,text(ids,w),order,0,role);}
    private static Box bounds(List<Integer> ids,List<Word> words){
        double x=Double.POSITIVE_INFINITY,y=x,r=0,b=0;
        for(int id:ids){Box v=words.get(id).box();x=Math.min(x,v.x());y=Math.min(y,v.y());r=Math.max(r,v.x()+v.width());b=Math.max(b,v.y()+v.height());}
        return new Box(x,y,r-x,b-y);
    }
    private static OcrLayout warn(OcrLayout base,String warning){var w=new ArrayList<>(base.warnings());w.add(warning);return new OcrLayout(base.blocks(),base.tables(),w);}
}
