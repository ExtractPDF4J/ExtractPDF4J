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
        OcrLayout.Grid previous=null;OcrDocument.Page priorPage=null,anchor=null;int previousPage=-1,previousIndex=-1,previousCount=0;
        for(var page:pages) {
            var grids=page.evidence().layout().tables();
            for(int t=0;t<grids.size();t++) {
                var grid=grids.get(t);
                boolean adjacent=previous!=null&&page.number()==previousPage+1&&previousIndex==previousCount-1&&t==0&&!conflictingDocuments(priorPage,page)
                        && !conflictingDocuments(anchor,page);
                boolean repeatedHeader=adjacent&&(matches(previous,grid)||
                        (refs.size()>1 && matches(anchor.evidence().layout().tables().get(refs.get(0).tableIndex()),grid)));
                boolean continuation=repeatedHeader||adjacent&&dataContinuation(anchor,page,previous,grid);
                if(!continuation) {
                    if(refs.size()>1)result.add(new Sequence(refs,rows,true));
                    refs=new ArrayList<>();rows=new ArrayList<>();anchor=page;
                }
                refs.add(new Ref(page.number(),t));
                var values=grid.asTable().asList();
                for(int r=repeatedHeader?1:0;r<values.size();r++)rows.add(new Row(page.number(),t,r,values.get(r)));
                previous=grid;priorPage=page;previousIndex=t;previousPage=page.number();previousCount=grids.size();
            }
        }
        if(refs.size()>1)result.add(new Sequence(refs,rows,true));
        return List.copyOf(result);
    }
    private static boolean conflictingDocuments(OcrDocument.Page a,OcrDocument.Page b){
        if(a==null)return true;
        for(String key:List.of("invoice_number","receipt_number","account_number","claim_number","policy_number","patient_name","passport_number")){
            var left=a.fields().stream().filter(f->f.key().equals(key)).map(OcrDocument.Field::value).distinct().toList();
            var right=b.fields().stream().filter(f->f.key().equals(key)).map(OcrDocument.Field::value).distinct().toList();
            if(!left.isEmpty()&&!right.isEmpty()&&!left.equals(right))return true;
        }
        return false;
    }
    private static boolean dataContinuation(OcrDocument.Page a,OcrDocument.Page b,OcrLayout.Grid first,OcrLayout.Grid second){
        // Require a typed tabular document on the preceding page, matching physical columns, and
        // compatible observed data shapes. Do not drop the next page's first row without a repeated header.
        if(!Set.of(OcrDocument.Type.BANK_STATEMENT,OcrDocument.Type.INVOICE,OcrDocument.Type.LAB_REPORT,OcrDocument.Type.INSURANCE_CLAIM).contains(a.classification().type()))return false;
        if(b.classification().type()!=a.classification().type()&&b.classification().type()!=OcrDocument.Type.UNKNOWN&&b.classification().type()!=OcrDocument.Type.FORM)return false;
        if(first.rows()<2||second.rows()<2||first.columns()!=second.columns()||first.columns()<3)return false;
        var left=first.asTable().asList().get(first.rows()-1);var right=second.asTable().asList().get(0);
        int typed=0;
        for(int c=0;c<first.columns();c++){
            String l=shape(left.get(c)),r=shape(right.get(c));
            if(l.equals("EMPTY")||r.equals("EMPTY")||!l.equals(r))return false;
            if(!l.equals("TEXT"))typed++;
            if(!columnCenterMatches(first,first.rows()-1,second,0,c))return false;
        }
        return typed>=2;
    }
    private static String shape(String s){
        s=s.strip();
        if(s.isEmpty())return "EMPTY";
        if(s.matches("\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}"))return "DATE";
        if(s.matches("(?:[A-Z]{3}\\s*)?[$£€₹]?\\s*-?\\d+(?:,\\d{3})*(?:\\.\\d+)?"))return "NUMBER";
        return "TEXT";
    }
    private static boolean columnCenterMatches(OcrLayout.Grid a,int ar,OcrLayout.Grid b,int br,int c){
        if(a.box().width()<=0||b.box().width()<=0)return false;
        var ac=a.cells().stream().filter(x->x.row()==ar&&x.column()==c&&x.columnSpan()==1&&x.rowSpan()==1).findFirst();
        var bc=b.cells().stream().filter(x->x.row()==br&&x.column()==c&&x.columnSpan()==1&&x.rowSpan()==1).findFirst();
        if(ac.isEmpty()||bc.isEmpty())return false;
        double ca=(ac.get().box().x()+ac.get().box().width()/2-a.box().x())/a.box().width();
        double cb=(bc.get().box().x()+bc.get().box().width()/2-b.box().x())/b.box().width();
        return Math.abs(ca-cb)<=.12;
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
