package com.extractpdf4j.intelligence;

import com.extractpdf4j.ocr.*;
import com.extractpdf4j.ocr.OcrEngine.Box;
import java.util.*;

/**
 * Additive structural graph of observed layout. Advanced spatial mode
 * additionally projects bounded line regions in the analysis frame without
 * changing the source geometry. No semantic sections or cross-page roles
 * are inferred. Token identities always resolve through the catalog.
 */
public final class DocumentGraph {
    public enum Kind { PAGE,BLOCK,TABLE,CELL,NESTED_TABLE,LINE }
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
            boolean advanced=page.preparation().contains("Advanced spatial/layout reconstruction enabled");
            nodes.put(pageId,new Node(pageId,Kind.PAGE,n,null,List.of(),Map.of("classification",page.classification().type().name())));
            var ordered=new ArrayList<Map.Entry<Integer,String>>();
            for(int i=0;i<e.layout().blocks().size();i++){
                var block=e.layout().blocks().get(i);String id=pageId+"/block/"+i;
                nodes.put(id,new Node(id,Kind.BLOCK,n,block.box(),refs(catalog,n,block.tokenIndices(),id,issues),
                        Map.of("layoutKind",block.kind().name(),"role",block.role(),"readingOrder",Integer.toString(block.readingOrder()))));
                edges.add(new Edge(pageId,id,Relation.CONTAINS));ordered.add(Map.entry(block.readingOrder(),id));
                if(advanced&&block.kind()==OcrLayout.Kind.TEXT)appendLines(nodes,edges,issues,catalog,n,id,block.tokenIndices());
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
                appendGrid(nodes,edges,issues,catalog,n,id,tables.get(t),Kind.TABLE,advanced);
                edges.add(new Edge(pageId,id,Relation.CONTAINS));
            }
            for(int k=0;k<e.layout().nestedTables().size();k++){
                var nested=e.layout().nestedTables().get(k);String id=pageId+"/nested/"+k;
                appendGrid(nodes,edges,issues,catalog,n,id,nested.grid(),Kind.NESTED_TABLE,advanced);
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
                                   int page,String id,OcrLayout.Grid grid,Kind kind,boolean advanced){
        var all=new LinkedHashSet<Integer>();grid.cells().forEach(c->all.addAll(c.tokenIndices()));
        nodes.put(id,new Node(id,kind,page,grid.box(),refs(catalog,page,List.copyOf(all),id,issues),
                Map.of("layoutKind",grid.kind().name(),"rows",Integer.toString(grid.rows()),"columns",Integer.toString(grid.columns()))));
        for(var cell:grid.cells()){
            String cid=cellId(id,cell.row(),cell.column());
            nodes.put(cid,new Node(cid,Kind.CELL,page,cell.box(),refs(catalog,page,cell.tokenIndices(),cid,issues),
                    Map.of("row",Integer.toString(cell.row()),"column",Integer.toString(cell.column()),
                            "rowSpan",Integer.toString(cell.rowSpan()),"columnSpan",Integer.toString(cell.columnSpan()))));
            edges.add(new Edge(id,cid,Relation.CONTAINS));
            if(advanced)appendLines(nodes,edges,issues,catalog,page,cid,cell.tokenIndices());
        }
    }

