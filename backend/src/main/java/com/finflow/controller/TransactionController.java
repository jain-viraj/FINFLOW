package com.finflow.controller;

import com.finflow.dto.TransactionDtos.*;
import com.finflow.service.TransactionService;
import com.finflow.service.TransactionImportService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transactions")
@SecurityRequirement(name = "bearerAuth")
public class TransactionController {
    private final TransactionService transactions;

    private final TransactionImportService imports;

    public TransactionController(TransactionService transactions, TransactionImportService imports) {
        this.transactions = transactions;
        this.imports = imports;
    }

    @GetMapping("/categories")
    public List<CategoryOption> categories() {
        return transactions.categories();
    }

    @GetMapping
    public Results list(@AuthenticationPrincipal Jwt jwt, @Valid @ModelAttribute Search filter) {
        return transactions.search(Long.parseLong(jwt.getSubject()), filter);
    }

    @GetMapping("/{id}")
    public Entry get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return transactions.get(Long.parseLong(jwt.getSubject()), id);
    }

    @PostMapping
    public ResponseEntity<Entry> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        Entry saved = transactions.create(Long.parseLong(jwt.getSubject()), input);
        return ResponseEntity.created(URI.create("/api/transactions/" + saved.id())).body(saved);
    }

    @PostMapping("/import")
    public ImportResult importCsv(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ImportBatch batch) {
        return imports.importRows(Long.parseLong(jwt.getSubject()), batch.rows(),"CSV",batch.paymentMatches());
    }

    @PostMapping("/import/preview")
    public List<com.finflow.service.CategorizationService.Decision> preview(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ImportBatch batch) {
        return imports.preview(Long.parseLong(jwt.getSubject()), batch.rows());
    }

    @PostMapping("/{id}/category-rule")
    public java.util.Map<String,Integer> learn(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
            @RequestBody LearnedRule input) {
        return java.util.Map.of("updated", transactions.learnCategory(Long.parseLong(jwt.getSubject()), id, input.applyToExisting()));
    }

    @PostMapping("/recategorize")
    public java.util.Map<String,Integer> recategorize(@AuthenticationPrincipal Jwt jwt) {
        return java.util.Map.of("updated", transactions.recategorizeMiscellaneous(Long.parseLong(jwt.getSubject())));
    }

    @PutMapping("/{id}")
    public Entry update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody Input input) {
        return transactions.update(Long.parseLong(jwt.getSubject()), id, input);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        transactions.delete(Long.parseLong(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }
}
