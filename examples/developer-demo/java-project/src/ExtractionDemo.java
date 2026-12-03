import com.extractpdf4j.helpers.Table;
import com.extractpdf4j.parsers.BaseParser;
import com.extractpdf4j.parsers.StreamParser;
import com.extractpdf4j.parsers.LatticeParser;
import com.extractpdf4j.parsers.OcrStreamParser;
import java.util.List;

/** Synthetic documents; inspect output before downstream use. */
public class ExtractionDemo {
    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "STREAM";
        String pdf = "../app/samples/" + switch (mode) {
            case "LATTICE" -> "invoice.pdf";
            case "OCRSTREAM" -> "scanned.pdf";
            default -> "statement.pdf";
        };

        // Select a strategy that matches the document.
        BaseParser parser = switch (mode) {
            case "STREAM" -> new StreamParser(pdf);
            case "LATTICE" -> new LatticeParser(pdf);
            case "OCRSTREAM" -> new OcrStreamParser(pdf);
            default -> throw new IllegalArgumentException(mode);
        };

        // Extract every page, then inspect the actual rows.
        List<Table> tables = parser.pages("all").parse();
        System.out.printf("%s: %d table(s)%n", mode, tables.size());
        for (int i = 0; i < tables.size(); i++) {
            Table table = tables.get(i);
            System.out.printf("Table %d: %d rows, %d columns%n",
                    i + 1, table.nrows(), table.ncols());
            System.out.println(table.toCSV(','));
        }
    }
}
