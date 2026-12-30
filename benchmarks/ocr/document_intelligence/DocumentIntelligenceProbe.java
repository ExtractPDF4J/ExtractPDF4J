import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.ocr.OcrDocumentJson;
import java.nio.file.Files;
import java.nio.file.Path;

/** Benchmark adapter only. Default unified OCR core; identical parameters for every revision. */
public final class DocumentIntelligenceProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Input and output paths required");
        var document = new IntelligentOcrParser(args[0]).dpi(150).parseDocument();
        Files.writeString(Path.of(args[1]), OcrDocumentJson.export(document));
    }
}
