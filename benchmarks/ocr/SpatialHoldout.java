import com.extractpdf4j.ocr.OcrDocumentJson;
import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.nio.file.*;

/** Run fresh synthetic cases through the default document parser. */
public class SpatialHoldout {
    public static void main(String[] args)throws Exception {
        Path output=Files.createDirectories(Path.of(args[0]));
        for(int i=1;i<args.length;i++){
            Path input=Path.of(args[i]);
            var doc=new IntelligentOcrParser(input.toString()).dpi(150).parseDocument();
            Files.writeString(output.resolve(input.getFileName()+".json"),OcrDocumentJson.export(doc));
        }
    }
}
