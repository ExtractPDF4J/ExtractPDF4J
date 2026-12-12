package com.extractpdf4j.cli;

import com.extractpdf4j.helpers.Table;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/** Writes extracted cells as text in one worksheet per table. */
final class XlsxExporter {
    private XlsxExporter() {
    }

    static void write(List<Table> tables, Path out) throws IOException {
        Path destination = out.toAbsolutePath();
        Path temporary = Files.createTempFile(destination.getParent(), ".extractpdf4j-", ".xlsx");
        try {
            try (SXSSFWorkbook workbook = new SXSSFWorkbook();
                    OutputStream stream = Files.newOutputStream(temporary)) {
                workbook.setCompressTempFiles(true);
                for (int tableIndex = 0; tableIndex < tables.size(); tableIndex++) {
                    Table table = tables.get(tableIndex);
                    Sheet sheet = workbook.createSheet("Table " + (tableIndex + 1));
                    for (int rowIndex = 0; rowIndex < table.nrows(); rowIndex++) {
                        Row row = sheet.createRow(rowIndex);
                        for (int column = 0; column < table.ncols(); column++) {
                            String text = table.cell(rowIndex, column);
                            row.createCell(column, CellType.STRING).setCellValue(text == null ? "" : text);
                        }
                    }
                }
                workbook.write(stream);
            }
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
