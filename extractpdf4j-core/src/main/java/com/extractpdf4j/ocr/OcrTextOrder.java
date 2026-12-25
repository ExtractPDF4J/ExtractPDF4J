package com.extractpdf4j.ocr;

import java.util.*;
import static com.extractpdf4j.ocr.OcrEngine.*;

/** Logical token order for predominantly RTL text; table geometry remains left-to-right physical columns. */
public final class OcrTextOrder {
    private OcrTextOrder(){}
    static boolean rtl(String text){
        int r=0,l=0;
        for(int c:text.codePoints().toArray()){
            byte d=Character.getDirectionality(c);
            if(d==Character.DIRECTIONALITY_RIGHT_TO_LEFT||d==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)r++;
            else if(d==Character.DIRECTIONALITY_LEFT_TO_RIGHT)l++;
        }
        return r>0&&r>l;
    }
    static List<Integer> logical(List<Integer> physical,List<Word> words){
        if(!rtl(physical.stream().map(i->words.get(i).text()).collect(java.util.stream.Collectors.joining(" "))))return List.copyOf(physical);
        List<Integer> out=new ArrayList<>();
        for(int i=physical.size()-1;i>=0;){
            int id=physical.get(i);
            if(rtl(words.get(id).text())){out.add(id);i--;continue;}
            int j=i;
            while(j>=0&&!rtl(words.get(physical.get(j)).text()))j--;
            // Latin/numeric token groups retain physical left-to-right order.
            out.addAll(physical.subList(j+1,i+1));i=j;
        }
        return List.copyOf(out);
    }
}
