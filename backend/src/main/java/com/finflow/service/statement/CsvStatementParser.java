package com.finflow.service.statement;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.apache.commons.csv.CSVFormat;
import org.springframework.stereotype.Component;

@Component
public class CsvStatementParser implements StatementParser {
    public boolean supports(FileType type, StatementLayout layout) { return type == FileType.CSV; }
    public ParseResult parse(InputStream in, ParseContext context) {
        try {
            byte[] bytes = in.readAllBytes();
            var charset = bytes.length >= 2 && bytes[0] == (byte)255 && bytes[1] == (byte)254 ? StandardCharsets.UTF_16LE :
                bytes.length >= 2 && bytes[0] == (byte)254 && bytes[1] == (byte)255 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8;
            String text = charset.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().replaceFirst("^\\uFEFF", "");
            if (text.isBlank()) throw new StatementParseException("EMPTY_FILE", "The statement is empty.");
            if (text.indexOf(0) >= 0) throw new StatementParseException("UNSUPPORTED_TYPE", "Unsupported CSV encoding.");
            List<List<String>> best = List.of();
            int bestScore = -1;
            for (char delimiter : new char[]{',', ';', '\t', '|'}) {
                List<List<String>> rows = new ArrayList<>();
                try (var parser = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreEmptyLines(true).setTrim(true).get().parse(new StringReader(text))) {
                    for (var record : parser) {
                        if (rows.size() >= context.maxRows()) throw new StatementParseException("FILE_TOO_LARGE", "Too many statement rows.");
                        rows.add(record.toList());
                    }
                } catch (IOException invalid) { continue; }
                int score = rows.stream().limit(50).mapToInt(row -> row.size()).max().orElse(0);
                if (score > bestScore) { bestScore = score; best = rows; }
            }
            if (best.isEmpty()) throw new StatementParseException("UNKNOWN_LAYOUT", "Could not read CSV columns.");
            return new ParseResult(best, List.of());
        } catch (IOException invalid) { throw new StatementParseException("UNKNOWN_LAYOUT", "Could not read the CSV file."); }
    }
}
