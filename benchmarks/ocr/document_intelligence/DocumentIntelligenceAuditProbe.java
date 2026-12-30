import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;
import java.nio.file.Files;
import java.nio.file.Path;

/** Development-only dual export of a single OCR pass, to detect legacy regressions. */
public final class DocumentIntelligenceAuditProbe {
    public static void main(String[] args) throws Exception {
        if(args.length!=3)throw new IllegalArgumentException("Input, legacy output, strict output required");
        var doc=new IntelligentOcrParser(args[0]).dpi(150).parseDocument();
        Files.writeString(Path.of(args[1]),OcrDocumentJson.export(doc));
        Files.writeString(Path.of(args[2]),DocumentIntelligenceJson.export(doc.intelligence()));
    }
}
