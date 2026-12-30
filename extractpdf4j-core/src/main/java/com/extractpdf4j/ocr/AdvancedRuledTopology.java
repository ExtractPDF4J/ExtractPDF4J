package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.stream.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/**
 * Connected-rule topology for closed rectangular frames. Interior rules
 * from a disconnected child grid cannot become parent row/column boundaries.
 * Missing and partially observed rules are different: a partial rule never
 * authorizes a merged cell. All coordinates here are in the analysis raster.
 */
final class AdvancedRuledTopology {
    private static final int MAX_RULES=420, MAX_FRAMES=160, MAX_CELLS=4000;
    private record Rule(boolean horizontal,double at,double from,double to) {}
    private record Frame(Box box,List<Rule> borders) {}
    private record Topology(Grid grid,Set<Integer> tokens) {}
    private AdvancedRuledTopology(){}

    static OcrLayout reconstruct(BufferedImage image,List<Word> words,OcrLayout base){
        if(words.size()<4||words.size()>4000||(long)image.getWidth()*image.getHeight()>12_000_000L
                ||words.stream().anyMatch(w->w.granularity()!=Granularity.WORD))return base;
        // A word-height-scaled minimum excludes short glyph strokes; use
        // min-pooling only when the source is larger than the bounded raster.
        double glyph=words.stream().mapToDouble(w->w.box().height()).filter(h->h>0).sorted().skip(words.size()/2).findFirst().orElse(10);
        int step=Math.max(1,(int)Math.ceil(Math.max(image.getWidth(),image.getHeight())/1400.0));
        int w=(image.getWidth()+step-1)/step,h=(image.getHeight()+step-1)/step;
        boolean[][] ink=new boolean[h][w];var reader=new LuminanceRows(image);
        for(int y=0;y<image.getHeight();y++){
            int[] row=reader.read(y);
            for(int x=0;x<image.getWidth();x++)if(row[x]<120)ink[y/step][x/step]=true;
        }
        int minimum=Math.max(14,(int)Math.ceil(glyph*2.4/step));double tol=step*2.5;
        List<Rule> rules=new ArrayList<>(scan(ink,true,minimum,step));
        rules.addAll(scan(ink,false,minimum,step));
        if(rules.size()>MAX_RULES)return base;
        // Outer frames require independently observed closed borders. Frames
        // of individual cells fail the later internal-track/occupancy gate.
        var hs=rules.stream().filter(Rule::horizontal).toList();
        var vs=rules.stream().filter(r->!r.horizontal()).toList();
        var frames=new ArrayList<Frame>();
        for(int i=0;i<hs.size();i++)for(int j=i+1;j<hs.size();j++){
            Rule a=hs.get(i),b=hs.get(j);
            if(b.at()-a.at()<Math.max(glyph*2.5,step*10)||Math.abs(a.from()-b.from())>tol||Math.abs(a.to()-b.to())>tol)continue;
            double x=(a.from()+b.from())/2,r=(a.to()+b.to())/2;
            if(r-x<glyph*4)continue;
            var left=side(vs,x,a.at(),b.at(),tol);var right=side(vs,r,a.at(),b.at(),tol);
            if(left==null||right==null||left==right)continue;
            Box box=new Box(left.at(),a.at(),right.at()-left.at(),b.at()-a.at());
            if(box.width()<=0)continue;
            frames.add(new Frame(box,List.of(a,b,left,right)));
            if(frames.size()>MAX_FRAMES)return base;
        }
        frames.sort(Comparator.comparingDouble((Frame f)->area(f.box())).reversed());
        var found=new ArrayList<Topology>();
        for(Frame frame:frames){
            if(found.size()>=24)break;
            if(found.stream().anyMatch(f->iou(f.grid().box(),frame.box())>.92))continue;
            var p=topology(frame,rules,words,tol,glyph);
            if(p!=null)found.add(p);
        }
        if(found.isEmpty())return base;
        var primary=new ArrayList<>(base.tables());var nested=new ArrayList<>(base.nestedTables());
        boolean changed=false;
        for(Topology t:found){
            Grid grid=t.grid();
            // The biggest valid closed frame owns the primary cells. A
            // strictly interior independent grid can only be a child of a
            // unique containing cell; never a competing primary table.
            var owners=owners(primary,nested,grid,t.tokens(),tol);
            if(owners.size()==1){
                if(nested.size()<12&&!nested.stream().anyMatch(n->iou(n.grid().box(),grid.box())>.9)){
                    var owner=owners.get(0);
                    nested.add(new NestedGrid(owner.parent().box(),owner.cell().box(),grid));changed=true;
                }
                continue;
            }
            if(!owners.isEmpty()||t.tokens().size()<4)continue;
            var overlaps=primary.stream().filter(p->intersection(p.box(),grid.box())>tol*tol).toList();
            if(overlaps.stream().anyMatch(g->!inside(g.box(),grid.box(),tol*2)))continue;
            Set<Integer> old=new HashSet<>();
            overlaps.forEach(g->g.cells().forEach(c->old.addAll(c.tokenIndices())));
            if(!t.tokens().containsAll(old))continue;
            if(overlaps.size()==1&&equivalent(overlaps.get(0),grid))continue;
            // Keep old hierarchy if replacing its parent would orphan it.
            if(nested.stream().anyMatch(n->overlaps.stream().anyMatch(g->g.box().equals(n.parentTable()))))continue;
            // A competing frame may add real structure but may not swallow
            // unrelated observations or erase a verified larger table.
            primary.removeAll(overlaps);primary.add(grid);changed=true;
        }
        if(!changed)return base;
        return AdvancedLayoutRegions.rebuild(base,primary,nested,words,
                "Connected-rule topology reconstructed; isolated nested rules retained separately");
    }
    private record Owner(Grid parent,Cell cell){}
    private static List<Owner> owners(List<Grid> primary,List<NestedGrid> nested,Grid child,Set<Integer> ids,double tol){
        var candidates=new ArrayList<Owner>();
        var grids=new ArrayList<>(primary);nested.forEach(n->grids.add(n.grid()));
        for(Grid g:grids)for(Cell c:g.cells()){
            if(c.tokenIndices().containsAll(ids)&&inside(child.box(),c.box(),0)&&
                    child.box().x()>c.box().x()+tol&&child.box().y()>c.box().y()+tol&&
                    child.box().x()+child.box().width()<c.box().x()+c.box().width()-tol&&
                    child.box().y()+child.box().height()<c.box().y()+c.box().height()-tol)
                candidates.add(new Owner(g,c));
        }
        // A child of a child also lies in the ancestor's cell. A uniquely
        // smallest containing cell is the direct parent.
        candidates.sort(Comparator.comparingDouble(o->area(o.cell().box())));
        if(candidates.size()>1&&area(candidates.get(0).cell().box())<.8*area(candidates.get(1).cell().box()))
            return List.of(candidates.get(0));
        return candidates;
    }
    private static Topology topology(Frame frame,List<Rule> rules,List<Word> words,double tol,double glyph){
        Box box=frame.box();
        var local=rules.stream().filter(r->insideRule(r,box,tol)).toList();
        var connected=new LinkedHashSet<>(frame.borders());var queue=new ArrayDeque<>(connected);
        while(!queue.isEmpty()){
            Rule a=queue.removeFirst();
            for(Rule b:local)if(!connected.contains(b)&&intersects(a,b,tol)){connected.add(b);queue.add(b);}
        }
        var xs=tracks(connected,false,box.x(),box.x()+box.width(),tol);
        var ys=tracks(connected,true,box.y(),box.y()+box.height(),tol);
        int rows=ys.size()-1,cols=xs.size()-1;
        if(rows<2||cols<2||cols>24||rows>150||rows*cols>MAX_CELLS)return null;
        if(!spaced(xs,Math.max(tol*2,glyph*.35))||!spaced(ys,Math.max(tol*2,glyph*.35)))return null;
        int[] parent=IntStream.range(0,rows*cols).toArray();
        for(int r=0;r<rows;r++)for(int c=0;c<cols;c++){
            int id=r*cols+c;
            if(c+1<cols){
                int status=edge(connected,false,xs.get(c+1),ys.get(r),ys.get(r+1),tol);
                if(status<0)return null;if(status==0)join(parent,id,id+1);
            }
            if(r+1<rows){
                int status=edge(connected,true,ys.get(r+1),xs.get(c),xs.get(c+1),tol);
                if(status<0)return null;if(status==0)join(parent,id,id+cols);
            }
        }
        var components=new LinkedHashMap<Integer,List<Integer>>();
        for(int i=0;i<parent.length;i++)components.computeIfAbsent(root(parent,i),k->new ArrayList<>()).add(i);
        record Slot(int r,int c,int rs,int cs,Box box,List<Integer> ids){}
        var slots=new ArrayList<Slot>();
        for(var part:components.values()){
            int loR=rows,loC=cols,hiR=0,hiC=0;
            for(int id:part){loR=Math.min(loR,id/cols);hiR=Math.max(hiR,id/cols);loC=Math.min(loC,id%cols);hiC=Math.max(hiC,id%cols);}
            if(part.size()!=(hiR-loR+1)*(hiC-loC+1))return null;
            Box cell=new Box(xs.get(loC),ys.get(loR),xs.get(hiC+1)-xs.get(loC),ys.get(hiR+1)-ys.get(loR));
            slots.add(new Slot(loR,loC,hiR-loR+1,hiC-loC+1,cell,new ArrayList<>()));
        }
        var used=new HashSet<Integer>();
        for(int i=0;i<words.size();i++){
            Box b=words.get(i).box();
            if(!box.contains(cx(b),cy(b)))continue;
            var containing=slots.stream().filter(s->inside(b,s.box(),tol)&&s.box().contains(cx(b),cy(b))).toList();
            if(containing.size()!=1)return null;
            containing.get(0).ids().add(i);used.add(i);
        }
        if(used.size()<3||slots.stream().filter(s->!s.ids().isEmpty()).count()<3)return null;
        var cells=new ArrayList<Cell>();
        for(var s:slots){
            var ids=GeometricLayoutEngine.lines(s.ids(),words).stream().flatMap(l->OcrTextOrder.logical(l,words).stream()).toList();
            String text=ids.stream().map(i->words.get(i).text()).collect(Collectors.joining(" "));
            cells.add(new Cell(s.r(),s.c(),s.rs(),s.cs(),s.box(),text,ids));
        }
        cells.sort(Comparator.comparingInt(Cell::row).thenComparingInt(Cell::column));
        return new Topology(new Grid(Kind.RULED_TABLE,box,rows,cols,cells,used.size()<4?List.of("Sparse ruled child: unread slots are unresolved; absence of OCR is not evidence of a value"):List.of()),Set.copyOf(used));
    }
    private static int edge(Set<Rule> rules,boolean horizontal,double at,double start,double end,double t){
        var spans=rules.stream().filter(r->r.horizontal()==horizontal&&Math.abs(r.at()-at)<=t)
                .map(r->new double[]{Math.max(start,r.from()),Math.min(end,r.to())}).filter(x->x[1]>x[0]).sorted(Comparator.comparingDouble(x->x[0])).toList();
        double covered=0,last=start;
        for(var s:spans){covered+=Math.max(0,s[1]-Math.max(last,s[0]));last=Math.max(last,s[1]);}
        double length=end-start;
        if(covered>=length-Math.max(t*2,length*.10))return 1;
        if(covered<=Math.max(t,length*.06))return 0;
        return -1;
    }
    private static List<Double> tracks(Set<Rule> rules,boolean horizontal,double start,double end,double tol){
        var out=new ArrayList<Double>();out.add(start);
        rules.stream().filter(r->r.horizontal()==horizontal).map(Rule::at).sorted().forEach(at->{
            if(at>start+tol&&at<end-tol&&at-out.get(out.size()-1)>tol)out.add(at);
        });out.add(end);return out;
    }
    private static boolean spaced(List<Double> v,double min){for(int i=1;i<v.size();i++)if(v.get(i)-v.get(i-1)<min)return false;return true;}
    private static boolean insideRule(Rule r,Box b,double t){
        double fixed0=r.horizontal()?b.y():b.x(),fixed1=fixed0+(r.horizontal()?b.height():b.width());
        double start=r.horizontal()?b.x():b.y(),end=start+(r.horizontal()?b.width():b.height());
        return r.at()>=fixed0-t&&r.at()<=fixed1+t&&r.from()>=start-t&&r.to()<=end+t;
    }
    private static boolean intersects(Rule a,Rule b,double t){
        if(a.horizontal()==b.horizontal())return Math.abs(a.at()-b.at())<=t&&a.from()<=b.to()+t&&b.from()<=a.to()+t;
        Rule h=a.horizontal()?a:b,v=a.horizontal()?b:a;
        return v.at()>=h.from()-t&&v.at()<=h.to()+t&&h.at()>=v.from()-t&&h.at()<=v.to()+t;
    }
    private static Rule side(List<Rule> rules,double at,double from,double to,double t){
        return rules.stream().filter(r->Math.abs(r.at()-at)<=t&&r.from()<=from+t&&r.to()>=to-t)
                .min(Comparator.comparingDouble(r->Math.abs(r.at()-at))).orElse(null);
    }
    private static List<Rule> scan(boolean[][] ink,boolean horizontal,int minimum,int step){
        int outer=horizontal?ink.length:ink[0].length,inner=horizontal?ink[0].length:ink.length;
        var out=new ArrayList<Rule>();
        for(int a=0;a<outer;a++){
            int start=-1,last=-1,count=0;
            for(int b=0;b<=inner;b++){
                boolean dark=b<inner&&(horizontal?ink[a][b]:ink[b][a]);
                if(dark){if(start<0)start=b;last=b;count++;}
                if(start>=0&&(b==inner||b-last>1)){
                    if(last-start+1>=minimum&&count>=.94*(last-start+1)){
                        Rule next=new Rule(horizontal,a*step,start*step,(last+1)*step);
                        int m=-1;
                        for(int k=out.size()-1;k>=0&&k>=out.size()-MAX_RULES;k--){
                            Rule q=out.get(k);
                            if(next.at()-q.at()>step*2.5)break;
                            if(Math.abs(q.from()-next.from())<=2*step&&Math.abs(q.to()-next.to())<=2*step){m=k;break;}
                        }
                        if(m<0)out.add(next);
                        else{Rule q=out.get(m);out.set(m,new Rule(horizontal,(q.at()+next.at())/2,Math.min(q.from(),next.from()),Math.max(q.to(),next.to())));}
                    }
                    start=-1;last=-1;count=0;
                }
            }
            if(out.size()>MAX_RULES)return out;
        }
        return out;
    }
    private static boolean equivalent(Grid a,Grid b){
        if(a.rows()!=b.rows()||a.columns()!=b.columns()||a.cells().size()!=b.cells().size())return false;
        return a.cells().stream().allMatch(c->b.cells().stream().anyMatch(d->c.row()==d.row()&&c.column()==d.column()&&
                c.rowSpan()==d.rowSpan()&&c.columnSpan()==d.columnSpan()&&c.tokenIndices().equals(d.tokenIndices())));
    }
    private static int root(int[] p,int x){while(p[x]!=x){p[x]=p[p[x]];x=p[x];}return x;}
    private static void join(int[] p,int a,int b){p[root(p,a)]=root(p,b);}
    static double area(Box b){return b.width()*b.height();}
    static double cx(Box b){return b.x()+b.width()/2;}
    static double cy(Box b){return b.y()+b.height()/2;}
    static double intersection(Box a,Box b){return Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()))*
            Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));}
    static boolean inside(Box a,Box b,double t){return a.x()>=b.x()-t&&a.y()>=b.y()-t&&a.x()+a.width()<=b.x()+b.width()+t&&a.y()+a.height()<=b.y()+b.height()+t;}
    private static double iou(Box a,Box b){double in=intersection(a,b);return in/(area(a)+area(b)-in);}
}
