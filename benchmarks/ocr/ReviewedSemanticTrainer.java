import com.extractpdf4j.ocr.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import javax.imageio.ImageIO;
/** Offline candidate training from hash-bound, explicitly reviewed token labels.
 * Input format is emitted by prepare_review_training.py; does not promote models.
 */
public class ReviewedSemanticTrainer {
    record Example(String label,double[] features){}
    static Path checked(String path,String hash)throws Exception{
        Path p=Path.of(path);if(!hash.matches("[a-f0-9]{64}")||Files.size(p)>100_000_000)throw new IllegalArgumentException("Input budget/hash");
        byte[] actual;try(var in=Files.newInputStream(p)){var md=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)md.update(buffer,0,n);actual=md.digest();}
        if(!HexFormat.of().formatHex(actual).equals(hash))throw new IllegalArgumentException("Input hash mismatch");return p;
    }
    public static void main(String[] a)throws Exception{
        if(a.length!=2||Files.exists(Path.of(a[1])))throw new IllegalArgumentException("manifest TSV and new candidate path");
        var fit=new ArrayList<OcrLinearModel.Sample>();var holdout=new ArrayList<Example>();var families=new HashMap<String,String>();var sources=new HashMap<String,String>();
        for(String row:Files.readAllLines(Path.of(a[0]))){
            if(row.isBlank())continue;String[] p=row.split("\t",-1);if(p.length!=10||!Set.of("fit","holdout").contains(p[0]))throw new IllegalArgumentException("Invalid manifest row");
            for(var item:List.of(Map.entry(families,p[1]),Map.entry(sources,p[2]),Map.entry(sources,p[5]))){String old=item.getKey().putIfAbsent(item.getValue(),p[0]);if(old!=null&&!old.equals(p[0]))throw new IllegalArgumentException("Split leakage");}
            var imagePath=checked(p[4],p[5]);var tokens=OcrNativeMultimodalModel.parse(Files.readString(checked(p[6],p[7])));var labelPath=checked(p[8],p[9]);
            var image=ImageIO.read(imagePath.toFile());if(image==null||(long)image.getWidth()*image.getHeight()>40_000_000)throw new IllegalArgumentException("Image budget");
            var labels=new HashMap<Integer,String>();for(String line:Files.readAllLines(labelPath)){String[] parts=line.split("\t",-1);if(parts.length!=2||!parts[1].matches("O|[BI]-[a-z][a-z0-9_]{0,60}")||labels.putIfAbsent(Integer.parseInt(parts[0]),parts[1])!=null)throw new IllegalArgumentException("Invalid label");}
            for(int i=0;i<tokens.size();i++){String label=labels.remove(tokens.get(i).index());if(label==null)continue;var f=OcrNativeMultimodalModel.features(image,tokens,i);if(p[0].equals("fit"))fit.add(new OcrLinearModel.Sample(label,f));else holdout.add(new Example(label,f));}
            image.flush();if(!labels.isEmpty()||fit.size()+holdout.size()>100_000)throw new IllegalArgumentException("Unmatched label or sample budget");
        }
        if(fit.isEmpty()||holdout.isEmpty())throw new IllegalArgumentException("Both splits require reviewed examples");
        var model=OcrLinearModel.train(OcrNativeMultimodalModel.SCHEMA,fit,35,29);new OcrNativeMultimodalModel(model);
        int correct=0,accepted=0;for(var e:holdout){var pred=model.predict(e.features());if(pred.score()>=.8&&pred.margin()>=.2){accepted++;if(pred.label().equals(e.label()))correct++;}}
        model.save(Path.of(a[1]));System.out.printf("fit=%d holdout=%d accepted=%d correct=%d (candidate only)%n",fit.size(),holdout.size(),accepted,correct);
    }
}
