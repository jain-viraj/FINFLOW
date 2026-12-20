package com.finflow.service.statement;

import java.io.InputStream;
import java.util.List;

public interface StatementParser {
    enum FileType { CSV, XLSX, XLS, PDF }
    record StatementLayout(String bank) {}
    record ParseContext(int maxRows, int maxPages) {}
    record ParseResult(List<List<String>> rows, List<String> warnings) {}

    boolean supports(FileType type, StatementLayout layout);
    ParseResult parse(InputStream in, ParseContext context) throws StatementParseException;
}
