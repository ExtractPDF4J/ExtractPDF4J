package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.stream.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/** Region-local orientation and banded column reconstruction. Never transforms
 * source boxes or re-recognizes text. A rotated region is not a global reading
 * order constraint; uncertain mixed-region ordering is explicitly marked. */
final class AdvancedLayoutRegions {
    static final String LOCAL_ROTATION="LOCAL_ORIENTATION_CW_";
    private AdvancedLayoutRegions(){}
    private record Gutter(double left,double right){}
    static OcrLayout rebuild(OcrLayout base,List<Grid> tables,List<NestedGrid> nested,List<Word> words,String message){
        var blocks=new ArrayList<Block>();var used=new HashSet<Integer>();
        for(Grid grid:tables){
            var ids=grid.cells().stream().flatMap(c->c.tokenIndices().stream()).distinct().toList();
            if(ids.stream().anyMatch(used::contains))return base;
            used.addAll(ids);
            // Keep a pre-existing role for an unchanged top-level table.
            var old=base.blocks().stream().filter(b->b.kind()==grid.kind()&&b.box().equals(grid.box())&&b.tokenIndices().equals(ids)).findFirst();
            blocks.add(old.orElseGet(()->new Block(grid.kind(),grid.box(),grid.asTable().asList().stream().map(r->String.join("\t",r)).collect(Collectors.joining("\n")),ids,0)));
        }
        double h=height(words);
        for(Block b:base.blocks())if(b.kind()==Kind.TEXT){
            var ids=b.tokenIndices().stream().filter(i->i>=0&&i<words.size()&&!used.contains(i)).distinct().toList();
            if(ids.isEmpty())continue;
            if(ids.equals(b.tokenIndices())){blocks.add(b);used.addAll(ids);continue;}
            for(var region:OcrReadingOrder.regions(ids,words,h)){blocks.add(block(region,words,Kind.TEXT,b.role()));used.addAll(region);}
        }
        var residual=IntStream.range(0,words.size()).filter(i->!used.contains(i)).boxed().toList();
        for(var region:OcrReadingOrder.regions(residual,words,h))blocks.add(block(region,words,Kind.TEXT,Kind.TEXT.name()));
        var warnings=new ArrayList<>(base.warnings());warnings.add(message);
        return new OcrLayout(order(blocks,h),tables,warnings,nested);
    }
    static OcrLayout reconstruct(BufferedImage image,List<Word> words,OcrLayout base){
        if(words.size()<6||words.size()>4000||words.stream().anyMatch(w->w.granularity()!=Granularity.WORD))return base;
        // The geometric baseline may interpret synchronized article lines
        // as a table. Only resolve the competition when every proposed
        // table is an unverified all-prose hypothesis and an independent
        // banded reading-order model accounts for all its observations.
        if(!base.tables().isEmpty()&&base.nestedTables().isEmpty()&&base.tables().stream().allMatch(AdvancedLayoutRegions::proseGrid)){
            var proposed=columns(IntStream.range(0,words.size()).boxed().toList(),words,height(words));
            var columnIds=new HashSet<Integer>();
            proposed.stream().filter(b->b.role().equals("SPATIAL_COLUMN")).forEach(b->columnIds.addAll(b.tokenIndices()));
            long spanning=proposed.stream().filter(b->b.role().equals("SPATIAL_SPANNING_BAND")).count();
            if(spanning>=2&&base.tables().stream().flatMap(g->g.cells().stream()).flatMap(c->c.tokenIndices().stream()).allMatch(columnIds::contains)){
                var notes=new ArrayList<>(base.warnings());
                notes.add("Unverified all-prose grid rejected in favor of independent spanning-band column hypothesis");
                var ordered=new ArrayList<Block>();for(var b:proposed)ordered.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size(),b.role()));
                return new OcrLayout(ordered,List.of(),notes);
            }
        }
        Set<Integer> tableIds=new HashSet<>();
        base.tables().forEach(g->g.cells().forEach(c->tableIds.addAll(c.tokenIndices())));
        var warnings=new ArrayList<>(base.warnings());
        var rotated=new ArrayList<Block>();var owned=new HashSet<Integer>();
        var groups=new LinkedHashMap<Integer,List<Integer>>();
        for(int i=0;i<words.size();i++)if(!tableIds.contains(i)&&words.get(i).block()>0)groups.computeIfAbsent(words.get(i).block(),k->new ArrayList<>()).add(i);
        for(var ids:orientationGroups(groups,words)){
            if(ids.stream().anyMatch(owned::contains)||ids.size()<6||ids.size()==words.size()||rotated.size()>=12)continue;
            var vote=OcrSpatialOrientation.propose(ids.stream().map(words::get).toList());
            if(vote.isEmpty()||vote.get().clockwiseQuarterTurns()==0)continue;
            int turns=vote.get().clockwiseQuarterTurns();Box region=bounds(ids,words);
            var set=new HashSet<>(ids);
            if(base.tables().stream().anyMatch(g->AdvancedRuledTopology.intersection(g.box(),region)>0)||
                    rotated.stream().anyMatch(b->AdvancedRuledTopology.intersection(b.box(),region)>0)||
                    IntStream.range(0,words.size()).anyMatch(i->!set.contains(i)&&region.contains(AdvancedRuledTopology.cx(words.get(i).box()),AdvancedRuledTopology.cy(words.get(i).box()))))continue;
            if(ids.stream().anyMatch(i->!AdvancedRuledTopology.inside(words.get(i).box(),new Box(0,0,image.getWidth(),image.getHeight()),0)))continue;
            // Rotate only temporary grouping geometry, not OCR source or
            // the page-wide analysis frame. Original indices remain stable.
            var local=new ArrayList<Word>(words);
            for(int i:ids){Word a=words.get(i);local.set(i,new Word(a.text(),a.confidence(),OcrSpatialOrientation.rotate(a.box(),image.getWidth(),image.getHeight(),turns),
                    a.block(),a.paragraph(),a.line(),a.index(),a.confidenceScope(),a.granularity()));}
            var rows=GeometricLayoutEngine.lines(ids,local);
            var order=rows.stream().flatMap(l->OcrTextOrder.logical(l,local).stream()).toList();
            String text=rows.stream().map(l->text(l,local)).collect(Collectors.joining("\n"));
            rotated.add(new Block(Kind.TEXT,region,text,order,0,LOCAL_ROTATION+(turns*90)));
            owned.addAll(ids);
        }
        if(!rotated.isEmpty())warnings.add("Mixed-orientation region hypotheses: "+rotated.size()+"; cross-region reading order unresolved");
        var residual=IntStream.range(0,words.size()).filter(i->!tableIds.contains(i)&&!owned.contains(i)).boxed().toList();
        double height=height(words);
        List<Block> columns=base.tables().isEmpty()?columns(residual,words,height):List.of();
        if(rotated.isEmpty()&&columns.isEmpty())return base;
        var blocks=new ArrayList<Block>();var seen=new HashSet<Integer>(tableIds);seen.addAll(owned);
        for(Block b:base.blocks())if(b.kind()!=Kind.TEXT)blocks.add(b);
        if(!columns.isEmpty()){
            blocks.addAll(columns);columns.forEach(b->seen.addAll(b.tokenIndices()));
            warnings.add("Banded multi-column reading order; spanning bands kept separate");
        }
        for(Block b:base.blocks())if(b.kind()==Kind.TEXT){
            var ids=b.tokenIndices().stream().filter(i->i>=0&&i<words.size()&&!seen.contains(i)).distinct().toList();
            if(ids.isEmpty())continue;
            if(ids.equals(b.tokenIndices()))blocks.add(b);else for(var region:OcrReadingOrder.regions(ids,words,height))blocks.add(block(region,words,Kind.TEXT,b.role()));
            seen.addAll(ids);
        }
        for(var region:OcrReadingOrder.regions(IntStream.range(0,words.size()).filter(i->!seen.contains(i)).boxed().toList(),words,height))
            blocks.add(block(region,words,Kind.TEXT,Kind.TEXT.name()));
        blocks.addAll(rotated);
        // The column algorithm's explicit sequence handles spanning bands
        // even if a heading overlaps a column's x extent. Do not re-cut it.
        if(!columns.isEmpty()&&blocks.size()==columns.size()+rotated.size()){
            var ordered=new ArrayList<Block>();
            for(var b:blocks)ordered.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),ordered.size(),b.role()));
            return new OcrLayout(ordered,base.tables(),warnings,base.nestedTables());
        }
        return new OcrLayout(order(blocks,height),base.tables(),warnings,base.nestedTables());
    }
    // Some engines segment every rotated line into its own block. Only
    // join neighboring tall-text blocks with substantial longitudinal
    // overlap, then require the existing independent multi-line vote.
    private static List<List<Integer>> orientationGroups(Map<Integer,List<Integer>> blocks,List<Word> words){
        var result=new ArrayList<List<Integer>>(blocks.values());
        var candidates=new ArrayList<List<Integer>>();
        for(var ids:blocks.values()){
            if(ids.size()<2||ids.stream().filter(i->{Box b=words.get(i).box();return b.height()>=1.3*b.width();}).count()*5<ids.size()*4)continue;
            Box box=bounds(ids,words);if(box.height()<box.width()*1.5)continue;
            candidates.add(ids);
        }
        if(candidates.size()>128)return result;
        var visited=new HashSet<List<Integer>>();
        for(var seed:candidates){
            if(!visited.add(seed))continue;
            var queue=new ArrayDeque<List<Integer>>();queue.add(seed);
            var joined=new ArrayList<Integer>();
            while(!queue.isEmpty()){
                var a=queue.removeFirst();joined.addAll(a);Box x=bounds(a,words);
                for(var b:candidates)if(!visited.contains(b)){
                    Box y=bounds(b,words);
                    double overlap=Math.min(x.y()+x.height(),y.y()+y.height())-Math.max(x.y(),y.y());
                    double gap=Math.max(0,Math.max(x.x(),y.x())-Math.min(x.x()+x.width(),y.x()+y.width()));
                    if(overlap>=.55*Math.min(x.height(),y.height())&&gap<=2.5*Math.min(x.width(),y.width())){
                        visited.add(b);queue.add(b);
                    }
                }
            }
            if(joined.size()>seed.size()&&joined.size()>=6)result.add(0,joined);
        }
        return result;
    }
    private static boolean proseGrid(Grid g){
        return g.kind()==Kind.BORDERLESS_TABLE&&g.rows()>=3&&g.columns()>=2&&!g.warnings().isEmpty()&&g.issues().isEmpty()&&
                g.cells().stream().allMatch(c->c.rowSpan()==1&&c.columnSpan()==1&&c.tokenIndices().size()>=3&&
                        c.text().codePoints().noneMatch(Character::isDigit)&&c.text().codePoints().anyMatch(Character::isLetter)&&
                        !c.text().contains(":")&&OcrSemanticRecords.headerRole(c.text(),OcrDocument.Type.UNKNOWN).isEmpty());
    }
    /** Detect sustained bilateral prose with a shared empty gutter. A spanning
     * heading divides column bands; explicit forms and table-ish numeric rows
     * do not authorize column ordering. Recursively handle up to four columns. */
    private static List<Block> columns(List<Integer> ids,List<Word> words,double h){
        if(ids.size()<18)return List.of();
        var rows=GeometricLayoutEngine.lines(ids,words);
        if(rows.size()<4||rows.size()>200)return List.of();
        var gutter=findGutter(rows,words,h);
        if(gutter==null)return List.of();
        double x=(gutter.left()+gutter.right())/2;
        boolean rtl=OcrTextOrder.rtl(text(ids,words));
        var out=new ArrayList<Block>();var band=new ArrayList<List<Integer>>();boolean[] accepted={false};
        for(var row:rows){
            boolean crosses=row.stream().anyMatch(i->words.get(i).box().x()<x&&words.get(i).box().x()+words.get(i).box().width()>x)
                    ||!splitValid(row,words,x,h)&&side(row,words,x,true).size()>0&&side(row,words,x,false).size()>0;
            if(crosses){
                flush(band,words,h,x,rtl,out,accepted);band.clear();
                out.add(block(row,words,Kind.TEXT,"SPATIAL_SPANNING_BAND"));
            }else band.add(row);
        }
        flush(band,words,h,x,rtl,out,accepted);
        return accepted[0]?out:List.of();
    }
    private static void flush(List<List<Integer>> band,List<Word> words,double h,double x,boolean rtl,List<Block> out,boolean[] accepted){
        if(band.isEmpty())return;
        long supported=band.stream().filter(r->splitValid(r,words,x,h)).count();
        var all=band.stream().flatMap(List::stream).toList();
        if(supported<3){for(var r:band)out.add(block(r,words,Kind.TEXT,Kind.TEXT.name()));return;}
        var left=side(all,words,x,true);var right=side(all,words,x,false);
        if(left.size()+right.size()!=all.size()){for(var r:band)out.add(block(r,words,Kind.TEXT,Kind.TEXT.name()));return;}
        accepted[0]=true;
        for(var col:rtl?List.of(right,left):List.of(left,right)){
            var sub=splitColumn(col,words,h,rtl,0);
            for(var c:sub)out.add(block(c,words,Kind.TEXT,"SPATIAL_COLUMN"));
        }
    }
    private static List<List<Integer>> splitColumn(List<Integer> ids,List<Word> words,double h,boolean rtl,int depth){
        if(depth>=2||ids.size()<18)return List.of(ids);
        var rows=GeometricLayoutEngine.lines(ids,words);var g=findGutter(rows,words,h);
        if(g==null)return List.of(ids);
        double x=(g.left()+g.right())/2;
        var a=side(ids,words,x,true);var b=side(ids,words,x,false);
        if(a.size()+b.size()!=ids.size()||rows.stream().anyMatch(r->!splitValid(r,words,x,h)))return List.of(ids);
        var output=new ArrayList<List<Integer>>();
        for(var group:rtl?List.of(b,a):List.of(a,b))output.addAll(splitColumn(group,words,h,rtl,depth+1));
        return output;
    }
    private static Gutter findGutter(List<List<Integer>> rows,List<Word> words,double h){
        record Candidate(double x,double gap,int count){}
        var candidates=new ArrayList<Double>();
        for(var row:rows)for(int i=1;i<row.size();i++){
            Box a=words.get(row.get(i-1)).box(),b=words.get(row.get(i)).box();
            double end=a.x()+a.width();if(b.x()-end>=h*2.5)candidates.add((b.x()+end)/2);
        }
        if(candidates.size()>800)return null;
        Candidate best=null;
        for(double x:candidates){
            int count=0;double width=Double.POSITIVE_INFINITY;
            for(var row:rows)if(splitValid(row,words,x,h)){
                count++;var a=bounds(side(row,words,x,true),words);var b=bounds(side(row,words,x,false),words);
                width=Math.min(width,b.x()-a.x()-a.width());
            }
            if(count>=3&&(best==null||count>best.count()||count==best.count()&&width>best.gap()))best=new Candidate(x,width,count);
        }
        return best==null?null:new Gutter(best.x()-best.gap()/2,best.x()+best.gap()/2);
    }
    private static boolean splitValid(List<Integer> row,List<Word> words,double x,double h){
        var a=side(row,words,x,true);var b=side(row,words,x,false);
        if(a.size()+b.size()!=row.size()||a.size()<3||b.size()<3||!prose(a,words,h)||!prose(b,words,h))return false;
        return bounds(b,words).x()-bounds(a,words).x()-bounds(a,words).width()>=h*2.5;
    }
    private static boolean prose(List<Integer> ids,List<Word> words,double h){
        return bounds(ids,words).width()>=h*4&&ids.stream().filter(i->words.get(i).text().codePoints().anyMatch(Character::isLetter)).count()>=3&&
                ids.stream().noneMatch(i->words.get(i).text().endsWith(":"));
    }
    private static List<Integer> side(List<Integer> ids,List<Word> words,double x,boolean left){
        return ids.stream().filter(i->left?words.get(i).box().x()+words.get(i).box().width()<=x:words.get(i).box().x()>=x).toList();
    }
    private static List<Block> order(List<Block> blocks,double h){
        var proxies=blocks.stream().map(b->new Word(b.text(),-1,b.box(),0,0,0,0)).toList();
        var out=new ArrayList<Block>();for(var group:OcrReadingOrder.regions(IntStream.range(0,blocks.size()).boxed().toList(),proxies,h))
            for(int i:group){var b=blocks.get(i);out.add(new Block(b.kind(),b.box(),b.text(),b.tokenIndices(),out.size(),b.role()));}
        return out;
    }
    private static Block block(List<Integer> ids,List<Word> words,Kind kind,String role){
        var rows=GeometricLayoutEngine.lines(ids,words);
        var sorted=rows.stream().flatMap(l->OcrTextOrder.logical(l,words).stream()).toList();
        return new Block(kind,bounds(ids,words),rows.stream().map(r->text(r,words)).collect(Collectors.joining("\n")),sorted,0,role);
    }
    private static String text(List<Integer> ids,List<Word> words){return OcrTextOrder.logical(ids,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" "));}
    private static double height(List<Word> words){var heights=words.stream().mapToDouble(w->w.box().height()).filter(h->h>0).sorted().toArray();return heights.length==0?1:Math.max(1,heights[heights.length/2]);}
    static Box bounds(List<Integer> ids,List<Word> words){
        double x=Double.POSITIVE_INFINITY,y=x,r=Double.NEGATIVE_INFINITY,b=r;
        for(int i:ids){Box q=words.get(i).box();x=Math.min(x,q.x());y=Math.min(y,q.y());r=Math.max(r,q.x()+q.width());b=Math.max(b,q.y()+q.height());}
        return new Box(x,y,r-x,b-y);
    }
}
