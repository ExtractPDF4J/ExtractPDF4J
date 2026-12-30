import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;
import java.nio.file.Files;
import java.nio.file.Path;

/** Development-only advanced spatial/layout dual export; same OCR and DPI. */
public final class DocumentIntelligenceSpatialProbe {
    public static void main(String[] args) throws Exception {
        if(args.length!=3)throw new IllegalArgumentException("Input, legacy output, strict output required");
        var doc=new IntelligentOcrParser(args[0]).dpi(150).advancedLayoutReconstruction(true).parseDocument();
        Files.writeString(Path.of(args[1]),OcrDocumentJson.export(doc));
        Files.writeString(Path.of(args[2]),DocumentIntelligenceJson.export(doc.intelligence()));
    }
}
