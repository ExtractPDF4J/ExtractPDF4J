package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.stream.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/**
 * Conservative second layout hypothesis, only in the remaining text area.
 * Recognizes irregular borderless rectangular grids using repeated row
 * alignment, common whitespace gutters, a textual header and stable
 * text/numerical columns. Doesn't replace a supported existing table,
 * split text inside a token, infer a value in a missing cell or use a vendor
 * or filename rule. Every proposed grid is marked for independent review.
 */
public final class SpatialLayoutReconstruction implements OcrLayoutEngine {
    private static final int MAX_TOKENS=4000,MAX_ROWS=200,MAX_COLUMNS=12,MAX_CANDIDATE_ROWS=60,MAX_ADDITIONAL_TABLES=8;
    private static final java.util.regex.Pattern NUMBER=java.util.regex.Pattern.compile(
            "(?:[A-Z]{3} )?[$£€₹]?-?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?(?:%)?");
    private final OcrLayoutEngine base;
    public SpatialLayoutReconstruction(OcrLayoutEngine base){this.base=Objects.requireNonNull(base);}
    private record Run(List<Integer> ids,Box box){}
    private record Candidate(Grid grid,int lastRow){}
    @Override public OcrLayout analyze(BufferedImage image,List<Word> words){
        return advanced(image,words,base.analyze(image,words));
    }
    @Override public OcrLayout analyze(BufferedImage image,Result result){
        return advanced(image,result.words(),base.analyze(image,result));
    }

    private static OcrLayout advanced(BufferedImage image,List<Word> words,OcrLayout base){
        var ruled=AdvancedRuledTopology.reconstruct(image,words,base);
        var sparse=reconstruct(ruled,words);
        var nested=AdvancedNestedTopology.reconstruct(image,words,sparse);
        return AdvancedLayoutRegions.reconstruct(image,words,nested);
    }

