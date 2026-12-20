package com.finflow.controller;

import com.finflow.dto.BudgetDtos.*;
import com.finflow.service.BudgetService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/budgets")
@SecurityRequirement(name = "bearerAuth")
public class BudgetController {
    private final BudgetService budgets;
    private final com.finflow.service.PaymentService payments;

    public BudgetController(BudgetService budgets,com.finflow.service.PaymentService payments) {
        this.budgets = budgets;
        this.payments=payments;
    }

    @GetMapping
    public List<Entry> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) YearMonth month) {
        long owner=Long.parseLong(jwt.getSubject()); payments.process(owner); return budgets.list(owner,month);
    }

    @PutMapping
    public Entry save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        return budgets.save(Long.parseLong(jwt.getSubject()), input);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        budgets.delete(Long.parseLong(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }
}
