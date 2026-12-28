package com.extractpdf4j.ocr;
import java.awt.image.BufferedImage;
import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;
import static com.extractpdf4j.ocr.OcrLayout.*;

/** One-level nested ruled-table proposals inside existing cells.
 * Primary tables, reading order, text and token identities remain unchanged.
 */
public final class OcrHierarchicalLayoutEngine implements OcrLayoutEngine {
    private final OcrLayoutEngine base;
    public OcrHierarchicalLayoutEngine(OcrLayoutEngine base){this.base=Objects.requireNonNull(base);}
    public OcrLayout analyze(BufferedImage image,List<Word> words){return augment(image,words,base.analyze(image,words));}
    @Override public OcrLayout analyze(BufferedImage image,Result result){return augment(image,result.words(),base.analyze(image,result));}
    private OcrLayout augment(BufferedImage image,List<Word> words,OcrLayout primary){
        if(words.size()>6000||words.stream().anyMatch(w->w.granularity()==Granularity.LINE))return primary;
        List<NestedGrid> children=new ArrayList<>();int attempted=0;
        for(Grid table:primary.tables())for(Cell cell:table.cells()){
            Box b=cell.box();
            if(cell.tokenIndices().size()<4||b.width()<70||b.height()<55||attempted>=12||children.size()>=12)continue;
            int x=Math.max(0,(int)Math.ceil(b.x())+4),y=Math.max(0,(int)Math.ceil(b.y())+4);
            int w=Math.min(image.getWidth()-x,(int)Math.floor(b.x()+b.width())-x-4),h=Math.min(image.getHeight()-y,(int)Math.floor(b.y()+b.height())-y-4);
            if(w<50||h<40||(long)w*h>1_000_000)continue;
            List<Integer> ids=cell.tokenIndices().stream().filter(i->i>=0&&i<words.size()).filter(i->inside(words.get(i).box(),new Box(x,y,w,h))).toList();
            if(ids.size()<4)continue;
            attempted++;
            List<Word> local=ids.stream().map(i->{Word q=words.get(i);Box z=q.box();return new Word(q.text(),q.confidence(),new Box(z.x()-x,z.y()-y,z.width(),z.height()),q.block(),q.paragraph(),q.line(),q.index(),q.confidenceScope(),q.granularity());}).toList();
            var layout=new GeometricLayoutEngine().analyze(image.getSubimage(x,y,w,h),local);
            for(Grid child:layout.tables()){
                if(child.kind()!=Kind.RULED_TABLE||child.rows()<2||child.columns()<2||child.cells().stream().mapToInt(c->c.tokenIndices().size()).sum()<4||children.size()>=12)continue;
                Box childBox=shift(child.box(),x,y);
                if(!inside(childBox,b)||childBox.width()>.96*b.width()&&childBox.height()>.96*b.height())continue;
                List<Cell> cells=child.cells().stream().map(c->new Cell(c.row(),c.column(),c.rowSpan(),c.columnSpan(),shift(c.box(),x,y),c.text(),c.tokenIndices().stream().map(ids::get).toList())).toList();
                children.add(new NestedGrid(table.box(),b,new Grid(child.kind(),childBox,child.rows(),child.columns(),cells,List.of("Nested grid proposal; primary token evidence retained"))));
            }
        }
        if(children.isEmpty())return primary;
        var warnings=new ArrayList<>(primary.warnings());warnings.add("Nested table topology candidates require review");
        return new OcrLayout(primary.blocks(),primary.tables(),warnings,children);
    }
    private static Box shift(Box b,int x,int y){return new Box(b.x()+x,b.y()+y,b.width(),b.height());}
    private static boolean inside(Box b,Box parent){return b.x()>=parent.x()&&b.y()>=parent.y()&&b.x()+b.width()<=parent.x()+parent.width()&&b.y()+b.height()<=parent.y()+parent.height();}
}
