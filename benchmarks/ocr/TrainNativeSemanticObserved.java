import com.extractpdf4j.ocr.*;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.nio.file.*;
import java.util.*;
/** Train on actual OCR observations from original synthetic pages; only exact
 * source-box and text-aligned tokens receive their known annotation.
 */
public class TrainNativeSemanticObserved {
    public static void main(String[] args)throws Exception{
        Path output=Path.of(args[0]);int n=Integer.parseInt(args[1]);if(n<6||n>120)throw new IllegalArgumentException("Page budget");
        var samples=new ArrayList<OcrLinearModel.Sample>();var oracle=LearnedModelBenchmark.semanticData();
        oracle.stream().filter(c->c.split().equals("train")).forEach(c->samples.add(new OcrLinearModel.Sample(c.label(),c.features())));
        Random random=new Random(666332);int aligned=0,seen=0;
        for(int i=0;i<n;i++){
            var fixture=LearnedModelBenchmark.semantic(random,i%6);
            var d=new IntelligentOcrParser().ocrEngine(new TesseractOcrEngine()).psm(6).pageRecovery(false).visualArtifacts(false).parseDocument(fixture.image(),150).pages().get(0);
            var ev=d.evidence();LinkedHashSet<Integer> order=new LinkedHashSet<>();ev.layout().blocks().stream().sorted(Comparator.comparingInt(OcrLayout.Block::readingOrder)).forEach(b->order.addAll(b.tokenIndices()));
            for(int j=0;j<ev.fields().size();j++)order.add(j);
            List<OcrNativeMultimodalModel.Token> obs=new ArrayList<>();
            for(int j:order){var f=ev.fields().get(j);var b=f.sourceBox();if(!f.rawText().isBlank()&&f.rawText().length()<=256)obs.add(new OcrNativeMultimodalModel.Token(j,norm(b.x(),fixture.image().getWidth()),norm(b.y(),fixture.image().getHeight()),norm(b.x()+b.width(),fixture.image().getWidth()),norm(b.y()+b.height(),fixture.image().getHeight()),f.rawText()));}
            for(int k=0;k<obs.size();k++){
                seen++;var token=obs.get(k);int match=-1;double best=0;
                for(int j=0;j<fixture.tokens().size();j++){var t=fixture.tokens().get(j);double iou=iou(token,t);if(iou>best&&t.text().equals(token.text())){best=iou;match=j;}}
                if(match>=0&&best>=.25){aligned++;double[] features=OcrNativeMultimodalModel.features(fixture.image(),obs,k);
                    // Emphasize observed OCR context without hallucinating
                    // recognition errors as gold semantic values.
                    for(int repeat=0;repeat<3;repeat++)samples.add(new OcrLinearModel.Sample(fixture.labels().get(match),features));}
            }fixture.image().flush();
            System.out.println("fit OCR page "+(i+1)+" aligned="+aligned+"/"+seen);
        }
        var m=OcrLinearModel.train(OcrNativeMultimodalModel.SCHEMA,samples,35,29);m.save(output);System.out.println("training_samples="+samples.size()+" aligned="+aligned+"/"+seen);
    }
    static int norm(double points,int dimension){return (int)Math.round(Math.max(0,Math.min(1000,points*150/72*1000/dimension)));}
    static double iou(OcrNativeMultimodalModel.Token a,OcrNativeMultimodalModel.Token b){double intersection=Math.max(0,Math.min(a.right(),b.right())-Math.max(a.x(),b.x()))*Math.max(0,Math.min(a.bottom(),b.bottom())-Math.max(a.y(),b.y()));double union=(a.right()-a.x())*(a.bottom()-a.y())+(b.right()-b.x())*(b.bottom()-b.y())-intersection;return union>0?intersection/union:0;}
}
