import com.extractpdf4j.ocr.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;

/** Original fictional training data, source-disjoint publisher crops, and frozen holdout.
 * The semantic task uses oracle observations; no real document or accuracy certification.
 */
public class LearnedModelBenchmark {
    record Case(String split,String family,String label,double[] features){}
    static final String[] KEYS={"total","tax","claim_number","patient_name","invoice_number","account_number"};
    static final String[][] ALIASES={{"Total","GST","Claim","Patient","Invoice","Account"},{"Amount","Tax","Claim ID","Name","Invoice ID","Account ID"},{"Total due","GST amount","Claim no","Patient name","Invoice no","Account no"},{"Total payable","Tax due","Claim number","Member name","Invoice number","Bank account"}};
    static final String[] REGION={"PRINTED","TABLE","DEGRADED","MIXED"};
    static final String[] FONTS={"SansSerif","Serif","Monospaced","Dialog"};
    static final String[] WORDS={"MEDICAL CLAIM","TOTAL PAYABLE","INVOICE NO","Patient check","Account balance","Fictional test line"};
    static BufferedImage region(Random rng,String label,int family){
        int w=240+rng.nextInt(150),h=label.equals("TABLE")?150:55+rng.nextInt(45);
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();
        g.setColor(new Color(238+rng.nextInt(18),238+rng.nextInt(18),238+rng.nextInt(18)));g.fillRect(0,0,w,h);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(FONTS[family%4],family%3==0?Font.BOLD:Font.PLAIN,15+rng.nextInt(15)));
        g.setColor(label.equals("DEGRADED")?new Color(170+rng.nextInt(30),175,182):new Color(20+rng.nextInt(45),25,32));
        if(label.equals("TABLE")){int rows=3+rng.nextInt(3),cols=2+rng.nextInt(3);for(int j=0;j<=rows;j++)g.drawLine(10,10+j*(h-20)/rows,w-10,10+j*(h-20)/rows);for(int j=0;j<=cols;j++)g.drawLine(10+j*(w-20)/cols,10,10+j*(w-20)/cols,h-10);g.setFont(new Font(FONTS[family%4],Font.PLAIN,12));for(int i=0;i<rows;i++)for(int j=0;j<cols;j++)g.drawString(""+(10+rng.nextInt(80)),16+j*(w-20)/cols,23+i*(h-20)/rows);}
        else{g.drawString(WORDS[rng.nextInt(WORDS.length)]+" "+rng.nextInt(9999),8,h/2);
            if(label.equals("MIXED")){g.setColor(new Color(40,67,147));g.setStroke(new BasicStroke(2));for(int i=0;i<8;i++){int x=12+i*(w-30)/8;g.drawArc(x,h/2+5,18,20,30,300);g.drawLine(x,h-8,x+17,h/2+8);}}
            if(label.equals("DEGRADED")){for(int i=0;i<60;i++){g.setColor(new Color(185+rng.nextInt(55),190,195));g.fillRect(rng.nextInt(w),rng.nextInt(h),2,1);}}
        }
        g.dispose();return image;
    }
    static List<Case> regionData(Path dir)throws Exception{
        List<Case> data=new ArrayList<>();Set<String> train=new HashSet<>(),test=new HashSet<>();
        for(String line:Files.readAllLines(dir.resolve("regions.tsv"))){
            String[] r=line.split("\t");Path img=dir.resolve(r[3]);String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(img)));
            if(!hash.equals(r[4]))throw new IllegalStateException("Source crop hash mismatch");
            (r[0].equals("train")?train:test).add(r[1]);data.add(new Case(r[0],r[1],r[2],OcrRegionFeatures.extract(ImageIO.read(img.toFile()))));
        }
        if(!Collections.disjoint(train,test))throw new IllegalStateException("source leakage");
        Random rng=new Random(12629);
        for(int family=0;family<8;family++)for(String label:REGION)for(int i=0;i<30;i++){
            var img=region(rng,label,family);data.add(new Case(family<5?"train":"test","synthetic-region-"+family,label,OcrRegionFeatures.extract(img)));img.flush();
        }
        return data;
    }
    record Semantic(BufferedImage image,List<OcrNativeMultimodalModel.Token> tokens,List<String> labels){}
    static Semantic semantic(Random rng,int family){
        int w=720,h=440;BufferedImage im=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);Graphics2D g=im.createGraphics();
        int background=228+rng.nextInt(28);g.setColor(new Color(background,background,background));g.fillRect(0,0,w,h);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        List<OcrNativeMultimodalModel.Token> tokens=new ArrayList<>();List<String> labels=new ArrayList<>();
        int variant=family%4;String[] aliases=ALIASES[variant];List<Integer> fields=new ArrayList<>(List.of(0,1,2,3,4,5));Collections.shuffle(fields,rng);
        g.setColor(Color.DARK_GRAY);boxText(g,im,tokens,labels,"FICTIONAL FORM","O",25,35,new Font(FONTS[family%4],Font.BOLD,22));
        for(int row=0;row<fields.size();row++){
            int key=fields.get(row);int y=75+row*50+rng.nextInt(10);int x=20+rng.nextInt(35);
            int font=15+rng.nextInt(9);Font labelFont=new Font(FONTS[family%4],family%2==0?Font.BOLD:Font.PLAIN,font),valueFont=new Font(FONTS[(family+1)%4],Font.PLAIN,font);
            g.setColor(new Color(40,40,40));int end=boxText(g,im,tokens,labels,aliases[key]+(family%2==0?":":""),"O",x,y,labelFont);
            g.setColor(new Color(23,35+rng.nextInt(50),65));
            String val=switch(key){case 0,1->"$"+(10+rng.nextInt(900))+"."+String.format(Locale.ROOT,"%02d",rng.nextInt(100));case 3->"TEST PERSON"+(100+rng.nextInt(899));default->"TEST-"+(100000+rng.nextInt(900000));};
            int valueX=family%2==0?Math.max(end+15,250+rng.nextInt(40)):end+12+rng.nextInt(18);
            String[] words=val.split(" ");for(int i=0;i<words.length;i++)valueX=boxText(g,im,tokens,labels,words[i],(i==0?"B-":"I-")+KEYS[key],valueX,y,valueFont)+6;
            if(family%3==0){g.setColor(Color.GRAY);boxText(g,im,tokens,labels,"COPY","O",Math.min(620,valueX+12),y,new Font("SansSerif",Font.ITALIC,12));}
        }
        g.dispose();return new Semantic(im,tokens,labels);
    }
    static int boxText(Graphics2D g,BufferedImage im,List<OcrNativeMultimodalModel.Token> tokens,List<String> labels,String text,String label,int x,int y,Font f){
        g.setFont(f);var fm=g.getFontMetrics();int xx=x;
        for(String word:text.split(" ")){
            int ww=fm.stringWidth(word);g.drawString(word,xx,y);
            int left=xx*1000/im.getWidth(),top=Math.max(0,(y-fm.getAscent())*1000/im.getHeight()),right=Math.min(1000,(xx+ww)*1000/im.getWidth()),bottom=Math.min(1000,(y+fm.getDescent())*1000/im.getHeight());
            tokens.add(new OcrNativeMultimodalModel.Token(tokens.size(),left,top,right,bottom,word));labels.add(label);xx+=ww+fm.charWidth(' ');
        }
        return xx;
    }
    static List<Case> semanticData(){
        List<Case> cases=new ArrayList<>();Random rng=new Random(55541);
        // 6 fit template families and 2 held-out families, disjoint documents.
        // Held-out uses a familiar alias group but unseen typography/position combinations.
        for(int family=0;family<8;family++)for(int i=0;i<50;i++){
            var s=semantic(rng,family);for(int j=0;j<s.tokens.size();j++){
                cases.add(new Case(family<6?"train":"test","semantic-"+family+"-"+i,s.labels.get(j),OcrNativeMultimodalModel.features(s.image,s.tokens,j)));
            }s.image.flush();
        }
        return cases;
    }
    static OcrLinearModel train(String schema,List<Case> cases,int iterations,Path output)throws Exception{
        var fit=cases.stream().filter(c->c.split.equals("train")).map(c->new OcrLinearModel.Sample(c.label,c.features)).toList();
        var model=OcrLinearModel.train(schema,fit,iterations,29);model.save(output);
        return OcrLinearModel.load(output,schema,fit.get(0).features().length);
    }
    static void evaluate(String name,OcrLinearModel model,List<Case> cases,double minimum,double margin){
        var counts=new TreeMap<String,int[]>();int all=0,accepted=0,correct=0;
        for(Case c:cases)if(c.split.equals("test")){
            var p=model.predict(c.features);boolean accept=p.score()>=minimum&&p.margin()>=margin;
            all++;if(accept)accepted++;if(accept&&p.label().equals(c.label))correct++;
            String key=c.label;int[] a=counts.computeIfAbsent(key,k->new int[4]);a[0]++;if(accept)a[1]++;if(accept&&p.label().equals(key))a[2]++;
            if(accept&&!p.label().equals(key))counts.computeIfAbsent(p.label(),k->new int[4])[3]++;
        }
        System.out.printf(Locale.ROOT,"%s total=%d covered=%d correct=%d accuracy=%.4f accepted_precision=%.4f%n",name,all,accepted,correct,(double)correct/all,(double)correct/Math.max(1,accepted));
        counts.forEach((k,a)->System.out.printf(Locale.ROOT,"%s\t%s expected=%d accepted=%d correct=%d false_positive=%d%n",name,k,a[0],a[1],a[2],a[3]));
    }
    public static void main(String[] args)throws Exception{
        Path source=Path.of(args[0]),out=Path.of(args[1]);Files.createDirectories(out);
        var regions=regionData(source);var r=train(OcrLearnedRegionClassifier.SCHEMA,regions,80,out.resolve("region.tsv"));
        evaluate("routing_all",r,regions,.65,.15);evaluate("routing_real",r,regions.stream().filter(c->!c.family.startsWith("synthetic-")).toList(),.65,.15);
        evaluate("routing_synthetic",r,regions.stream().filter(c->c.family.startsWith("synthetic-")).toList(),.65,.15);
        var semantic=semanticData();var s=train(OcrNativeMultimodalModel.SCHEMA,semantic,55,out.resolve("semantic.tsv"));
        evaluate("semantic_token",s,semantic,.8,.2);
        System.out.println("source train/test crops="+regions.stream().filter(c->c.split.equals("train")).count()+"/"+regions.stream().filter(c->c.split.equals("test")).count()+" semantic train/holdout documents=300/100");
    }
}
