import com.extractpdf4j.ocr.*;
import java.util.*;
import java.awt.image.BufferedImage;
import java.awt.Color;
public class ReadingOrderBenchmark {
 static OcrEngine.Word w(String text,int x,int y,int width,int height){return new OcrEngine.Word(text,90,new OcrEngine.Box(x,y,width,height),1,1,1,1);}
 record Case(String id,List<OcrEngine.Word> words,List<String> expected){}
 public static void main(String[] args){
  List<Case> cases=List.of(
   new Case("two-staggered-columns",List.of(w("R1",210,20,75,12),w("L1",20,30,70,12),w("L2",20,47,70,12),w("R2",210,37,75,12)),List.of("L1","L2","R1","R2")),
   new Case("top-right-then-bottom-left",List.of(w("Bottom",5,60,65,12),w("Top",200,15,80,12)),List.of("Top","Bottom")),
   new Case("spanning-heading-footer",List.of(w("Rtwo",235,57,100,12),w("Footer",10,94,330,12),w("Ltwo",10,62,115,12),w("Heading",10,10,330,12),w("Rone",235,37,110,12),w("Lone",10,42,120,12)),List.of("Heading","Lone","Ltwo","Rone","Rtwo","Footer")),
   new Case("same-row-label-value",List.of(w("Amount",200,17,65,12),w("Claimed",5,15,70,12)),List.of("Claimed","Amount")),
   new Case("one-column",List.of(w("Third",12,64,100,12),w("First",10,12,160,12),w("Second",12,38,120,12)),List.of("First","Second","Third")),
   new Case("upper-left-lower-right",List.of(w("Lower",210,65,90,12),w("Upper",15,15,100,12)),List.of("Upper","Lower")));
  long pair=0,correct=0;int exact=0;
  for(Case c:cases){
   var image=new BufferedImage(400,150,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,400,150);g.dispose();
   var l=new GeometricLayoutEngine().analyze(image,c.words);
   List<String> observed=Arrays.stream(l.blocks().stream().map(OcrLayout.Block::text).collect(java.util.stream.Collectors.joining(" ")).split("\\s+")).toList();
   if(observed.equals(c.expected))exact++;
   for(int i=0;i<c.expected.size();i++)for(int j=i+1;j<c.expected.size();j++){pair++;int a=observed.indexOf(c.expected.get(i)),b=observed.indexOf(c.expected.get(j));if(a>=0&&b>a)correct++;}
   System.out.println(c.id+" "+observed+" expected "+c.expected);
  }
  System.out.println("exact="+exact+"/"+cases.size()+" pairs="+correct+"/"+pair);
 }
}
