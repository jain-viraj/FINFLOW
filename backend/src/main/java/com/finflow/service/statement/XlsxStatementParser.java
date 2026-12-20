package com.finflow.service.statement;

import java.io.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Component;

@Component
public class XlsxStatementParser implements StatementParser {
    public boolean supports(FileType type, StatementLayout layout) { return type == FileType.XLSX || type == FileType.XLS; }
    public ParseResult parse(InputStream in, ParseContext context) {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            var rows = new ArrayList<List<String>>();
            var formatter = new DataFormatter(Locale.ENGLISH);
            formatter.setUseCachedValuesForFormulaCells(true);
            for (Sheet sheet : workbook) {
                if (sheet.getPhysicalNumberOfRows() == 0) continue;
                if (!rows.isEmpty()) throw new StatementParseException("UNKNOWN_LAYOUT", "Upload a workbook with one populated sheet.");
                for (Row row : sheet) {
                    if (rows.size() >= context.maxRows()) throw new StatementParseException("FILE_TOO_LARGE", "Too many spreadsheet rows.");
                    if (row.getLastCellNum() > 100) throw new StatementParseException("UNKNOWN_LAYOUT", "Too many spreadsheet columns.");
                    var values = new ArrayList<String>();
                    for (int i=0; i<row.getLastCellNum(); i++) {
                        Cell cell = row.getCell(i);
                        if (cell != null && cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.ERROR)
                            throw new StatementParseException("UNKNOWN_LAYOUT", "A formula has no usable cached value.");
                        if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell))
                            values.add(cell.getLocalDateTimeCellValue().toLocalDate().toString());
                        else values.add(cell == null ? "" : formatter.formatCellValue(cell));
                    }
                    rows.add(values);
                }
            }
            if (rows.isEmpty()) throw new StatementParseException("EMPTY_FILE", "The workbook is empty.");
            int width = rows.stream().mapToInt(List::size).max().orElse(0);
            rows.forEach(row -> { while (row.size() < width) row.add(""); });
            return new ParseResult(rows, List.of());
        } catch (IOException | org.apache.poi.EncryptedDocumentException invalid) {
            throw new StatementParseException("UNKNOWN_LAYOUT", "Could not open the workbook. Remove password protection if present.");
        }
    }
}