    private record Positioned(EvidenceCatalog.Entry entry,Box geometry){}
    private static final class Band {
        double top,bottom;
        final List<Positioned> members=new ArrayList<>();
        Band(Positioned p){top=p.geometry().y();bottom=top+p.geometry().height();members.add(p);}
        boolean overlaps(Positioned p){
            Box b=p.geometry();return Math.min(bottom,b.y()+b.height())-Math.max(top,b.y())>=.5*Math.min(bottom-top,b.height());
        }
        void add(Positioned p){members.add(p);top=Math.max(top,p.geometry().y());bottom=Math.min(bottom,p.geometry().y()+p.geometry().height());}
    }
    /** Local line hypotheses only. All boundaries use existing boxes;
     * disjoint same-band segments cannot assert a global left/right order. */
    private static void appendLines(Map<String,Node> nodes,List<Edge> edges,List<Issue> issues,EvidenceCatalog catalog,
                                    int page,String parent,List<Integer> tokens){
        if(tokens.isEmpty())return;
        if(tokens.size()>4000){issues.add(new Issue(parent,"Line projection budget; original block/cell retained"));return;}
        var entries=new ArrayList<EvidenceCatalog.Entry>();
        var unique=new HashSet<Integer>();
        for(Integer i:tokens){
            var e=i==null?Optional.<EvidenceCatalog.Entry>empty():catalog.get(page,i);
            if(e.isEmpty()||!unique.add(i)){issues.add(new Issue(parent,"Invalid line source references; line order unresolved"));return;}
            entries.add(e.get());
        }
        boolean upright=entries.stream().allMatch(e->e.analysisBox()!=null);
        if(!upright&&entries.stream().anyMatch(e->e.analysisBox()!=null)){issues.add(new Issue(parent,"Mixed analysis frames; line order unresolved"));return;}
        var positions=entries.stream().map(e->new Positioned(e,upright?e.analysisBox():e.sourceBox()))
                .sorted(Comparator.comparingDouble((Positioned p)->p.geometry().y()).thenComparingDouble(p->p.geometry().x())
                        .thenComparingInt(p->p.entry().ref().tokenIndex())).toList();
        if(positions.stream().anyMatch(p->p.geometry().height()<=0||p.geometry().width()<=0)){
            issues.add(new Issue(parent,"Nonpositive line geometry; line order unresolved"));return;
        }
        var heights=positions.stream().mapToDouble(p->p.geometry().height()).sorted().toArray();
        double h=heights[heights.length/2];
        var bands=new ArrayList<Band>();
        for(var position:positions){
            var matches=new ArrayList<Band>();
            // The 4,000-token cap bounds this comparison. Do not assume
            // earlier bands have monotone bottoms (tall tokens can overlap).
            for(int j=bands.size()-1;j>=0;j--){
                Band b=bands.get(j);
                if(b.overlaps(position))matches.add(b);
                if(matches.size()>1){issues.add(new Issue(parent,"Competing line bands; line order unresolved"));return;}
            }
            if(matches.isEmpty())bands.add(new Band(position));else matches.get(0).add(position);
        }
        // A parent can include separated form columns: identify distinct
        // line regions but don't guess their reading order. Keep source
        // order for tokens inside a segment, rather than inventing bidi order.
        String prior=null;int count=0;
        for(int i=0;i<bands.size();i++){
            var sorted=bands.get(i).members.stream().sorted(Comparator.comparingDouble(p->p.geometry().x())).toList();
            var parts=new ArrayList<List<Positioned>>();
            var current=new ArrayList<Positioned>();double right=Double.NEGATIVE_INFINITY;
            for(var p:sorted){
                if(!current.isEmpty()&&p.geometry().x()-right>h*3){parts.add(current);current=new ArrayList<>();right=Double.NEGATIVE_INFINITY;}
                current.add(p);right=Math.max(right,p.geometry().x()+p.geometry().width());
            }
            if(!current.isEmpty())parts.add(current);
            String single=null;
            for(var part:parts){
                var set=new HashSet<>(part.stream().map(p->p.entry().ref()).toList());
                var ordered=entries.stream().filter(e->set.contains(e.ref())).toList();
                String id=parent+"/line/"+count++;
                Box source=union(ordered.stream().map(EvidenceCatalog.Entry::sourceBox).toList());
                nodes.put(id,new Node(id,Kind.LINE,page,source,ordered.stream().map(EvidenceCatalog.Entry::ref).toList(),
                        Map.of("frame",upright?"upright_analysis":"source","band",Integer.toString(i),"status","geometry_hypothesis")));
                edges.add(new Edge(parent,id,Relation.CONTAINS));single=id;
            }
            if(parts.size()==1&&prior!=null)edges.add(new Edge(prior,single,Relation.READING_ORDER));
            if(parts.size()>1)issues.add(new Issue(parent,"Disjoint same-band line regions; horizontal order unresolved"));
            prior=parts.size()==1?single:null;
        }
    }
    private static Box union(List<Box> boxes){
        double x=Double.POSITIVE_INFINITY,y=x,r=Double.NEGATIVE_INFINITY,b=r;
        for(Box box:boxes){x=Math.min(x,box.x());y=Math.min(y,box.y());r=Math.max(r,box.x()+box.width());b=Math.max(b,box.y()+box.height());}
        return new Box(x,y,r-x,b-y);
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
