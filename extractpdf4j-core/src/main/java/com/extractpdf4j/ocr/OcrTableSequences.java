package com.extractpdf4j.ocr;

import java.util.*;

/** Conservative cross-page table continuation candidates; original page grids are not modified. */
public final class OcrTableSequences {
    private OcrTableSequences() {}
    public record Ref(int page,int tableIndex) {}
    public record Row(int page,int tableIndex,int rowIndex,List<String> cells) {
        public Row {cells=List.copyOf(cells);}
    }
    public record Sequence(List<Ref> sourceTables,List<Row> rows,boolean requiresReview) {
        public Sequence {sourceTables=List.copyOf(sourceTables);rows=List.copyOf(rows);}
    }
    public static List<Sequence> link(List<OcrDocument.Page> pages) {
        List<Sequence> result=new ArrayList<>();
        List<Ref> refs=new ArrayList<>();List<Row> rows=new ArrayList<>();
        OcrLayout.Grid previous=null;int previousPage=-1,previousIndex=-1,previousCount=0;
        for(var page:pages) {
            var grids=page.evidence().layout().tables();
            for(int t=0;t<grids.size();t++) {
                var grid=grids.get(t);
                boolean continuation=previous!=null&&page.number()==previousPage+1&&previousIndex==previousCount-1&&t==0
                        &&matches(previous,grid);
                if(!continuation) {
                    if(refs.size()>1)result.add(new Sequence(refs,rows,true));
                    refs=new ArrayList<>();rows=new ArrayList<>();
                }
                refs.add(new Ref(page.number(),t));
                var values=grid.asTable().asList();
                for(int r=continuation?1:0;r<values.size();r++)rows.add(new Row(page.number(),t,r,values.get(r)));
                previous=grid;previousIndex=t;previousPage=page.number();previousCount=grids.size();
            }
        }
        if(refs.size()>1)result.add(new Sequence(refs,rows,true));
        return List.copyOf(result);
    }
    static boolean matches(OcrLayout.Grid a,OcrLayout.Grid b) {
        if(a.columns()!=b.columns()||a.columns()<2||a.rows()<2||b.rows()<2||a.box().width()<=0||b.box().width()<=0)return false;
        var ah=a.asTable().asList().get(0).stream().map(OcrSemanticRecords::normalize).toList();
        var bh=b.asTable().asList().get(0).stream().map(OcrSemanticRecords::normalize).toList();
        if(!ah.equals(bh)||ah.stream().anyMatch(s->s.isBlank()||!s.matches(".*\\p{L}.*"))||new HashSet<>(ah).size()!=ah.size())return false;
        // Require consistent normalized column centers of unmerged header cells.
        for(int col=0;col<a.columns();col++) {
            final int c=col;
            var ac=a.cells().stream().filter(x->x.row()==0&&x.column()==c&&x.columnSpan()==1&&x.rowSpan()==1).findFirst();
            var bc=b.cells().stream().filter(x->x.row()==0&&x.column()==c&&x.columnSpan()==1&&x.rowSpan()==1).findFirst();
            if(ac.isEmpty()||bc.isEmpty())return false;
            double ca=(ac.get().box().x()+ac.get().box().width()/2-a.box().x())/a.box().width();
            double cb=(bc.get().box().x()+bc.get().box().width()/2-b.box().x())/b.box().width();
            if(Math.abs(ca-cb)>.12)return false;
        }
        return true;
    }
}
