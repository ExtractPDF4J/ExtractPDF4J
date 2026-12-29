package com.extractpdf4j.ocr;

import java.util.*;
import java.util.stream.Collectors;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Conservative whitespace ordering: sustained columns, spanning bands, stable row fallback.
 * Physical geometry and original token identity are preserved; this is not a learned layout model. */
final class OcrReadingOrder {
    private OcrReadingOrder(){}
    private record Interval(int id,double start,double end){}
    private record Split(double gap,List<Integer> first,List<Integer> second){}
    static List<List<Integer>> regions(List<Integer> ids,List<Word> words,double height){
        return cut(ids,words,Math.max(1,height),0);
    }
    private static List<List<Integer>> cut(List<Integer> ids,List<Word> words,double height,int depth){
        if(ids.isEmpty())return List.of();
        if(ids.size()==1||depth>=20)return List.of(rowOrder(ids,words,height));
        Split split=gap(ids,words,true,height*1.6,height);
        // A wide field gutter is not a pair of newspaper columns.
        // Repeated explicit labels aligned with unique values stay in row order.
        if(split!=null&&pairedForm(split,words,height))split=null;
        boolean columns=split!=null;
        if(!columns)split=gap(ids,words,false,height*.65,height);
        if(split==null)return List.of(rowOrder(ids,words,height));
        List<Integer> a=split.first(),b=split.second();
        if(columns&&OcrTextOrder.rtl(ids.stream().map(i->words.get(i).text()).collect(Collectors.joining(" ")))){
            a=split.second();b=split.first();
        }
        List<List<Integer>> out=new ArrayList<>(cut(a,words,height,depth+1));
        out.addAll(cut(b,words,height,depth+1));return out;
    }
    private static boolean pairedForm(Split split,List<Word> words,double height){
        for(boolean rtl:new boolean[]{false,true}){
            var labelRows=GeometricLayoutEngine.lines(rtl?split.second():split.first(),words);
            var valueRows=GeometricLayoutEngine.lines(rtl?split.first():split.second(),words);
            int paired=0,overlapping=0;Set<Integer> matched=new HashSet<>();
            double[] centers=valueRows.stream().mapToDouble(row->rowCenter(row,words)).sorted().toArray();
            for(var row:labelRows){
                double center=rowCenter(row,words);
                if(centers.length==0||center<centers[0]-height*.65||center>centers[centers.length-1]+height*.65)continue;
                overlapping++;
                String text=OcrTextOrder.logical(row,words).stream().map(i->words.get(i).text()).collect(Collectors.joining(" "));
                if(!text.strip().endsWith(":")||OcrTextOrder.rtl(text)!=rtl)continue;
                int found=Arrays.binarySearch(centers,center-height*.65);
                if(found<0)found=-found-1;
                if(found<centers.length&&centers[found]<=center+height*.65
                        &&(found+1==centers.length||centers[found+1]>center+height*.65)
                        &&matched.add(found))paired++;
            }
            if(paired>=2&&paired*3>=overlapping*2)return true;
        }
        return false;
    }
    private static double rowCenter(List<Integer> row,List<Word> words){
        return row.stream().mapToDouble(i->center(words.get(i).box())).average().orElse(0);
    }
    private static Split gap(List<Integer> ids,List<Word> words,boolean x,double minimum,double height){
        List<Interval> intervals=ids.stream().map(i->{Box b=words.get(i).box();return new Interval(i,
                x?b.x():b.y(),x?b.x()+b.width():b.y()+b.height());})
                .sorted(Comparator.comparingDouble(Interval::start).thenComparingDouble(Interval::end).thenComparingInt(Interval::id)).toList();
        int n=intervals.size();
        double[] suffixTop=new double[n],suffixBottom=new double[n];
        // Prefix and suffix Y extents make all gutter candidates O(n) after
        // sorting, including pages with thousands of sparse observations.
        for(int k=n-1;k>=0;k--){
            Box b=words.get(intervals.get(k).id()).box();
            suffixTop[k]=k==n-1?b.y():Math.min(b.y(),suffixTop[k+1]);
            suffixBottom[k]=k==n-1?b.y()+b.height():Math.max(b.y()+b.height(),suffixBottom[k+1]);
        }
        Box initial=words.get(intervals.get(0).id()).box();
        double end=intervals.get(0).end(),best=minimum,top=initial.y(),bottom=initial.y()+initial.height();
        int bestIndex=-1;
        for(int k=1;k<n;k++){
            Interval interval=intervals.get(k);double width=interval.start()-end;
            double overlap=Math.min(bottom,suffixBottom[k])-Math.max(top,suffixTop[k]);
            boolean sustained=overlap>=height*.6&&bottom-top>=height*1.5&&suffixBottom[k]-suffixTop[k]>=height*1.5;
            if(width>best&&(!x||sustained)){best=width;bestIndex=k;}
            end=Math.max(end,interval.end());
            Box box=words.get(interval.id()).box();top=Math.min(top,box.y());bottom=Math.max(bottom,box.y()+box.height());
        }
        if(bestIndex<0)return null;
        List<Integer> a=intervals.subList(0,bestIndex).stream().map(Interval::id).toList();
        List<Integer> b=intervals.subList(bestIndex,n).stream().map(Interval::id).toList();
        return new Split(best,a,b);
    }
    private static List<Integer> rowOrder(List<Integer> ids,List<Word> words,double height){
        List<Integer> sorted=ids.stream().sorted(Comparator.comparingDouble((Integer i)->center(words.get(i).box()))
                .thenComparingDouble(i->words.get(i).box().x()).thenComparingInt(i->i)).toList();
        List<Integer> out=new ArrayList<>();
        for(int i=0;i<sorted.size();){
            int j=i+1;double anchor=center(words.get(sorted.get(i)).box());
            while(j<sorted.size()&&center(words.get(sorted.get(j)).box())-anchor<=height*.48)j++;
            List<Integer> row=new ArrayList<>(sorted.subList(i,j));
            row.sort(Comparator.comparingDouble((Integer k)->words.get(k).box().x()).thenComparingInt(k->k));
            out.addAll(OcrTextOrder.logical(row,words));i=j;
        }
        return List.copyOf(out);
    }
    private static double center(Box b){return b.y()+b.height()/2;}
}
