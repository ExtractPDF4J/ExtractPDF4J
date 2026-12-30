import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;
import java.nio.file.*;
/** Phase 4 opt-in projection; input and OCR settings match Phase 3 probe. */
public final class DocumentIntelligenceSemanticProbe {
    public static void main(String[] args) throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("Input, legacy output, semantic output required");
        var doc=new IntelligentOcrParser(args[0]).dpi(150).advancedLayoutReconstruction(true).parseDocument();
        Files.writeString(Path.of(args[1]),OcrDocumentJson.export(doc));
        Files.writeString(Path.of(args[2]),DocumentIntelligenceJson.export(doc.semanticIntelligence()));
    }
}
