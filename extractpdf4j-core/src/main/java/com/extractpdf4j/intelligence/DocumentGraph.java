package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;

/**
 * Additive structural graph of already observed layout. This phase does
 * not infer new sections, line order, columns or cross-page relationships.
 * Token identities reside in the evidence catalog and are referenced here.
 */
public final class DocumentGraph {
    public enum Kind { PAGE,BLOCK,TABLE,CELL,NESTED_TABLE }
    public enum Relation { CONTAINS,READING_ORDER,NESTED_IN }
    public record Node(String id,Kind kind,int page,Box sourceBox,List<EvidenceCatalog.Ref> evidenceRefs,Map<String,String> attributes) {
        public Node {
            Objects.requireNonNull(id);Objects.requireNonNull(kind);
            evidenceRefs=List.copyOf(evidenceRefs);
            attributes=Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }
    public record Edge(String from,String to,Relation relation) {}
    public record Issue(String nodeId,String reason) {}
    private final Map<String,Node> nodes;
    private final List<Edge> edges;
    private final List<Issue> issues;
    private DocumentGraph(Map<String,Node> nodes,List<Edge> edges,List<Issue> issues){
        this.nodes=Collections.unmodifiableMap(new LinkedHashMap<>(nodes));this.edges=List.copyOf(edges);this.issues=List.copyOf(issues);
    }
    public Map<String,Node> nodes(){return nodes;}
    public List<Edge> edges(){return edges;}
    public List<Issue> issues(){return issues;}
    static String pageId(EvidenceCatalog c,int page){return c.observationSetId()+"/page/"+page;}
    static String tableId(EvidenceCatalog c,int page,int table){return pageId(c,page)+"/table/"+table;}
    static String cellId(String table,int row,int column){return table+"/cell/"+row+"/"+column;}
    static DocumentGraph from(OcrDocument document,EvidenceCatalog catalog){
        var nodes=new LinkedHashMap<String,Node>();var edges=new ArrayList<Edge>();var issues=new ArrayList<Issue>();
        for(var page:document.pages()){
            int n=page.number();String pageId=pageId(catalog,n);var e=page.evidence();
            nodes.put(pageId,new Node(pageId,Kind.PAGE,n,null,List.of(),Map.of("classification",page.classification().type().name())));
            var ordered=new ArrayList<Map.Entry<Integer,String>>();
            for(int i=0;i<e.layout().blocks().size();i++){
                var block=e.layout().blocks().get(i);String id=pageId+"/block/"+i;
                nodes.put(id,new Node(id,Kind.BLOCK,n,block.box(),refs(catalog,n,block.tokenIndices(),id,issues),
                        Map.of("layoutKind",block.kind().name(),"role",block.role(),"readingOrder",Integer.toString(block.readingOrder()))));
                edges.add(new Edge(pageId,id,Relation.CONTAINS));ordered.add(Map.entry(block.readingOrder(),id));
            }
            ordered.sort(Map.Entry.comparingByKey());
            Map<Integer,Long> counts=new HashMap<>();for(var b:ordered)counts.merge(b.getKey(),1L,Long::sum);
            for(int i=1;i<ordered.size();i++){
                var prev=ordered.get(i-1);var next=ordered.get(i);
                if(counts.get(prev.getKey())==1&&counts.get(next.getKey())==1)
                    edges.add(new Edge(prev.getValue(),next.getValue(),Relation.READING_ORDER));
            }
            if(counts.values().stream().anyMatch(v->v>1))issues.add(new Issue(pageId,"Repeated block reading order; ties left unresolved"));
            var tables=e.layout().tables();
            for(int t=0;t<tables.size();t++){
                String id=tableId(catalog,n,t);
                appendGrid(nodes,edges,issues,catalog,n,id,tables.get(t),Kind.TABLE);
                edges.add(new Edge(pageId,id,Relation.CONTAINS));
            }
            for(int k=0;k<e.layout().nestedTables().size();k++){
                var nested=e.layout().nestedTables().get(k);String id=pageId+"/nested/"+k;
                appendGrid(nodes,edges,issues,catalog,n,id,nested.grid(),Kind.NESTED_TABLE);
                var owners=new ArrayList<String>();
                for(int t=0;t<tables.size();t++)if(tables.get(t).box().equals(nested.parentTable()))
                    for(var cell:tables.get(t).cells())if(cell.box().equals(nested.parentCell()))
                        owners.add(cellId(tableId(catalog,n,t),cell.row(),cell.column()));
                if(owners.size()==1)edges.add(new Edge(id,owners.get(0),Relation.NESTED_IN));
                else issues.add(new Issue(id,"Nested table parent missing or ambiguous"));
            }
        }
        return new DocumentGraph(nodes,edges,issues);
    }
    private static void appendGrid(Map<String,Node> nodes,List<Edge> edges,List<Issue> issues,EvidenceCatalog catalog,
                                   int page,String id,OcrLayout.Grid grid,Kind kind){
        var all=new LinkedHashSet<Integer>();grid.cells().forEach(c->all.addAll(c.tokenIndices()));
        nodes.put(id,new Node(id,kind,page,grid.box(),refs(catalog,page,List.copyOf(all),id,issues),
                Map.of("layoutKind",grid.kind().name(),"rows",Integer.toString(grid.rows()),"columns",Integer.toString(grid.columns()))));
        for(var cell:grid.cells()){
            String cid=cellId(id,cell.row(),cell.column());
            nodes.put(cid,new Node(cid,Kind.CELL,page,cell.box(),refs(catalog,page,cell.tokenIndices(),cid,issues),
                    Map.of("row",Integer.toString(cell.row()),"column",Integer.toString(cell.column()),
                            "rowSpan",Integer.toString(cell.rowSpan()),"columnSpan",Integer.toString(cell.columnSpan()))));
            edges.add(new Edge(id,cid,Relation.CONTAINS));
        }
    }
    private static List<EvidenceCatalog.Ref> refs(EvidenceCatalog catalog,int page,List<Integer> indices,String node,List<Issue> issues){
        var refs=new LinkedHashSet<EvidenceCatalog.Ref>();
        for(Integer i:indices){
            var entry=i==null?Optional.<EvidenceCatalog.Entry>empty():catalog.get(page,i);
            if(entry.isEmpty())issues.add(new Issue(node,"Layout references missing source token"));
            else if(!refs.add(entry.get().ref()))issues.add(new Issue(node,"Layout repeats a source token"));
        }
        return List.copyOf(refs);
    }
}
