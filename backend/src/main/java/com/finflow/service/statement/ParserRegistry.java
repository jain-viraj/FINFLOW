package com.finflow.service.statement;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import jakarta.annotation.PreDestroy;

@Service
public class ParserRegistry {
    private final List<StatementParser> parsers;
    private final ExecutorService workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), new ThreadPoolExecutor.AbortPolicy());
    public ParserRegistry(List<StatementParser> parsers) { this.parsers = parsers; }
    public StatementParser.ParseResult parse(MultipartFile file) {
        if (file.isEmpty()) throw new StatementParseException("EMPTY_FILE", "Select a nonempty statement.");
        if (file.getSize() > 25L * 1024 * 1024) throw new StatementParseException("FILE_TOO_LARGE", "Statement exceeds 25 MB.");
        Future<StatementParser.ParseResult> task;
        try {
            byte[] data = file.getBytes();
            String name = Objects.toString(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
            task = workers.submit(() -> {
                String mime = new Tika().detect(data);
                StatementParser.FileType type;
                if (name.endsWith(".csv") && (mime.equals("text/plain") || mime.equals("text/csv"))) type = StatementParser.FileType.CSV;
                else if (name.endsWith(".pdf") && mime.equals("application/pdf")) type = StatementParser.FileType.PDF;
                else if (name.endsWith(".xlsx") && (mime.equals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                        || (mime.equals("application/x-tika-ooxml") && spreadsheetPackage(data)))) type = StatementParser.FileType.XLSX;
                else if (name.endsWith(".xls") && (mime.equals("application/vnd.ms-excel") || mime.equals("application/x-tika-msoffice"))) type = StatementParser.FileType.XLS;
                else throw new StatementParseException("UNSUPPORTED_TYPE", "Choose CSV, XLSX, XLS or PDF with a matching file type.");
                var layout = new StatementParser.StatementLayout("generic");
                return parsers.stream().filter(p -> p.supports(type, layout)).findFirst().orElseThrow()
                    .parse(new ByteArrayInputStream(data), new StatementParser.ParseContext(10000, 100));
            });
        } catch (IOException invalid) { throw new StatementParseException("UNKNOWN_LAYOUT", "Could not read upload."); }
        catch (RejectedExecutionException busy) { throw new StatementParseException("IMPORT_BUSY", "Please try again shortly."); }
        try { return task.get(30, TimeUnit.SECONDS); }
        catch (TimeoutException timeout) { task.cancel(true); throw new StatementParseException("PARSE_TIMEOUT", "Parsing took too long."); }
        catch (InterruptedException cancelled) { task.cancel(true); Thread.currentThread().interrupt(); throw new StatementParseException("PARSE_TIMEOUT", "Parsing interrupted."); }
        catch (ExecutionException failed) {
            if (failed.getCause() instanceof StatementParseException problem) throw problem;
            throw new StatementParseException("UNKNOWN_LAYOUT", "Could not read statement.");
        }
    }
    private boolean spreadsheetPackage(byte[] data) {
        // Inspect the ZIP central directory through POI. Its decompression safeguards stay enabled.
        try (var pkg = org.apache.poi.openxml4j.opc.OPCPackage.open(new ByteArrayInputStream(data))) {
            return pkg.getPartsByContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml").size() == 1;
        } catch (Exception invalid) { return false; }
    }
    @PreDestroy public void close() { workers.shutdownNow(); }
}
