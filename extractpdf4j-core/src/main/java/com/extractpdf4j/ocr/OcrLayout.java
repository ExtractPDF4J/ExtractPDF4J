package com.extractpdf4j.ocr;

import com.extractpdf4j.helpers.Table;
import java.util.*;
import java.util.function.Function;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Immutable geometry graph. Analyzer coordinates are pixels; evidence uses source-page points. */
public record OcrLayout(List<Block> blocks, List<Grid> tables, List<String> warnings,List<NestedGrid> nestedTables) {
    public OcrLayout(List<Block> blocks,List<Grid> tables,List<String> warnings){this(blocks,tables,warnings,List.of());}
    public OcrLayout { blocks=List.copyOf(blocks);tables=List.copyOf(tables);warnings=List.copyOf(warnings);nestedTables=List.copyOf(nestedTables);
        if(nestedTables.size()>12)throw new IllegalArgumentException("Nested table budget"); }
    /** Separate topology proposal; child tokens already belong to the primary table and are NOT emitted twice. */
    public record NestedGrid(Box parentTable,Box parentCell,Grid grid){
        public NestedGrid{Objects.requireNonNull(parentTable);Objects.requireNonNull(parentCell);Objects.requireNonNull(grid);}
    }
    public enum Kind { TEXT, RULED_TABLE, BORDERLESS_TABLE }
    public record Block(Kind kind, Box box, String text, List<Integer> tokenIndices, int readingOrder,String role) {
        public Block(Kind kind,Box box,String text,List<Integer> tokenIndices,int readingOrder){this(kind,box,text,tokenIndices,readingOrder,kind==null?"TEXT":kind.name());}
        public Block {if(kind==null||box==null||text==null||readingOrder<0||role==null||role.isBlank()||role.length()>80)throw new IllegalArgumentException("Invalid layout block");tokenIndices=List.copyOf(tokenIndices); }
    }
    public record Cell(int row, int column, int rowSpan, int columnSpan, Box box, String text, List<Integer> tokenIndices, List<OcrImageOptions.Point> sourcePolygon) {
        public Cell(int row,int column,int rowSpan,int columnSpan,Box box,String text,List<Integer> tokenIndices) {
            this(row,column,rowSpan,columnSpan,box,text,tokenIndices,List.of());
        }
        public Cell {if(row<0||column<0||rowSpan<1||columnSpan<1||box==null||text==null)throw new IllegalArgumentException("Invalid layout cell");tokenIndices=List.copyOf(tokenIndices);sourcePolygon=List.copyOf(sourcePolygon);if(!sourcePolygon.isEmpty()&&sourcePolygon.size()!=4)throw new IllegalArgumentException("Cell source polygon requires four corners"); }
    }
    public record Grid(Kind kind, Box box, int rows, int columns, List<Cell> cells, List<String> warnings,List<OcrTableValidator.Issue> issues) {
        public Grid(Kind kind,Box box,int rows,int columns,List<Cell> cells,List<String> warnings){this(kind,box,rows,columns,cells,warnings,List.of());}
        public Grid {
            if(kind==null||kind==Kind.TEXT||box==null||rows<1||columns<1||(long)rows*columns>4000)throw new IllegalArgumentException("Invalid or excessive table dimensions");
            cells=List.copyOf(cells);warnings=List.copyOf(warnings);issues=List.copyOf(issues);
            boolean[][] covered=new boolean[rows][columns];
            for(Cell c:cells){if(c.row()+c.rowSpan()>rows||c.column()+c.columnSpan()>columns)throw new IllegalArgumentException("Cell span outside table");for(int r=c.row();r<c.row()+c.rowSpan();r++)for(int col=c.column();col<c.column()+c.columnSpan();col++){if(covered[r][col])throw new IllegalArgumentException("Overlapping cell spans");covered[r][col]=true;}}
        }
        /** Covered positions of merged cells stay blank; the span remains available in this graph. */
        public Table asTable() {
            List<List<String>> values=new ArrayList<>();
            for(int r=0;r<rows;r++) values.add(new ArrayList<>(Collections.nCopies(columns,"")));
            for(Cell c:cells) values.get(c.row()).set(c.column(),c.text());
            return new Table(values,List.of(),List.of());
        }
    }
    public static OcrLayout empty() { return new OcrLayout(List.of(),List.of(),List.of()); }
    public OcrLayout mapGeometry(Function<Box,Box> mapper,Function<Box,List<OcrImageOptions.Point>> polygons) {
        return new OcrLayout(blocks.stream().map(b->new Block(b.kind(),mapper.apply(b.box()),b.text(),b.tokenIndices(),b.readingOrder(),b.role())).toList(),
            tables.stream().map(t->mapGrid(t,mapper,polygons)).toList(),warnings,
            nestedTables.stream().map(n->new NestedGrid(mapper.apply(n.parentTable()),mapper.apply(n.parentCell()),mapGrid(n.grid(),mapper,polygons))).toList());
    }
    private static Grid mapGrid(Grid t,Function<Box,Box> mapper,Function<Box,List<OcrImageOptions.Point>> polygons){
        return new Grid(t.kind(),mapper.apply(t.box()),t.rows(),t.columns(),
                t.cells().stream().map(c->new Cell(c.row(),c.column(),c.rowSpan(),c.columnSpan(),mapper.apply(c.box()),c.text(),c.tokenIndices(),polygons.apply(c.box()))).toList(),t.warnings(),t.issues());
    }
}
