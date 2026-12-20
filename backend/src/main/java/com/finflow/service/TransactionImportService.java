package com.finflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.dto.TransactionDtos.Input;
import com.finflow.dto.TransactionDtos.ImportResult;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.CategoryRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionImportService {
    private final TransactionService transactions;
    private final JdbcTemplate database;
    private final ObjectMapper json;
    private final AuthStore accounts;
    private final CategorizationService categorization;
    private final CategoryRepository categories;
    private final PaymentService payments;

    public TransactionImportService(TransactionService transactions, JdbcTemplate database, ObjectMapper json,
            AuthStore accounts, CategorizationService categorization, CategoryRepository categories,PaymentService payments) {
        this.transactions = transactions;
        this.database = database;
        this.json = json;
        this.accounts = accounts;
        this.categorization = categorization;
        this.categories = categories;
        this.payments=payments;
    }

    public List<CategorizationService.Decision> preview(long owner, List<Input> rows) {
        validateCategories(rows);
        payments.process(owner);
        var decisions=categorization.categorize(owner,rows);
        var result=new java.util.ArrayList<CategorizationService.Decision>();
        for(int index=0;index<rows.size();index++) {
            var row=rows.get(index); var d=decisions.get(index); var matches=payments.matches(owner,row);
            boolean mandate=mandate(row);
            String category=!matches.isEmpty()&&matches.getFirst().confident()?matches.getFirst().category():mandate&&d.category().equals("OTHER")?"AUTOPAY":d.category();
            result.add(new CategorizationService.Decision(category,d.source(),d.confidence(),d.matchedRule(),d.cleanedMerchant(),d.classification(),
                    d.needsReview()||(!matches.isEmpty()&&!matches.getFirst().confident()),matches,mandate&&matches.isEmpty()));
        }
        return result;
    }

    private boolean mandate(Input row) { return row.type()==com.finflow.enums.TransactionType.EXPENSE && row.description().toLowerCase(java.util.Locale.ROOT).matches("(?s).*\\b(emi|nach|ecs|mandate|autopay|auto[ -]pay|si)\\b.*"); }

    private void validateCategories(List<Input> rows) {
        if (rows.stream().map(Input::category).distinct().anyMatch(code -> !categories.existsById(code)))
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid transaction category.");
    }

    @Transactional
    public ImportResult importRows(long owner, List<Input> rows) {
        return importRows(owner, rows, "CSV",java.util.Map.of());
    }

    @Transactional
    public ImportResult importRows(long owner, List<Input> rows, String format) {
        return importRows(owner,rows,format,java.util.Map.of());
    }

    @Transactional
    public ImportResult importRows(long owner,List<Input> rows,String format,java.util.Map<Integer,Long> selected) {
        accounts.lockAccount(owner);
        validateCategories(rows);
        payments.process(owner);
        if(selected.keySet().stream().anyMatch(index->index<0||index>=rows.size())) throw new AuthException(HttpStatus.BAD_REQUEST,"Invalid payment match row.");
        try {
            database.update("INSERT INTO transaction_csv_imports (user_id, batch_hash) VALUES (?, ?)",
                    owner, fingerprint(rows));
        } catch (DuplicateKeyException exception) {
            throw new AuthException(HttpStatus.CONFLICT, "This batch has already been imported.");
        }

        database.update("INSERT INTO import_batches (user_id, batch_hash, source_format) VALUES (?, ?, ?)", owner, fingerprint(rows), format);
        Long batchId = database.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        var decisions = categorization.categorize(owner, rows);
        int count = 0, miscellaneous = 0;
        for (int index = 0; index < rows.size(); index++) {
            Input row = rows.get(index);
            String key = rowFingerprint(row);
            Integer duplicate = database.queryForObject(
                    "SELECT COUNT(*) FROM imported_transaction_keys WHERE user_id=? AND row_hash=?",
                    Integer.class, owner, key);
            if (duplicate != null && duplicate > 0) continue;
            var decision = decisions.get(index);
            var candidates=payments.matches(owner,row);
            Long choice=selected.get(index);
            com.finflow.dto.PaymentDtos.Match match=null;
            if(choice!=null&&choice>0) match=candidates.stream().filter(c->c.occurrenceId()==choice).findFirst().orElseThrow(()->new AuthException(HttpStatus.CONFLICT,"Payment match changed; refresh the preview."));
            else if(choice==null&&!candidates.isEmpty()) {
                if(candidates.getFirst().confident()) match=candidates.getFirst();
                else throw new AuthException(HttpStatus.CONFLICT,"PAYMENT_MATCH_CONFIRMATION_REQUIRED","Confirm possible recurring-payment matches in the import preview.");
            }
            long transactionId;
            String category;
            if(match!=null){transactionId=payments.linkImport(owner,row,match);category=match.category();}
            else {
                if(mandate(row)&&decision.category().equals("OTHER")) decision=new CategorizationService.Decision("AUTOPAY","SYSTEM_RULE",java.math.BigDecimal.ONE,null,decision.cleanedMerchant(),"NORMAL",true);
                transactionId=transactions.createImported(owner,row,decision).id(); category=decision.category();
            }
            database.update("INSERT INTO imported_transaction_keys(user_id,row_hash,transaction_id,batch_id) VALUES (?,?,?,?)",
                    owner, key, transactionId, batchId);
            count++;
            if ("OTHER".equals(category)) miscellaneous++;
        }
        database.update("UPDATE import_batches SET imported_count=? WHERE id=? AND user_id=?", count, batchId, owner);
        return new ImportResult(count, count - miscellaneous, miscellaneous, rows.size() - count);
    }

    private String rowFingerprint(Input row) {
        String reference = row.notes() == null ? "" : row.notes().strip().replaceAll("\\s+", "").toLowerCase(java.util.Locale.ROOT);
        String description = row.description().strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
        String identity = reference.isBlank() ? description : reference;
        try {
            byte[] content = json.writeValueAsBytes(List.of(row.transactionDate().toString(), row.amount().stripTrailingZeros().toPlainString(),
                    row.type().name(), identity));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Could not identify the transaction row.", exception);
        }
    }

    private String fingerprint(List<Input> rows) {
        try {
            byte[] content = json.writeValueAsBytes(rows.stream().map(this::rowFingerprint).sorted().toList());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Could not identify the transaction import batch.", exception);
        }
    }
}