    static OcrLayout reconstruct(OcrLayout original,List<Word> words){
        if(words.size()<8||words.size()>MAX_TOKENS||words.stream().anyMatch(w->w.granularity()!=Granularity.WORD))return original;
        Set<Integer> blocked=new HashSet<>();
        for(var grid:original.tables()){
            for(var cell:grid.cells())blocked.addAll(cell.tokenIndices());
            for(int i=0;i<words.size();i++){
                Box b=words.get(i).box();if(grid.box().contains(b.x()+b.width()/2,b.y()+b.height()/2))blocked.add(i);
            }
        }
        var remaining=IntStream.range(0,words.size()).filter(i->!blocked.contains(i)).boxed().toList();
        double h=medianHeight(remaining,words);
        if(remaining.size()<8||h<=0)return original;
        var rows=GeometricLayoutEngine.lines(remaining,words);
        if(rows.size()>MAX_ROWS)return original;
        var runs=rows.stream().map(ids->runs(ids,words,h)).toList();
        var added=new ArrayList<Grid>();
        var used=new HashSet<Integer>();
        for(int i=0;i+2<runs.size()&&added.size()<MAX_ADDITIONAL_TABLES;i++){
            var proposal=candidate(i,runs,words,h);
            if(proposal.isEmpty())continue;
            Candidate c=proposal.get();Grid grid=c.grid();
            // Reject regions that would engulf any existing table or a
            // different region's tokens, including an overlapping proposal.
            if(original.tables().stream().anyMatch(t->intersection(t.box(),grid.box())>0)||
                    added.stream().anyMatch(t->intersection(t.box(),grid.box())>0))continue;
            var ids=grid.cells().stream().flatMap(cell->cell.tokenIndices().stream()).toList();
            var owned=new HashSet<>(ids);
            if(owned.size()!=ids.size()||owned.stream().anyMatch(used::contains))continue;
            boolean foreign=false;
            for(int k=0;k<words.size();k++){
                Box b=words.get(k).box();
                if(!owned.contains(k)&&grid.box().contains(b.x()+b.width()/2,b.y()+b.height()/2)){foreign=true;break;}
            }
            if(foreign)continue;
            added.add(grid);used.addAll(owned);i=c.lastRow();
        }
        if(added.isEmpty())return original;
        var tables=new ArrayList<>(original.tables());tables.addAll(added);
        // Retain every existing table block/role. Only rebuild text blocks
        // whose observations have a new structural owner. All observations
        // not assigned to a cell remain in text, exactly once.
        var blocks=new ArrayList<Block>();var already=new HashSet<Integer>();
        for(var block:original.blocks()){
            if(block.kind()!=Kind.TEXT){blocks.add(block);already.addAll(block.tokenIndices());continue;}
            var ids=block.tokenIndices().stream().filter(i->!used.contains(i)&&i>=0&&i<words.size()&&!already.contains(i)).distinct().toList();
            if(ids.equals(block.tokenIndices())){blocks.add(block);already.addAll(ids);continue;}
            for(var region:OcrReadingOrder.regions(ids,words,h)){
                blocks.add(new Block(Kind.TEXT,bounds(region,words),multiline(region,words),region,0,block.role()));
                already.addAll(region);
            }
        }
        for(var grid:added){
            var ids=grid.cells().stream().flatMap(c->c.tokenIndices().stream()).toList();
            String text=grid.asTable().asList().stream().map(r->String.join("\t",r)).collect(Collectors.joining("\n"));
            blocks.add(new Block(grid.kind(),grid.box(),text,ids,0));already.addAll(ids);
        }
        var residual=IntStream.range(0,words.size()).filter(i->!already.contains(i)).boxed().toList();
        for(var region:OcrReadingOrder.regions(residual,words,h))
            blocks.add(new Block(Kind.TEXT,bounds(region,words),multiline(region,words),region,0));
        var proxies=blocks.stream().map(b->new Word(b.text(),-1,b.box(),0,0,0,0)).toList();
        var ordering=OcrReadingOrder.regions(IntStream.range(0,blocks.size()).boxed().toList(),proxies,h);
        var ordered=new ArrayList<Block>();
        for(var region:ordering)for(int i:region){Block b=blocks.get(i);ordered.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size(),b.role()));}
        var warnings=new ArrayList<>(original.warnings());
        warnings.add("Irregular borderless layout hypotheses added: "+added.size()+"; verify topology and all values");
        return new OcrLayout(ordered,tables,warnings,original.nestedTables());
    }

    private static Optional<Candidate> candidate(int start,List<List<Run>> rows,List<Word> words,double h){
        var header=rows.get(start);int columns=header.size();
        if(columns<3||columns>MAX_COLUMNS||header.stream().anyMatch(r->!headerText(text(r.ids(),words))))return Optional.empty();
        // The first complete data row provides a second independently
        // observed alignment anchor; require a textual header and a
        // compatible full row nearby, not a pre-known schema.
        int anchor=-1;
        for(int r=start+1;r<Math.min(start+4,rows.size());r++){
            var row=rows.get(r);
            if(!neighbor(rows.get(r-1),row,h))break;
            if(row.size()==columns&&IntStream.range(0,columns).allMatch(i->aligned(header.get(i).box(),row.get(i).box(),h))
                    &&row.stream().anyMatch(x->numeric(text(x.ids(),words)))){
                anchor=r;break;
            }
        }
        if(anchor<0)return Optional.empty();
        var reference=rows.get(anchor);
        List<List<Run>> mapped=new ArrayList<>();mapped.add(new ArrayList<>(header));
        int last=start;int complete=0,sparse=0;int[] numericSupport=new int[columns],textSupport=new int[columns];
        for(int r=start+1;r<Math.min(rows.size(),start+MAX_CANDIDATE_ROWS);r++){
            var row=rows.get(r);if(row.size()<2||row.size()>columns||!neighbor(rows.get(r-1),row,h))break;
            var cells=new ArrayList<Run>(Collections.nCopies(columns,null));boolean ambiguous=false;
            for(Run run:row){
                int found=-1;
                for(int c=0;c<columns;c++){
                    if(!aligned(reference.get(c).box(),run.box(),h)&&!aligned(header.get(c).box(),run.box(),h))continue;
                    if(found>=0){ambiguous=true;break;}found=c;
                }
                if(ambiguous||found<0||cells.get(found)!=null){ambiguous=true;break;}
                cells.set(found,run);
            }
            if(ambiguous||row.stream().noneMatch(run->numeric(text(run.ids(),words))))break;
            // Repeated numbers alone are not a data table. Each accepted
            // row has an observed alphabetic cell distinct from a number.
            if(row.stream().noneMatch(run->alphabetic(text(run.ids(),words))))break;
            for(int c=0;c<columns;c++){
                Run run=cells.get(c);if(run==null)continue;
                String t=text(run.ids(),words);
                if(numeric(t))numericSupport[c]++;
                if(alphabetic(t))textSupport[c]++;
            }
            mapped.add(cells);last=r;
            if(row.size()==columns)complete++;else sparse++;
        }
        if(mapped.size()<3||complete<1||sparse<1)return Optional.empty();
        boolean distinctTypes=false;
        for(int n=0;n<columns;n++)for(int t=0;t<columns;t++)
            if(n!=t&&numericSupport[n]>=2&&textSupport[t]>=2)distinctTypes=true;
        if(!distinctTypes)return Optional.empty();
        var all=mapped.stream().flatMap(List::stream).filter(Objects::nonNull).flatMap(run->run.ids().stream()).toList();
        Box outer=bounds(all,words);
        double[] xs=new double[columns+1];xs[0]=outer.x();xs[columns]=outer.x()+outer.width();
        for(int c=1;c<columns;c++){
            double right=Double.NEGATIVE_INFINITY,left=Double.POSITIVE_INFINITY;
            for(var row:mapped){
                Run a=row.get(c-1),b=row.get(c);
                if(a!=null)right=Math.max(right,a.box().x()+a.box().width());
                if(b!=null)left=Math.min(left,b.box().x());
            }
            if(right>=left||left-right<h*.25)return Optional.empty();
            xs[c]=(right+left)/2;
        }
        if(!strictlyIncreasing(xs))return Optional.empty();
        double[] ys=new double[mapped.size()+1];ys[0]=outer.y();ys[ys.length-1]=outer.y()+outer.height();
        for(int r=1;r<mapped.size();r++){
            double bottom=mapped.get(r-1).stream().filter(Objects::nonNull).mapToDouble(run->run.box().y()+run.box().height()).max().orElseThrow();
            double top=mapped.get(r).stream().filter(Objects::nonNull).mapToDouble(run->run.box().y()).min().orElseThrow();
            if(bottom>=top)return Optional.empty();ys[r]=(bottom+top)/2;
        }
        if(!strictlyIncreasing(ys))return Optional.empty();
        var cells=new ArrayList<Cell>();
        for(int r=0;r<mapped.size();r++)for(int c=0;c<columns;c++){
            Run run=mapped.get(r).get(c);
            // A missing position is topology only. No text or evidence ref
            // is created for it. Observed cells must fit their inferred
            // gutter boundaries without clipping or splitting tokens.
            Box zone=new Box(xs[c],ys[r],xs[c+1]-xs[c],ys[r+1]-ys[r]);
            if(run==null){cells.add(new Cell(r,c,1,1,zone,"",List.of()));continue;}
            if(intersection(zone,run.box())<.999*run.box().width()*run.box().height())return Optional.empty();
            cells.add(new Cell(r,c,1,1,run.box(),text(run.ids(),words),run.ids()));
        }
        return Optional.of(new Candidate(new Grid(Kind.BORDERLESS_TABLE,outer,mapped.size(),columns,cells,
                List.of("Irregular borderless table hypothesis: shared gutters, repeated column alignment and observed mixed content; blank positions are unresolved topology")),last));
    }
    private static boolean strictlyIncreasing(double[] a){for(int i=1;i<a.length;i++)if(!(a[i]>a[i-1]))return false;return true;}
    private static boolean headerText(String text){return alphabetic(text)&&text.codePoints().noneMatch(Character::isDigit)&&!text.strip().endsWith(":");}
    private static boolean alphabetic(String text){return !numeric(text)&&text.codePoints().anyMatch(Character::isLetter);}
    private static boolean numeric(String text){return NUMBER.matcher(text.strip()).matches();}
    private static boolean aligned(Box a,Box b,double h){
        return Math.min(Math.abs(a.x()-b.x()),Math.abs(a.x()+a.width()-b.x()-b.width()))<=h*1.05 ||
                overlap(a.x(),a.x()+a.width(),b.x(),b.x()+b.width())>=.6*Math.min(a.width(),b.width());
    }
    private static boolean neighbor(List<Run> a,List<Run> b,double h){
        if(a.isEmpty()||b.isEmpty())return false;
        double bottom=a.stream().mapToDouble(run->run.box().y()+run.box().height()).max().orElseThrow();
        double top=b.stream().mapToDouble(run->run.box().y()).min().orElseThrow();
        return top>=bottom&&top-bottom<=h*3;
    }
    private static List<Run> runs(List<Integer> ids,List<Word> words,double h){
        var result=new ArrayList<Run>();var current=new ArrayList<Integer>();double right=Double.NEGATIVE_INFINITY;
        for(int i:ids){
            Box b=words.get(i).box();
            if(!current.isEmpty()&&b.x()-right>h*1.6){result.add(new Run(List.copyOf(current),bounds(current,words)));current.clear();right=Double.NEGATIVE_INFINITY;}
            current.add(i);right=Math.max(right,b.x()+b.width());
        }
        if(!current.isEmpty())result.add(new Run(List.copyOf(current),bounds(current,words)));
        return result;
    }
    private static Box bounds(List<Integer> ids,List<Word> words){
        double x=Double.POSITIVE_INFINITY,y=x,r=Double.NEGATIVE_INFINITY,b=r;
        for(int i:ids){Box q=words.get(i).box();x=Math.min(x,q.x());y=Math.min(y,q.y());r=Math.max(r,q.x()+q.width());b=Math.max(b,q.y()+q.height());}
        return new Box(x,y,r-x,b-y);
    }
    private static double overlap(double a,double b,double c,double d){return Math.max(0,Math.min(b,d)-Math.max(a,c));}
    private static double intersection(Box a,Box b){return overlap(a.x(),a.x()+a.width(),b.x(),b.x()+b.width())*overlap(a.y(),a.y()+a.height(),b.y(),b.y()+b.height());}
    private static double medianHeight(List<Integer> ids,List<Word> words){
        var a=ids.stream().mapToDouble(i->words.get(i).box().height()).filter(v->v>0).sorted().toArray();return a.length==0?0:a[a.length/2];
    }
    private static String text(List<Integer> ids,List<Word> words){return OcrTextOrder.logical(ids,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" "));}
    private static String multiline(List<Integer> ids,List<Word> words){return GeometricLayoutEngine.lines(ids,words).stream().map(l->text(l,words)).collect(Collectors.joining("\n"));}
}
