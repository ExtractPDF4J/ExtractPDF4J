import com.extractpdf4j.ocr.*;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import javax.imageio.ImageIO;
import java.nio.file.*;
/** Run actual unified parser on original page images. Outputs raw evidence for local scoring. */
public class IntelligentModelBenchmark {
    public static void main(String[] args)throws Exception{
        if(args.length!=4)throw new IllegalArgumentException("image dpi geometric|neural output");
        var image=ImageIO.read(Path.of(args[0]).toFile());
        var parser=new IntelligentOcrParser().ocrEngine(new TesseractOcrEngine()).psm(3)
            .pageRecovery(false).visualArtifacts(false);
        if(args[2].equals("neural"))parser.layoutEngine(NeuralLayoutEngine.configured());
        else if(!args[2].equals("geometric"))throw new IllegalArgumentException("Unknown arm");
        var document=parser.parseDocument(image,Double.parseDouble(args[1]));
        Files.writeString(Path.of(args[3]),OcrDocumentJson.export(document));
    }
}
