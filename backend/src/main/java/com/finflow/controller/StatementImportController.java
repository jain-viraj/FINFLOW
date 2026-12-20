package com.finflow.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.dto.TransactionDtos.ImportBatch;
import com.finflow.dto.TransactionDtos.ImportResult;
import com.finflow.service.TransactionImportService;
import com.finflow.service.statement.*;
import java.util.*;
import java.security.MessageDigest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
public class StatementImportController {
    private final ParserRegistry registry;
    private final TransactionImportService imports;
    private final JdbcTemplate database;
    private final ObjectMapper json;

    public StatementImportController(ParserRegistry registry, TransactionImportService imports, JdbcTemplate database, ObjectMapper json) {
        this.registry = registry; this.imports=imports; this.database=database; this.json=json;
    }
    private long owner(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }

    public record Preview(String importId, List<List<String>> rows, List<String> warnings) {}
    @PostMapping(consumes = "multipart/form-data")
    public Preview upload(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) throws Exception {
        var parsed=registry.parse(file);
        String id=UUID.randomUUID().toString();
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.getBytes()));
        String name=Objects.toString(file.getOriginalFilename(),"");
        String format=name.substring(name.lastIndexOf('.')+1).toUpperCase(Locale.ROOT);
        var preview=new Preview(id,parsed.rows(),parsed.warnings());
        database.update("DELETE FROM statement_previews WHERE user_id=? AND confirmed_at IS NULL AND created_at < CURRENT_TIMESTAMP - INTERVAL 1 DAY",owner(jwt));
        database.update("INSERT INTO statement_previews(id,user_id,file_hash,source_format,rows_json) VALUES(?,?,?,?,?)",id,owner(jwt),hash,format,json.writeValueAsString(preview));
        return preview;
    }
    @GetMapping("/{id}/preview")
    public Preview preview(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) throws Exception {
        var rows=database.queryForList("SELECT rows_json FROM statement_previews WHERE id=? AND user_id=? AND confirmed_at IS NULL",String.class,id,owner(jwt));
        if(rows.isEmpty())throw new StatementParseException("IMPORT_NOT_FOUND","This preview is no longer available.");
        return json.readValue(rows.getFirst(),Preview.class);
    }
    @PostMapping("/{id}/confirm")
    @Transactional
    public ImportResult confirm(@AuthenticationPrincipal Jwt jwt,@PathVariable String id,@Valid @RequestBody ImportBatch batch) throws Exception {
        long owner=owner(jwt);
        var stored=database.queryForList("SELECT source_format,rows_json FROM statement_previews WHERE id=? AND user_id=? AND confirmed_at IS NULL FOR UPDATE",id,owner);
        if(stored.isEmpty())throw new StatementParseException("IMPORT_NOT_FOUND","This preview is no longer available.");
        String format=(String)stored.getFirst().get("source_format");
        if("PDF".equals(format)){
            var original=json.readValue(stored.getFirst().get("rows_json").toString(),Preview.class);
            if(original.rows().size()-1!=batch.rows().size())throw new StatementParseException("BALANCE_MISMATCH","Confirm all validated PDF transactions.");
            for(int i=0;i<batch.rows().size();i++){
                var row=original.rows().get(i+1);
                var input=batch.rows().get(i);
                String debit=row.get(4).replace(",","").strip();
                String credit=row.get(5).replace(",","").strip();
                boolean expense=!debit.isEmpty()&&!debit.equals("-")&&new java.math.BigDecimal(debit).signum()>0;
                var amount=new java.math.BigDecimal(expense?debit:credit);
                if(amount.compareTo(input.amount())!=0||expense!=(input.type()==com.finflow.enums.TransactionType.EXPENSE)
                        || !row.get(3).strip().equals(input.description().strip()))
                    throw new StatementParseException("BALANCE_MISMATCH","PDF amount or direction changed on row "+(i+1)+".");
            }
        }
        int locked=database.update("UPDATE statement_previews SET confirmed_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND confirmed_at IS NULL",id,owner);
        if(locked!=1)throw new StatementParseException("IMPORT_NOT_FOUND","This preview is no longer available.");
        var result=imports.importRows(owner,batch.rows(),format,batch.paymentMatches());
        database.update("UPDATE statement_previews SET rows_json=JSON_OBJECT(), batch_id=(SELECT MAX(id) FROM import_batches WHERE user_id=?) WHERE id=? AND user_id=?",owner,id,owner);
        return result;
    }
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> discard(@AuthenticationPrincipal Jwt jwt,@PathVariable String id) {
        long owner=owner(jwt);
        var records=database.queryForList("SELECT batch_id FROM statement_previews WHERE id=? AND user_id=? FOR UPDATE",id,owner);
        if(!records.isEmpty()&&records.getFirst().get("batch_id") instanceof Number batch){
            long batchId=batch.longValue();
            Integer linked=database.queryForObject("SELECT COUNT(*) FROM imported_transaction_keys k JOIN payment_occurrences o ON o.transaction_id=k.transaction_id WHERE k.user_id=? AND k.batch_id=?",Integer.class,owner,batchId);
            if(linked!=null&&linked>0) throw new StatementParseException("LINKED_PAYMENT","This import contains reconciled tracked payments and cannot be discarded as a batch.");
            database.update("DELETE FROM financial_transactions WHERE user_id=? AND id IN (SELECT transaction_id FROM imported_transaction_keys WHERE user_id=? AND batch_id=?)",owner,owner,batchId);
            database.update("DELETE FROM transaction_csv_imports WHERE user_id=? AND batch_hash=(SELECT batch_hash FROM import_batches WHERE id=? AND user_id=?)",owner,batchId,owner);
            database.update("DELETE FROM import_batches WHERE id=? AND user_id=?",batchId,owner);
        }
        database.update("DELETE FROM statement_previews WHERE id=? AND user_id=?",id,owner);
        return ResponseEntity.noContent().build();
    }
    @ExceptionHandler(StatementParseException.class)
    public ResponseEntity<Map<String,String>> error(StatementParseException exception) {
        return ResponseEntity.badRequest().body(Map.of("code",exception.code(),"message", exception.getMessage()));
    }
}
