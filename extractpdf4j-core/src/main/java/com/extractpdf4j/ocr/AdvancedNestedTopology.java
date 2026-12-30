package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/** Bounded nested table proposals in physically isolated parent cells.
 * Supports both ruled and mixed-content sparse child grids, up to three
 * levels. A primary token may appear in its child topology but is never
 * emitted as an additional primary table or an independently extracted value. */
final class AdvancedNestedTopology {
    private AdvancedNestedTopology(){}
    private record Parent(Grid grid,int depth){}
    static OcrLayout reconstruct(BufferedImage image,List<Word> words,OcrLayout base){
        if(words.size()>4000||words.stream().anyMatch(w->w.granularity()!=Granularity.WORD))return base;
        var result=new ArrayList<>(base.nestedTables());var queue=new ArrayDeque<Parent>();
        base.tables().forEach(g->queue.add(new Parent(g,0)));
        Set<Box> visited=new HashSet<>();int attempts=0;long pixels=0;
        while(!queue.isEmpty()&&attempts<12&&result.size()<12){
            Parent parent=queue.removeFirst();
            if(parent.depth()>=3||!visited.add(parent.grid().box()))continue;
            for(var child:result)if(child.parentTable().equals(parent.grid().box()))queue.add(new Parent(child.grid(),parent.depth()+1));
            for(Cell c:parent.grid().cells()){
                if(attempts>=12||result.size()>=12)break;
                if(c.tokenIndices().size()<6||c.box().width()<50||c.box().height()<40||
                        result.stream().anyMatch(n->n.parentTable().equals(parent.grid().box())&&n.parentCell().equals(c.box())))continue;
                Box b=c.box();
                int x=Math.max(0,(int)Math.ceil(b.x())+3),y=Math.max(0,(int)Math.ceil(b.y())+3);
                int r=Math.min(image.getWidth(),(int)Math.floor(b.x()+b.width())-3),bottom=Math.min(image.getHeight(),(int)Math.floor(b.y()+b.height())-3);
                if(r-x<40||bottom-y<30||(long)(r-x)*(bottom-y)>1_000_000L||pixels+(long)(r-x)*(bottom-y)>3_000_000L)continue;
                Box clip=new Box(x,y,r-x,bottom-y);
                var ids=c.tokenIndices().stream().filter(i->i>=0&&i<words.size()&&AdvancedRuledTopology.inside(words.get(i).box(),clip,0)).distinct().toList();
                if(ids.size()<6)continue;
                // Reject foreign tokens in the crop; parent ownership must
                // already be unique before any child inference.
                var own=new HashSet<>(ids);boolean foreign=false;
                for(int i=0;i<words.size();i++)if(!own.contains(i)&&clip.contains(AdvancedRuledTopology.cx(words.get(i).box()),AdvancedRuledTopology.cy(words.get(i).box()))){foreign=true;break;}
                if(foreign)continue;
                attempts++;pixels+=(long)(r-x)*(bottom-y);
                var local=ids.stream().map(i->{Word a=words.get(i);Box q=a.box();return new Word(a.text(),a.confidence(),new Box(q.x()-x,q.y()-y,q.width(),q.height()),a.block(),a.paragraph(),a.line(),a.index(),a.confidenceScope(),a.granularity());}).toList();
                var crop=image.getSubimage(x,y,r-x,bottom-y);
                var layout=new GeometricLayoutEngine().analyze(crop,local);
                layout=SpatialLayoutReconstruction.reconstruct(layout,local);
                for(Grid g:layout.tables()){
                    if(result.size()>=12||g.rows()<2||g.columns()<2)break;
                    if(g.kind()==Kind.BORDERLESS_TABLE&&g.cells().stream().filter(z->z.row()==0&&!z.text().isBlank()).count()<3)continue;
                    Box global=shift(g.box(),x,y);
                    if(!AdvancedRuledTopology.inside(global,b,0)||global.width()>.97*b.width()&&global.height()>.97*b.height())continue;
                    var cells=g.cells().stream().map(z->new Cell(z.row(),z.column(),z.rowSpan(),z.columnSpan(),shift(z.box(),x,y),z.text(),z.tokenIndices().stream().map(ids::get).toList())).toList();
                    var childIds=cells.stream().flatMap(z->z.tokenIndices().stream()).toList();
                    if(childIds.size()<6||childIds.size()!=new HashSet<>(childIds).size()||!own.containsAll(childIds))continue;
                    if(result.stream().anyMatch(n->n.parentTable().equals(parent.grid().box())&&AdvancedRuledTopology.intersection(n.grid().box(),global)>0))continue;
                    var warnings=new ArrayList<>(g.warnings());warnings.add("Nested table hypothesis; parent ownership retained, not an additional primary record");
                    var child=new Grid(g.kind(),global,g.rows(),g.columns(),cells,warnings,g.issues());
                    result.add(new NestedGrid(parent.grid().box(),c.box(),child));
                    queue.add(new Parent(child,parent.depth()+1));
                }
            }
        }
        if(result.equals(base.nestedTables()))return base;
        var warnings=new ArrayList<>(base.warnings());warnings.add("Bounded nested topology proposals retain original parent tokens");
        return new OcrLayout(base.blocks(),base.tables(),warnings,result);
    }
    private static Box shift(Box b,int x,int y){return new Box(b.x()+x,b.y()+y,b.width(),b.height());}
}
