package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Bounded source-pixel re-observation of missing nested-cell literals and
 * ambiguous printed caret glyphs. The entire original observation is retained
 * as a separate recovery attempt. Only advanced printed OCR invokes this. */
public final class OcrPrintedCellConsensus {
    private OcrPrintedCellConsensus(){}
    private record Crop(BufferedImage image,int x,int y){}
    private record Span(int start,int end){}
    private static final int MAX_REGIONS=8;
    public static OcrDocument.Page recover(BufferedImage image,double dpi,OcrDocument.Page page,OcrEngine engine,
            String language,OcrDocumentAnalyzer analyzer,OcrPageRecovery.Checkpoint checkpoint)throws IOException{
        var original=page.evidence();
        if(!(engine instanceof TesseractOcrEngine)||!original.analysisBoxes().isEmpty()||
                (long)image.getWidth()*image.getHeight()>12_000_000L||
                original.fields().size()>4000)return page;
        var fields=new ArrayList<>(original.fields());var layout=original.layout();int attempts=0;
        var changed=new LinkedHashSet<Integer>();
        // Restrict symbol inspection to explicit mixed numeral/symbol runs and
        // one unambiguous glyph position. No dictionary of unit strings.
        for(int i=0;i<fields.size()&&attempts<MAX_REGIONS;i++){
            var f=fields.get(i);String text=f.rawText();
            if(f.status()==OcrEvidence.Status.REVIEW_REQUIRED||f.confidence()<65||
                    f.granularity()!=Granularity.WORD||!text.matches("[0-9]+[*^][+-]?[0-9]+(?:[/\\p{L}0-9.]+)?"))continue;
            final int index=i;
            if(layout.tables().stream().noneMatch(t->t.cells().stream().anyMatch(c->c.tokenIndices().contains(index))))continue;
            var crop=crop(image,dpi,f.sourceBox(),-1);if(crop==null)continue;attempts++;checkpoint.run();
            int symbol=Math.max(text.indexOf('*'),text.indexOf('^'));
            if(!caret(crop.image(),text.length(),symbol,100)||!caret(crop.image(),text.length(),symbol,180))continue;
            // Independently re-observe the surrounding OCR character run.
            // The glyph classification uses original source pixels, not an
            // expected unit, a financial calculation or a guessed exponent.
            Result retry;
            try{retry=engine.recognize(new Request(pad(crop.image(),1),page.number(),dpi,language,7,Content.PRINTED));}
            catch(IOException ex){if(Thread.currentThread().isInterrupted())throw ex;checkpoint.run();continue;}
            if(retry.words().size()!=1)continue;
            var w=retry.words().get(0);
            if(w.confidence()<65||!w.text().equals(text))continue;
            String literal=text.substring(0,symbol)+"^"+text.substring(symbol+1);
            var observations=List.of(new OcrEvidence.Observation("visual-caret-profile-100",literal,-1,7),
                    new OcrEvidence.Observation("visual-caret-profile-180",literal,-1,7));
            fields.set(i,new OcrEvidence.Field(literal,f.sourceBox(),-1,OcrEvidence.Status.CONFIRMED,observations,
                    "Observed caret from two source-pixel threshold profiles; surrounding OCR literal corroborated; no calibrated glyph score; primary raw OCR score retained separately",
                    f.confidenceScope(),f.granularity(),f.sourcePolygon()));changed.add(i);
        }
        // Nested physical grids provide exact crop boundaries even for cells
        // omitted by page OCR. Two differently segmented views must agree
        // on a single word and original source location.
        var nested=new ArrayList<OcrLayout.NestedGrid>();
        for(var n:layout.nestedTables()){
            var cells=new ArrayList<OcrLayout.Cell>();
            for(var c:n.grid().cells()){
                if(attempts>=MAX_REGIONS||!c.text().isBlank()||!c.tokenIndices().isEmpty()||n.grid().kind()!=OcrLayout.Kind.RULED_TABLE){cells.add(c);continue;}
                var crop=crop(image,dpi,c.box(),4);if(crop==null||!ink(crop.image())){cells.add(c);continue;}
                attempts++;checkpoint.run();
                try{
                    var one=engine.recognize(new Request(pad(crop.image(),1),page.number(),dpi,language,6,Content.PRINTED));
                    var two=engine.recognize(new Request(pad(crop.image(),2),page.number(),dpi*2,language,7,Content.PRINTED));
                    if(one.words().size()!=1||two.words().size()!=1){cells.add(c);continue;}
                    var a=one.words().get(0);var b=two.words().get(0);
                    if(!a.text().equals(b.text())||a.text().isBlank()||a.confidence()<90||b.confidence()<90||
                            a.granularity()!=Granularity.WORD||b.granularity()!=Granularity.WORD){cells.add(c);continue;}
                    Box source=map(crop,a.box(),1,dpi);Box second=map(crop,b.box(),2,dpi);
                    if(!contained(source,c.box())||!contained(second,c.box())||overlap(source,second)<.7||
                            fields.stream().anyMatch(f->overlap(source,f.sourceBox())>.2)){cells.add(c);continue;}
                    int index=fields.size();fields.add(new OcrEvidence.Field(a.text(),source,a.confidence(),OcrEvidence.Status.CONFIRMED,
                            List.of(new OcrEvidence.Observation(one.engine(),a.text(),a.confidence(),6),
                                    new OcrEvidence.Observation(two.engine(),b.text(),b.confidence(),7)),
                            "Two nested-cell source crops agree in value and geometry",ConfidenceScope.WORD,Granularity.WORD));
                    changed.add(index);cells.add(new OcrLayout.Cell(c.row(),c.column(),c.rowSpan(),c.columnSpan(),c.box(),a.text(),List.of(index),c.sourcePolygon()));
                }catch(IOException ex){if(Thread.currentThread().isInterrupted())throw ex;checkpoint.run();cells.add(c);}
            }
            nested.add(new OcrLayout.NestedGrid(n.parentTable(),n.parentCell(),grid(n.grid(),cells)));
        }
        if(changed.isEmpty())return page;
        // Keep token ownership: the nested representation references the same
        // new source token as its containing parent; it is never OCR'd twice.
        var tables=new ArrayList<OcrLayout.Grid>();
        for(var t:layout.tables()){
            var cells=new ArrayList<OcrLayout.Cell>();
            for(var c:t.cells()){
                var ids=new LinkedHashSet<>(c.tokenIndices());
                for(var n:nested)if(n.parentTable().equals(t.box())&&n.parentCell().equals(c.box()))
                    n.grid().cells().forEach(x->ids.addAll(x.tokenIndices()));
                cells.add(ids.stream().anyMatch(changed::contains)?rebuild(c,ids,fields):c);
            }
            tables.add(grid(t,cells));
        }
        var rebuiltNested=nested.stream().map(n->new OcrLayout.NestedGrid(n.parentTable(),n.parentCell(),
                grid(n.grid(),n.grid().cells().stream().map(c->c.tokenIndices().stream().anyMatch(changed::contains)?rebuild(c,new LinkedHashSet<>(c.tokenIndices()),fields):c).toList()))).toList();
        var blocks=new ArrayList<OcrLayout.Block>();
        for(var b:layout.blocks()){
            var ids=new LinkedHashSet<>(b.tokenIndices());
            if(b.kind()!=OcrLayout.Kind.TEXT)for(int i:changed)if(i>=original.fields().size()&&contained(fields.get(i).sourceBox(),b.box()))ids.add(i);
            if(ids.stream().noneMatch(changed::contains)){blocks.add(b);continue;}
            var ordered=order(ids,fields);blocks.add(new OcrLayout.Block(b.kind(),b.box(),literal(ordered,fields),ordered,b.readingOrder(),b.role()));
        }
        var revised=new OcrEvidence(original.page(),original.dpi(),original.engine(),fields,original.tableRegions(),original.warnings(),
                new OcrLayout(blocks,tables,layout.warnings(),rebuiltNested));
        var prior=new ArrayList<>(page.recoveryAttempts());
        prior.add(new OcrPageRecovery.Attempt("PRIMARY_BEFORE_PRINTED_CELL_CONSENSUS",false,original,page.fields(),page.classification()));
        var next=analyzer.analyze(revised);
        prior.add(new OcrPageRecovery.Attempt("PRINTED_CELL_SOURCE_CONSENSUS",true,next.evidence(),next.fields(),next.classification()));
        var notes=new ArrayList<>(page.preparation());notes.add("Printed cell source consensus: original recognition retained as recovery evidence; "+changed.size()+" source regions re-observed");
        return next.withRecovery(prior).withPreparation(notes);
    }
    private static OcrLayout.Grid grid(OcrLayout.Grid g,List<OcrLayout.Cell> cells){return new OcrLayout.Grid(g.kind(),g.box(),g.rows(),g.columns(),cells,g.warnings(),g.issues());}
    private static OcrLayout.Cell rebuild(OcrLayout.Cell c,Set<Integer> ids,List<OcrEvidence.Field> f){
        var ordered=ids.equals(new LinkedHashSet<>(c.tokenIndices()))?c.tokenIndices():order(ids,f);
        if(ordered.stream().map(i->f.get(i).rawText()).toList().equals(Arrays.asList(c.text().split(" "))))return c;
        return new OcrLayout.Cell(c.row(),c.column(),c.rowSpan(),c.columnSpan(),c.box(),literal(ordered,f),ordered,c.sourcePolygon());
    }
    private static String literal(List<Integer> ids,List<OcrEvidence.Field> f){return String.join(" ",ids.stream().map(i->f.get(i).rawText()).toList());}
    private static List<Integer> order(Set<Integer> ids,List<OcrEvidence.Field> f){
        var out=new ArrayList<>(ids);
        out.sort(Comparator.comparingDouble(i->f.get(i).sourceBox().y()+f.get(i).sourceBox().height()/2));
        var rows=new ArrayList<List<Integer>>();
        for(int i:out){var b=f.get(i).sourceBox();var row=rows.isEmpty()?null:rows.get(rows.size()-1);
            if(row==null||Math.abs(cy(b)-cy(f.get(row.get(0)).sourceBox()))>.6*Math.min(b.height(),f.get(row.get(0)).sourceBox().height())){row=new ArrayList<>();rows.add(row);}row.add(i);}
        return rows.stream().flatMap(r->r.stream().sorted(Comparator.comparingDouble(i->f.get(i).sourceBox().x()))).toList();
    }
    private static double cy(Box b){return b.y()+b.height()/2;}
    private static Crop crop(BufferedImage image,double dpi,Box b,int inset){
        double scale=dpi/72;int x=Math.max(0,(int)Math.ceil(b.x()*scale)+inset),y=Math.max(0,(int)Math.ceil(b.y()*scale)+inset);
        int r=Math.min(image.getWidth(),(int)Math.floor((b.x()+b.width())*scale)-inset),bot=Math.min(image.getHeight(),(int)Math.floor((b.y()+b.height())*scale)-inset);
        if(r-x<3||bot-y<3||(long)(r-x)*(bot-y)>300_000)return null;
        return new Crop(image.getSubimage(x,y,r-x,bot-y),x,y);
    }
    private static BufferedImage pad(BufferedImage image,int scale){
        var out=new BufferedImage(image.getWidth()*scale+24,image.getHeight()*scale+24,BufferedImage.TYPE_INT_RGB);
        var g=out.createGraphics();try{g.setColor(Color.WHITE);g.fillRect(0,0,out.getWidth(),out.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image,12,12,image.getWidth()*scale,image.getHeight()*scale,null);}finally{g.dispose();}return out;
    }
    private static Box map(Crop c,Box b,int scale,double dpi){double p=72/dpi;return new Box((c.x()+(b.x()-12)/scale)*p,(c.y()+(b.y()-12)/scale)*p,b.width()*p/scale,b.height()*p/scale);}
    private static boolean contained(Box b,Box c){return b.x()>=c.x()&&b.y()>=c.y()&&b.x()+b.width()<=c.x()+c.width()&&b.y()+b.height()<=c.y()+c.height();}
    private static double overlap(Box a,Box b){double inter=Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-Math.max(a.x(),b.x()))*Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-Math.max(a.y(),b.y()));return inter/Math.max(.0001,Math.max(a.width()*a.height(),b.width()*b.height()));}
    private static int shade(BufferedImage i,int x,int y){int rgb=i.getRGB(x,y);return (((rgb>>16)&255)+((rgb>>8)&255)+(rgb&255))/3;}
    private static boolean ink(BufferedImage i){int n=0;for(int x=0;x<i.getWidth();x++)for(int y=0;y<i.getHeight();y++)if(shade(i,x,y)<120)n++;return n>=12&&n<.35*i.getWidth()*i.getHeight();}
    /** A caret is a single inverted-V stroke with two monotone arms and
     * a narrow interior; a star, X, cross or noisy/touching glyph fails.
     * Require one separated x-band per OCR character, otherwise abstain. */
    static boolean caret(BufferedImage image,int characters,int position,int threshold){
        var spans=new ArrayList<Span>();int start=-1;
        for(int x=0;x<=image.getWidth();x++){
            boolean black=false;if(x<image.getWidth())for(int y=0;y<image.getHeight();y++)if(shade(image,x,y)<threshold){black=true;break;}
            if(black&&start<0)start=x;
            if(!black&&start>=0){spans.add(new Span(start,x));start=-1;}
        }
        if(spans.size()!=characters||position<0||position>=spans.size())return false;
        var s=spans.get(position);int width=s.end()-s.start();if(width<7)return false;
        double[] means=new double[width];int maxThickness=0;int peak=0;
        for(int j=0;j<width;j++){
            int count=0,sum=0,min=image.getHeight(),max=-1;
            for(int y=0;y<image.getHeight();y++)if(shade(image,s.start()+j,y)<threshold){count++;sum+=y;min=Math.min(min,y);max=Math.max(max,y);}
            if(count==0||max-min+1!=count)return false;
            maxThickness=Math.max(maxThickness,count);means[j]=(double)sum/count;if(means[j]<means[peak])peak=j;
        }
        if(maxThickness>.36*width+1||peak<.3*width||peak>.7*width||
                means[0]-means[peak]<.25*width||means[width-1]-means[peak]<.25*width)return false;
        for(int j=1;j<width;j++)if(j<=peak&&means[j]-means[j-1]>.7||j>peak&&means[j-1]-means[j]>.7)return false;
        return true;
    }
}
