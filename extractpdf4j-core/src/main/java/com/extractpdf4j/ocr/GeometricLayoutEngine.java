package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.stream.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/** Bounded ruled-grid reconstruction, conservative borderless proposals and XY-cut reading order.
 * This is a geometry baseline, not a trained document-understanding model. */
public final class GeometricLayoutEngine implements OcrLayoutEngine {
    private record Segment(double fixed,double start,double end) {}
    private record Run(List<Integer> ids,Box box) {}
    @Override public OcrLayout analyze(BufferedImage image,Result result) {
        // TrOCR emits genuine detected lines in its orientation-corrected
        // logical order with boxes mapped back to the original pixels. Re-cutting
        // sideways original geometry would destroy that order. This specialized
        // path intentionally does not infer tables from handwritten lines.
        if(result.engine().equals("trocr")&&result.words().stream().allMatch(w->w.granularity()==Granularity.LINE)){
            List<Block> blocks=new ArrayList<>();
            for(int i=0;i<result.words().size();i++){
                Word w=result.words().get(i);blocks.add(new Block(Kind.TEXT,w.box(),w.text(),List.of(i),i));
            }
            return new OcrLayout(blocks,List.of(),List.of("Handwriting line recognition: verify reading order and all values; table structure is not inferred"));
        }
        return analyze(image,result.words());
    }
    public OcrLayout analyze(BufferedImage image,List<Word> inputWords) {
        Objects.requireNonNull(image);List<Word> words=List.copyOf(inputWords);
        List<String> warnings=new ArrayList<>();
        if(words.size()>20_000) return new OcrLayout(List.of(),List.of(),List.of("Layout token budget exceeded"));
        List<Grid> tables=ruled(image,words);
        Set<Integer> used=new HashSet<>();
        for(Grid t:tables) for(Cell c:t.cells())used.addAll(c.tokenIndices());
        // Unassigned observations inside a ruled grid must not seed a second,
        // fabricated borderless table. Keep them as independent text blocks.
        Set<Integer> reserved=new HashSet<>(used);
        for(int i=0;i<words.size();i++){
            Box b=words.get(i).box();
            if(tables.stream().anyMatch(t->t.box().contains(b.x()+b.width()/2,b.y()+b.height()/2)))reserved.add(i);
        }
        tables.addAll(borderless(words,reserved));
        for(Grid t:tables) { warnings.addAll(t.warnings());for(Cell c:t.cells())used.addAll(c.tokenIndices()); }
        List<Block> blocks=new ArrayList<>();
        for(Grid t:tables) {
            var ids=t.cells().stream().flatMap(c->c.tokenIndices().stream()).distinct().toList();
            blocks.add(new Block(t.kind(),t.box(),t.asTable().asList().stream().map(row->String.join("\t",row)).collect(Collectors.joining("\n")),ids,0));
        }
        List<Integer> remaining=IntStream.range(0,words.size()).filter(i->!used.contains(i)).boxed().toList();
        double height=medianHeight(words);
        for(var region:paragraphs(OcrReadingOrder.regions(remaining,words,height),words,height)) {
            String text=lines(region,words).stream().map(line->text(line,words)).collect(Collectors.joining("\n"));
            blocks.add(new Block(Kind.TEXT,bounds(region,words),text,region,0));
        }
        // Treat tables as indivisible blocks when determining the page reading order.
        List<Word> proxies=blocks.stream().map(b->new Word(b.text(),-1,b.box(),0,0,0,0)).toList();
        List<Integer> order=OcrReadingOrder.regions(IntStream.range(0,blocks.size()).boxed().toList(),proxies,height).stream().flatMap(List::stream).toList();
        List<Block> ordered=new ArrayList<>();
        for(int i:order) {var b=blocks.get(i);ordered.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size()));}
        return new OcrLayout(ordered,tables,warnings.stream().distinct().toList());
    }
    /** Regroup aligned prose after column ordering without folding form fields into paragraphs. */
    private static List<List<Integer>> paragraphs(List<List<Integer>> regions,List<Word> words,double height) {
        List<List<Integer>> result=new ArrayList<>();
        Box prior=null;
        for(var ids:regions) {
            Box box=bounds(ids,words);
            boolean prose=ids.size()>=3 && box.height()<2*height && box.width()>6*height
                    && ids.stream().noneMatch(i->words.get(i).text().endsWith(":"));
            double gap=prior==null?0:box.y()-prior.y()-prior.height();
            if(prose && prior!=null && gap>=0 && gap<=1.8*height && Math.abs(box.x()-prior.x())<=height)
                result.get(result.size()-1).addAll(ids);
            else result.add(new ArrayList<>(ids));
            prior=prose?box:null;
        }
        return result;
    }
    private List<Grid> ruled(BufferedImage source,List<Word> words) {
        int step=Math.max(1,(int)Math.ceil(Math.max(source.getWidth(),source.getHeight())/1400.0));
        int width=(source.getWidth()+step-1)/step,height=(source.getHeight()+step-1)/step;
        // Min-pool to the bounded grid so thin ruled lines survive downsampling.
        // Estimate the paper tone locally, letting faint gray rules through
        // only if they are genuinely darker than their own background.
        int[][] gray=new int[height][width];for(int[] row:gray)Arrays.fill(row,255);
        var scan=new LuminanceRows(source);
        for(int y=0;y<source.getHeight();y++) {
            int[] row=scan.read(y),dest=gray[y/step];
            if(step==1)System.arraycopy(row,0,dest,0,width);
            else for(int x=0;x<row.length;x++)dest[x/step]=Math.min(dest[x/step],row[x]);
        }
        boolean[][] ink=new boolean[height][width];
        int tile=32;
        for(int y0=0;y0<height;y0+=tile)for(int x0=0;x0<width;x0+=tile){
            int y1=Math.min(height,y0+tile),x1=Math.min(width,x0+tile);
            int[] histogram=new int[256];int pixels=(y1-y0)*(x1-x0);
            for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)histogram[gray[y][x]]++;
            int paper=255,total=0;
            for(int v=0;v<256;v++){total+=histogram[v];if(total>=pixels*.8){paper=v;break;}}
            for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
                int value=gray[y][x];
                ink[y][x]=value<120 || value<=180&&paper-value>=48;
            }
        }
        List<Segment> horizontal=consolidate(segments(ink,true,Math.max(30,width/8),step),step);
        List<Segment> vertical=segments(ink,false,Math.max(25,height/20),step);
        List<List<Segment>> groups=new ArrayList<>();
        for(Segment s:horizontal) {
            List<Segment> group=groups.stream().filter(g->Math.abs(g.get(0).start-s.start)<step*5 && Math.abs(g.get(0).end-s.end)<step*5).findFirst().orElse(null);
            if(group==null){group=new ArrayList<>();groups.add(group);}group.add(s);
        }
        List<Grid> result=new ArrayList<>();
        for(var group:groups) {
            if(group.size()<2 || result.size()>=32)continue;
            group.sort(Comparator.comparingDouble(Segment::fixed));
            List<List<Segment>> parts=new ArrayList<>();List<Segment> part=new ArrayList<>();
            double typical=group.size()>2?median(IntStream.range(1,group.size()).mapToDouble(i->group.get(i).fixed-group.get(i-1).fixed).toArray()):Double.POSITIVE_INFINITY;
            for(Segment s:group) {
                if(!part.isEmpty() && s.fixed-part.get(part.size()-1).fixed>typical*4){parts.add(part);part=new ArrayList<>();}
                part.add(s);
            }parts.add(part);
            for(var band:parts) {
                if(band.size()<2)continue;
                double left=band.get(0).start,right=band.get(0).end,top=band.get(0).fixed,bottom=band.get(band.size()-1).fixed;
                if(right-left<40||bottom-top<20)continue;
                List<Segment> vs=vertical.stream().filter(s->s.fixed>=left-step*3&&s.fixed<=right+step*3&&overlap(s.start,s.end,top,bottom)>=Math.max(20,(bottom-top)*.2)).toList();
                List<Segment> hs=horizontal.stream().filter(s->s.fixed>=top-step&&s.fixed<=bottom+step&&overlap(s.start,s.end,left,right)>=(right-left)*.2).toList();
                List<Double> xs=coordinates(vs,left,right,step*3),ys=coordinates(hs,top,bottom,step*3);
                int rawRowBoundaries=ys.size();
                ys=collapseDuplicateRowRules(ys,hs,words,left,right,step*3);
                if(xs.size()<3||ys.size()<3||(xs.size()-1)*(ys.size()-1)>4000)continue;
                Box box=new Box(left,top,right-left,bottom-top);
                if(result.stream().anyMatch(t->intersection(t.box(),box)>.9*box.width()*box.height()))continue;
                Grid grid=grid(xs,ys,hs,vs,words,Kind.RULED_TABLE,step*3);
                if(ys.size()<rawRowBoundaries){
                    var warnings=new ArrayList<>(grid.warnings());
                    warnings.add("Nearby partial rule projection omitted from row boundaries; inspect source geometry");
                    grid=new Grid(grid.kind(),grid.box(),grid.rows(),grid.columns(),grid.cells(),warnings,grid.issues());
                }
                int assigned=grid.cells().stream().mapToInt(c->c.tokenIndices().size()).sum();
                // A genuinely ruled table may contain only ambiguous neural
                // lines. Preserve its empty structural cells for independent
                // cell recovery, but require at least two real in-grid lines.
                if(assigned<2){
                    long spanningLines=words.stream().filter(w->w.granularity()==Granularity.LINE
                            &&box.contains(w.box().x()+w.box().width()/2,w.box().y()+w.box().height()/2)).count();
                    if(spanningLines<2||grid.warnings().stream().noneMatch(w->w.contains("unassigned to cells")))continue;
                }
                result.removeIf(t->intersection(t.box(),box)>.9*t.box().width()*t.box().height());result.add(grid);
            }
        }
        return result;
    }
    // A slightly slanted rule projects onto several adjacent scanlines. Join
    // strongly overlapping projections within one thin band, never across a gutter.
    private static List<Segment> consolidate(List<Segment> lines,int step) {
        var bands=new ArrayList<Segment>();
        var starts=new ArrayList<Double>();
        for(var line:lines) {
            int match=-1;
            for(int i=bands.size()-1;i>=0;i--) {
                if(line.fixed-starts.get(i)>6*step)break;
                var band=bands.get(i);
                if(line.fixed<=band.fixed || line.fixed-band.fixed>2*step)continue;
                double shared=overlap(band.start,band.end,line.start,line.end);
                if(shared>=.5*Math.min(band.end-band.start,line.end-line.start)){match=i;break;}
            }
            if(match<0) {
                bands.add(line);
                starts.add(line.fixed);
            } else {
                var band=bands.get(match);
                bands.set(match,new Segment(line.fixed,Math.min(band.start,line.start),Math.max(band.end,line.end)));
            }
        }
        for(int i=0;i<bands.size();i++) {
            var band=bands.get(i);
            bands.set(i,new Segment((starts.get(i)+band.fixed)/2,band.start,band.end));
        }
        return bands;
    }
    private static List<Segment> segments(boolean[][] ink,boolean horizontal,int minimum,int step) {
        List<Segment> raw=new ArrayList<>();int outer=horizontal?ink.length:ink[0].length,inner=horizontal?ink[0].length:ink.length;
        for(int a=0;a<outer;a++) {
            int start=-1,last=-1,gap=0,count=0;
            for(int b=0;b<=inner+1;b++) {
                boolean dark=b<inner&&(horizontal?ink[a][b]:ink[b][a]);
                if(dark){if(start<0)start=b;last=b;gap=0;count++;}
                else if(start>=0 && ++gap>1) {
                    if(last-start+1>=minimum&&count>=.9*(last-start+1))raw.add(new Segment(a*step,start*step,(last+1)*step));
                    start=-1;count=0;gap=0;
                }
            }
        }
        List<Segment> merged=new ArrayList<>();
        for(Segment s:raw) {
            int match=-1;
            for(int i=Math.max(0,merged.size()-20);i<merged.size();i++) {var p=merged.get(i);if(Math.abs(p.fixed-s.fixed)<=step*2&&Math.abs(p.start-s.start)<=step*3&&Math.abs(p.end-s.end)<=step*3){match=i;break;}}
            if(match<0)merged.add(s);else {var p=merged.get(match);merged.set(match,new Segment((p.fixed+s.fixed)/2,Math.min(p.start,s.start),Math.max(p.end,s.end)));}
        }return merged;
    }
    private static List<Double> coordinates(List<Segment> lines,double min,double max,double tolerance) {
        List<Double> sorted=lines.stream().map(Segment::fixed).filter(v->v>=min-tolerance&&v<=max+tolerance).sorted().toList();
        List<Double> out=new ArrayList<>();
        for(double v:sorted)if(out.isEmpty()||v-out.get(out.size()-1)>tolerance)out.add(Math.max(min,Math.min(max,v)));
        return out;
    }
    /**
     * A projected or slanted horizontal rule can leave a short secondary
     * segment in a neighboring scanline band. Do not turn that fragment into
     * an extra row if it is close to a stronger full-width rule, the intervening
     * strip has no token centers, and both neighboring rows are much taller.
     * Two full-width rules, occupied narrow rows and table edges are retained.
     */
    private static List<Double> collapseDuplicateRowRules(List<Double> input,List<Segment> rules,
            List<Word> words,double left,double right,double tolerance){
        if(input.size()<5||words.isEmpty())return input;
        double glyph=medianHeight(words);
        var ys=new ArrayList<>(input);
        for(int i=1;i+2<ys.size();){
            double a=ys.get(i),b=ys.get(i+1),gap=b-a;
            if(gap>Math.min(glyph*.6,tolerance*3)||ys.get(i)-ys.get(i-1)<gap*3||
                    ys.get(i+2)-b<gap*3){i++;continue;}
            double topCoverage=ruleCoverage(rules,a,left,right,tolerance*.5),
                    bottomCoverage=ruleCoverage(rules,b,left,right,tolerance*.5);
            boolean topStrong=topCoverage>=.8,bottomStrong=bottomCoverage>=.8;
            if(topStrong==bottomStrong||Math.min(topCoverage,bottomCoverage)>.65){i++;continue;}
            boolean occupied=words.stream().anyMatch(w->{
                Box box=w.box();double cx=box.x()+box.width()/2,cy=box.y()+box.height()/2;
                return cx>=left&&cx<=right&&cy>=a&&cy<=b;
            });
            if(occupied){i++;continue;}
            ys.remove(topStrong?i+1:i);
            // Do not recursively collapse an entire succession of nearby rows.
            i++;
        }
        return ys;
    }
    private static double ruleCoverage(List<Segment> rules,double fixed,double left,double right,double tolerance){
        return rules.stream().filter(r->Math.abs(r.fixed-fixed)<=tolerance)
                .mapToDouble(r->overlap(r.start,r.end,left,right)/(right-left)).max().orElse(0);
    }
    private static Grid grid(List<Double> xs,List<Double> ys,List<Segment> hs,List<Segment> vs,List<Word> words,Kind kind,double tolerance) {
        int rows=ys.size()-1,cols=xs.size()-1;int[] parent=IntStream.range(0,rows*cols).toArray();
        for(int r=0;r<rows;r++)for(int c=0;c<cols;c++) {
            int id=r*cols+c;
            if(c+1<cols&&!border(vs,xs.get(c+1),ys.get(r),ys.get(r+1),tolerance))union(parent,id,id+1);
            if(r+1<rows&&!border(hs,ys.get(r+1),xs.get(c),xs.get(c+1),tolerance))union(parent,id,id+cols);
        }
        Map<Integer,List<Integer>> components=new LinkedHashMap<>();
        for(int id=0;id<parent.length;id++)components.computeIfAbsent(root(parent,id),k->new ArrayList<>()).add(id);
        List<String> warnings=new ArrayList<>();
        boolean ambiguous=false;
        for(var component:components.values()) {
            int r0=rows,c0=cols,r1=0,c1=0;
            for(int id:component){r0=Math.min(r0,id/cols);r1=Math.max(r1,id/cols);c0=Math.min(c0,id%cols);c1=Math.max(c1,id%cols);}
            if(component.size()!=(r1-r0+1)*(c1-c0+1)) {
                ambiguous=true;for(int id:component)parent[id]=id;
            }
        }
        if(ambiguous){warnings.add("Nonrectangular missing-border region; retained separate cells instead of inventing a merged span");components.clear();for(int id=0;id<parent.length;id++)components.computeIfAbsent(root(parent,id),k->new ArrayList<>()).add(id);}
        Map<Integer,List<Integer>> tokens=new HashMap<>();
        Box outer=new Box(xs.get(0),ys.get(0),xs.get(cols)-xs.get(0),ys.get(rows)-ys.get(0));
        for(int i=0;i<words.size();i++) {
            var w=words.get(i);double cx=w.box().x()+w.box().width()/2,cy=w.box().y()+w.box().height()/2;
            if(!outer.contains(cx,cy))continue;
            int r=locate(ys,cy),c=locate(xs,cx);tokens.computeIfAbsent(root(parent,r*cols+c),k->new ArrayList<>()).add(i);
            if(w.granularity()==Granularity.LINE)warnings.add("Line-level OCR geometry in table; cell placement requires review");
        }
        List<Cell> cells=new ArrayList<>();
        for(var entry:components.entrySet()) {
            int r0=rows,c0=cols,r1=0,c1=0;
            for(int id:entry.getValue()){r0=Math.min(r0,id/cols);r1=Math.max(r1,id/cols);c0=Math.min(c0,id%cols);c1=Math.max(c1,id%cols);}
            if(entry.getValue().size()!=(r1-r0+1)*(c1-c0+1))warnings.add("Nonrectangular missing-border region; merged-cell span is ambiguous");
            var ids=tokens.getOrDefault(entry.getKey(),List.of());
            Box box=new Box(xs.get(c0),ys.get(r0),xs.get(c1+1)-xs.get(c0),ys.get(r1+1)-ys.get(r0));
            // A whole neural line straddling cells has no trustworthy cell
            // assignment. Do not put an entire amount/description line into its
            // midpoint cell; the original token remains in the page text graph.
            List<Integer> assigned=new ArrayList<>();
            for(int i:ids){
                Word word=words.get(i);Box observed=word.box();
                boolean crosses=intersection(observed,box)<observed.width()*observed.height()*.8;
                if(crosses&&word.granularity()==Granularity.LINE){
                    warnings.add("Line-level OCR crosses cell borders; kept as separate review text, unassigned to cells");
                    continue;
                }
                if(crosses)warnings.add("OCR token crosses a cell border; content was not split or guessed");
                assigned.add(i);
            }
            // Preserve raw token references, even when a physical divider is
            // mistaken for punctuation in an otherwise populated cell.
            var visible=assigned.stream().filter(i->!divider(words.get(i),box,vs,tolerance)).toList();
            if(visible.isEmpty())visible=assigned;
            if(visible.size()!=assigned.size())
                warnings.add("Vertical rule omitted from cell text; original OCR token retained for review");
            cells.add(new Cell(r0,c0,r1-r0+1,c1-c0+1,box,multiline(visible,words),assigned));
        }
        return new Grid(kind,outer,rows,cols,cells,warnings.stream().distinct().toList());
    }
    private static boolean divider(Word word,Box cell,List<Segment> rules,double tolerance) {
        if(!word.text().equals("|") || word.granularity()!=Granularity.WORD)return false;
        Box ink=word.box();
        if(ink.width()>=ink.height() || ink.height()<cell.height()*.2)return false;
        for(var line:rules) {
            if(Math.min(Math.abs(line.fixed-cell.x()),Math.abs(line.fixed-cell.x()-cell.width()))>tolerance)continue;
            if(line.fixed>=ink.x() && line.fixed<=ink.x()+ink.width()
                    && line.start<=cell.y()+tolerance && line.end>=cell.y()+cell.height()-tolerance
                    && line.start<ink.y() && line.end>ink.y()+ink.height())return true;
        }
        return false;
    }
    private static boolean border(List<Segment> lines,double fixed,double start,double end,double tolerance) {
        // A short dropout in a scanned rule should not create a merged cell.
        // Require both endpoints, a narrow gap and actual ink on both sides.
        double length=end-start;
        double fromStart=start,fromEnd=end;
        for(Segment segment:lines) {
            if(Math.abs(segment.fixed-fixed)>tolerance)continue;
            double covered=overlap(segment.start,segment.end,start,end);
            if(covered>=length*.8)return true;
            // Nearby parallel strokes or overlapping projections can come from
            // different rules on a slanted page. Only join collinear fragments.
            if(covered<length*.2 || Math.abs(segment.fixed-fixed)>.5)continue;
            if(segment.start<=start+tolerance)fromStart=Math.max(fromStart,segment.end);
            if(segment.end>=end-tolerance)fromEnd=Math.min(fromEnd,segment.start);
        }
        return fromStart>start && fromEnd<end && fromEnd>fromStart && fromEnd-fromStart<=Math.min(length*.12,3*tolerance)
                && fromStart>=start+length*.2 && fromEnd<=end-length*.2;
    }
    private static int root(int[] p,int i){while(p[i]!=i){p[i]=p[p[i]];i=p[i];}return i;}
    private static void union(int[] p,int a,int b){p[root(p,a)]=root(p,b);}
    private static int locate(List<Double> values,double p){for(int i=1;i<values.size();i++)if(p<values.get(i))return i-1;return values.size()-2;}
    private static double overlap(double a,double b,double c,double d){return Math.max(0,Math.min(b,d)-Math.max(a,c));}
    private static double intersection(Box a,Box b){return overlap(a.x(),a.x()+a.width(),b.x(),b.x()+b.width())*overlap(a.y(),a.y()+a.height(),b.y(),b.y()+b.height());}
    private static List<Grid> borderless(List<Word> words,Set<Integer> used) {
        List<List<Integer>> rows=lines(IntStream.range(0,words.size()).filter(i->!used.contains(i)).boxed().toList(),words);
        double height=medianHeight(words);List<Grid> tables=new ArrayList<>();
        for(int start=0;start<rows.size();start++) {
            var seed=runs(rows.get(start),words,height);if(seed.size()<2||seed.size()>12)continue;
            boolean itemAmounts=explicitItemAmountHeader(seed,words);
            // A receipt's item table may have generous line spacing. Only use
            // the relaxed spacing/numeric rule after observing both headers.
            List<List<Run>> bands=new ArrayList<>();bands.add(seed);int last=start;
            for(int next=start+1;next<rows.size();next++) {
                var candidate=runs(rows.get(next),words,height);
                double gap=bounds(rows.get(next),words).y()-bounds(rows.get(next-1),words).y();
                if(gap>height*(itemAmounts?5.5:3.5)||candidate.size()!=seed.size())break;
                if(itemAmounts&&!itemAmountRow(candidate,words))break;
                var reference=itemAmounts?bands.get(bands.size()-1):seed;
                long aligned=IntStream.range(0,seed.size()).filter(i->Math.min(Math.abs(reference.get(i).box.x()-candidate.get(i).box.x()),
                    Math.abs(reference.get(i).box.x()+reference.get(i).box.width()-candidate.get(i).box.x()-candidate.get(i).box.width()))<height*1.2).count();
                if(aligned<2)break;bands.add(candidate);last=next;
            }
            if(bands.size()<3)continue;
            long numeric=bands.stream().skip(1).flatMap(List::stream).filter(run->text(run.ids,words).matches(".*\\d.*")).count();
            boolean compact=bands.stream().flatMap(List::stream).allMatch(run->run.ids.size()<=6);
            if(numeric<bands.size()-1 && (seed.size()<3||!compact))continue;
            List<Integer> all=bands.stream().flatMap(List::stream).flatMap(run->run.ids.stream()).toList();Box outer=bounds(all,words);
            List<Double> xs=new ArrayList<>();xs.add(outer.x());
            boolean separated=true;
            for(int c=1;c<seed.size();c++) {
                int col=c;double right=bands.stream().mapToDouble(b->b.get(col-1).box.x()+b.get(col-1).box.width()).max().orElse(0);
                double left=bands.stream().mapToDouble(b->b.get(col).box.x()).min().orElse(0);
                if(right>=left){separated=false;break;}xs.add((right+left)/2);
            }
            if(!separated)continue;xs.add(outer.x()+outer.width());
            List<Cell> cells=new ArrayList<>();
            for(int r=0;r<bands.size();r++)for(int c=0;c<seed.size();c++) {
                var run=bands.get(r).get(c);cells.add(new Cell(r,c,1,1,run.box,text(run.ids,words),run.ids));
            }
            tables.add(new Grid(Kind.BORDERLESS_TABLE,outer,bands.size(),seed.size(),cells,List.of("Borderless table inferred from repeated alignment; verify cells and headers")));
            used.addAll(all);start=last;
        }return tables;
    }
    private static boolean explicitItemAmountHeader(List<Run> row,List<Word> words){
        return row.size()==2&&Set.of("description","item","service","procedure").contains(
                OcrSemanticRecords.normalize(text(row.get(0).ids,words)))
                &&Set.of("amount","charge","line total","price").contains(
                OcrSemanticRecords.normalize(text(row.get(1).ids,words)));
    }
    private static boolean itemAmountRow(List<Run> row,List<Word> words){
        String description=text(row.get(0).ids,words).strip();
        String normalized=OcrSemanticRecords.normalize(description);
        // A footer or payment summary must never become another service line.
        if(description.endsWith(":")||normalized.matches("(?i)(?:grand total|sub ?total|total(?: paid| due| amount| charge)?|amount (?:paid|due)|balance(?: due)?|tax|gst|vat|discount|shipping|payment(?: method)?)(?: .*)?"))return false;
        String amount=text(row.get(1).ids,words).strip();
        return !normalized.isBlank()&&amount.matches("(?i)(?:[A-Z]{3}\\s*)?[$£€₹]?\\s*-?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{2})?");
    }
    private static List<Run> runs(List<Integer> ids,List<Word> words,double height) {
        List<Run> runs=new ArrayList<>();List<Integer> run=new ArrayList<>();double right=-Double.MAX_VALUE;
        for(int i:ids) {Box b=words.get(i).box();if(!run.isEmpty()&&b.x()-right>height*1.8){runs.add(new Run(List.copyOf(run),bounds(run,words)));run.clear();}run.add(i);right=b.x()+b.width();}
        if(!run.isEmpty())runs.add(new Run(List.copyOf(run),bounds(run,words)));return runs;
    }
    static List<List<Integer>> lines(List<Integer> ids,List<Word> words) {
        List<List<Integer>> lines=new ArrayList<>();
        for(int i:ids.stream().sorted(Comparator.comparingDouble(i->words.get(i).box().y())).toList()) {
            Box b=words.get(i).box();List<Integer> target=null;
            for(int l=lines.size()-1;l>=Math.max(0,lines.size()-5);l--) {
                Box a=bounds(lines.get(l),words);
                if(overlap(a.y(),a.y()+a.height(),b.y(),b.y()+b.height())>=Math.min(a.height(),b.height())*.45){target=lines.get(l);break;}
            }
            if(target==null){target=new ArrayList<>();lines.add(target);}target.add(i);
        }
        for(var line:lines)line.sort(Comparator.comparingDouble(i->words.get(i).box().x()));return lines;
    }
    private static String multiline(List<Integer> ids,List<Word> words){return lines(ids,words).stream().map(l->text(l,words)).collect(Collectors.joining("\n"));}
    private static String text(List<Integer> ids,List<Word> words){return OcrTextOrder.logical(ids,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" "));}
    private static Box bounds(List<Integer> ids,List<Word> words) {
        if(ids.isEmpty())return new Box(0,0,0,0);
        double x=Double.POSITIVE_INFINITY,y=x,right=-x,bottom=-x;
        for(int i:ids){var b=words.get(i).box();x=Math.min(x,b.x());y=Math.min(y,b.y());right=Math.max(right,b.x()+b.width());bottom=Math.max(bottom,b.y()+b.height());}
        return new Box(x,y,right-x,bottom-y);
    }
    private static double medianHeight(List<Word> words){return Math.max(1,median(words.stream().mapToDouble(w->w.box().height()).filter(h->h>0).toArray()));}
    private static double median(double[] v){if(v.length==0)return 10;Arrays.sort(v);return v[v.length/2];}
}
