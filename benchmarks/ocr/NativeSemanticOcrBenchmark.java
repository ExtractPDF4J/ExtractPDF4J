import com.extractpdf4j.ocr.*;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.nio.file.*;
import java.util.*;
/** Actual Java OCR on previously unseen fictional pages. Distinct diagnostic
 * from oracle text training; scores exact value with missing fields counted. */
public class NativeSemanticOcrBenchmark {
    public static void main(String[] args)throws Exception{
        var model=OcrNativeMultimodalModel.load(Path.of(args[0]));
        var tagger=new OcrMultimodalTagger(model,model.labelMap());
        int baseCorrect=0,modelCorrect=0,combinedCorrect=0,expected=0,modelFalse=0,pages=0;
        Random random=new Random(args.length>1?Long.parseLong(args[1]):909988);
        for(int family=6;family<8;family++)for(int j=0;j<6;j++){
            var fixture=LearnedModelBenchmark.semantic(random,family);
            Map<String,String> truth=new HashMap<>();
            for(int i=0;i<fixture.labels().size();i++){
                String l=fixture.labels().get(i);if(l.equals("O"))continue;
                truth.merge(l.substring(2),fixture.tokens().get(i).text(),(a,b)->a+" "+b);
            }
            var base=new IntelligentOcrParser().ocrEngine(new TesseractOcrEngine()).psm(6).pageRecovery(false).visualArtifacts(false).parseDocument(fixture.image(),150).pages().get(0);
            var empty=new OcrDocument.Page(base.number(),base.classification(),base.text(),List.of(),List.of(),base.evidence());
            var only=tagger.suggest(fixture.image(),150,empty);var combined=tagger.suggest(fixture.image(),150,base);
            for(var e:truth.entrySet()){
                expected++;if(match(base,e))baseCorrect++;if(match(only,e))modelCorrect++;if(match(combined,e))combinedCorrect++;
            }
            for(var field:only.fields())if(!Objects.equals(truth.get(field.key()),field.value()))modelFalse++;
            pages++;fixture.image().flush();
        }
        System.out.printf("pages=%d expected=%d base_exact=%d model_only_exact=%d combined_exact=%d model_only_false_fields=%d%n",pages,expected,baseCorrect,modelCorrect,combinedCorrect,modelFalse);
    }
    static boolean match(OcrDocument.Page page,Map.Entry<String,String> expected){
        return page.fields().stream().anyMatch(f->f.key().equals(expected.getKey())&&f.value().equals(expected.getValue()));
    }
}
