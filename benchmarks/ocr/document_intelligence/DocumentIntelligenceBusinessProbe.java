import com.extractpdf4j.parsers.IntelligentOcrParser;
import com.extractpdf4j.intelligence.DocumentIntelligenceJson;
import java.nio.file.*;
/** Same parser configuration as the Phase 4 probe; no corpus-specific settings. */
public final class DocumentIntelligenceBusinessProbe {
    public static void main(String[] args) throws Exception{
        if(args.length!=2)throw new IllegalArgumentException("Input PDF and business JSON output required");
        var doc=new IntelligentOcrParser(args[0]).dpi(150).advancedLayoutReconstruction(true).parseDocument();
        Files.writeString(Path.of(args[1]),DocumentIntelligenceJson.export(doc.businessIntelligence()));
    }
}
